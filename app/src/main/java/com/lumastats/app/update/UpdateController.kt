package com.lumastats.app.update

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

enum class UpdatePhase { IDLE, CHECKING, CURRENT, NO_RELEASE, AVAILABLE, DOWNLOADING, VERIFYING, READY, BLOCKED, ERROR }
data class UpdateState(val phase: UpdatePhase = UpdatePhase.IDLE, val message: String = "",
                       val release: UpdateManifest? = null, val downloaded: Long = 0L)

/** Public release lookup and durable OS-owned download. No ledger/SMS data or credentials are read. */
class UpdateController(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("ota_update_v1", Context.MODE_PRIVATE)
    private val manager get() = app.getSystemService(DownloadManager::class.java) ?: error("Download service unavailable")
    private val mutex = Mutex()
    private val mutable = MutableStateFlow(UpdateState())
    val state: StateFlow<UpdateState> = mutable
    val installedVersion: String get() = installedInfo().versionName ?: "Unknown"

    private fun transition(phase: UpdatePhase, message: String, release: UpdateManifest? = null, bytes: Long = 0) {
        mutable.value = UpdateState(phase, message, release, bytes)
    }

    @Suppress("DEPRECATION")
    private fun installedInfo(): PackageInfo = app.packageManager.getPackageInfo(app.packageName, signatureFlags())
    @Suppress("DEPRECATION")
    private fun signatureFlags() = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    @Suppress("DEPRECATION")
    private fun code(info: PackageInfo): Long = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    @Suppress("DEPRECATION")
    private fun signerDigests(info: PackageInfo): Set<String> =
        (if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures)
            ?.map { UpdatePolicy.sha256(it.toByteArray()) }?.toSet().orEmpty()

    private fun manifest(json: String): UpdateManifest {
        val data = JSONObject(json)
        require(data.getInt("schema") == 1)
        return UpdateManifest(data.getString("packageName"), data.getLong("versionCode"), data.getString("versionName"),
            data.getInt("minSdk"), data.getLong("sizeBytes"), data.getString("sha256"),
            data.getString("signerSha256"), data.optString("notes", ""))
    }
    private fun encode(m: UpdateManifest) = JSONObject().apply {
        put("schema", 1); put("packageName", m.packageName); put("versionCode", m.versionCode); put("versionName", m.versionName)
        put("minSdk", m.minSdk); put("sizeBytes", m.sizeBytes); put("sha256", m.sha256)
        put("signerSha256", m.signerSha256); put("notes", m.notes)
    }.toString()

    /** No generic redirects to HTTP, credentials, or arbitrary hosts. */
    private fun fetchManifest(): UpdateManifest? {
        var address = UpdatePolicy.MANIFEST_URL
        repeat(6) {
            require(UpdatePolicy.allowedHttps(address)) { "Untrusted release redirect" }
            val connection = URL(address).openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 12_000
            connection.readTimeout = 12_000
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "LumaSTATS-updater/1")
            try {
                when (val status = connection.responseCode) {
                    200 -> {
                        val out = ByteArrayOutputStream()
                        connection.inputStream.use { input ->
                            val buffer = ByteArray(4096)
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                require(out.size() + n <= UpdatePolicy.MAX_MANIFEST_BYTES)
                                out.write(buffer, 0, n)
                            }
                        }
                        return manifest(out.toString(Charsets.UTF_8.name()))
                    }
                    404 -> return null
                    301, 302, 303, 307, 308 -> {
                        val location = connection.getHeaderField("Location") ?: error("Missing redirect")
                        address = URI(address).resolve(location).toString()
                    }
                    else -> error("Release server HTTP $status")
                }
            } finally { connection.disconnect() }
        }
        error("Too many release redirects")
    }

    private fun eligibility(m: UpdateManifest): Eligibility {
        val installed = installedInfo()
        return UpdatePolicy.eligibility(m, code(installed), Build.VERSION.SDK_INT, signerDigests(installed))
    }
    private fun applyEligibility(m: UpdateManifest): Boolean {
        when (eligibility(m)) {
            Eligibility.UPDATE -> return true
            Eligibility.CURRENT_OR_NEWER -> transition(UpdatePhase.CURRENT, "You're already on this version or newer.")
            Eligibility.UNSUPPORTED_ANDROID -> transition(UpdatePhase.BLOCKED, "This update requires a newer Android version.", m)
            Eligibility.SIGNER_MISMATCH -> transition(UpdatePhase.BLOCKED,
                "The release uses a different signing identity. Android cannot update this installation safely. Do not uninstall if you have data to keep.", m)
        }
        return false
    }

    suspend fun check() = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                val installedCode = code(installedInfo())
                // Remove private staging copies only after that version is installed.
                File(app.cacheDir, "updates").listFiles()?.forEach { file ->
                    val version = file.name.removePrefix("LumaSTATS-").removeSuffix(".apk").toLongOrNull()
                    if (version != null && version <= installedCode) file.delete()
                }
                if (prefs.getLong("id", -1) >= 0) {
                    refreshLocked(force = false)
                    if (mutable.value.phase in setOf(UpdatePhase.DOWNLOADING, UpdatePhase.READY, UpdatePhase.VERIFYING)) return@withLock
                }
                transition(UpdatePhase.CHECKING, "Checking signed releases…")
                val m = fetchManifest()
                if (m == null) transition(UpdatePhase.NO_RELEASE, "No signed update has been published yet.")
                else if (applyEligibility(m)) transition(UpdatePhase.AVAILABLE, "A new version is available.", m)
            } catch (_: Exception) {
                transition(UpdatePhase.ERROR, "Could not check for updates. Check your internet connection and try again.")
            }
        }
    }

    private fun downloadFile(m: UpdateManifest): File {
        val root = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: error("Download storage unavailable")
        return File(root, "lumastats-updates/LumaSTATS-${m.versionCode}.apk")
    }
    private fun savedManifest() = manifest(prefs.getString("manifest", null) ?: error("Missing download metadata"))
    private fun clearDownload(id: Long, m: UpdateManifest?) {
        if (id >= 0) runCatching { manager.remove(id) }
        m?.let { runCatching { downloadFile(it).delete() } }
        prefs.edit().remove("id").remove("manifest").commit()
    }
    suspend fun download() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val m = mutable.value.release ?: return@withLock
            if (mutable.value.phase != UpdatePhase.AVAILABLE) return@withLock
            if (prefs.getLong("id", -1) >= 0) return@withLock
            var id = -1L
            try {
                if (!applyEligibility(m)) return@withLock
                val file = downloadFile(m)
                require(file.parentFile?.mkdirs() == true || file.parentFile?.isDirectory == true)
                if (file.exists()) require(file.delete())
                val request = DownloadManager.Request(Uri.parse(m.apkUrl))
                    .setTitle("LumaSTATS ${m.versionName}")
                    .setDescription("Downloading signed app update")
                    .setMimeType("application/vnd.android.package-archive")
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setAllowedOverMetered(true)
                    .setAllowedOverRoaming(false)
                    .setDestinationInExternalFilesDir(app, Environment.DIRECTORY_DOWNLOADS, "lumastats-updates/${file.name}")
                id = manager.enqueue(request)
                require(prefs.edit().putLong("id", id).putString("manifest", encode(m)).commit())
                transition(UpdatePhase.DOWNLOADING, "Downloading in the background. You can close the app.", m)
            } catch (_: Exception) {
                clearDownload(id, m)
                transition(UpdatePhase.ERROR, "Could not start the download. Check available storage and try again.", m)
            }
        }
    }

    private fun verifyArchive(file: File, m: UpdateManifest) {
        require(UpdatePolicy.verifyFile(file, m)) { "APK checksum or size mismatch" }
        val archive = app.packageManager.getPackageArchiveInfo(file.absolutePath, signatureFlags()) ?: error("Invalid APK")
        val installed = installedInfo()
        require(UpdatePolicy.archiveMatches(m, archive.packageName, code(archive), archive.versionName,
            archive.applicationInfo?.minSdkVersion ?: -1, signerDigests(archive), code(installed), signerDigests(installed)))
        require(eligibility(m) == Eligibility.UPDATE)
    }

    private fun refreshLocked(force: Boolean) {
        val id = prefs.getLong("id", -1)
        if (id < 0) return
        if (mutable.value.phase == UpdatePhase.READY && !force) return
        var m: UpdateManifest? = null
        try {
            m = savedManifest()
            if (!applyEligibility(m)) {
                clearDownload(id, m); return
            }
            val release = m
            val row = manager.query(DownloadManager.Query().setFilterById(id)) ?: error("Missing download")
            row.use {
                require(it.moveToFirst())
                val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                val bytes = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)).coerceAtLeast(0)
                require(bytes <= release.sizeBytes)
                when (status) {
                    DownloadManager.STATUS_PENDING, DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PAUSED ->
                        transition(UpdatePhase.DOWNLOADING, if (status == DownloadManager.STATUS_PAUSED) "Waiting for network; download will resume."
                            else "Downloading in the background.", release, bytes)
                    DownloadManager.STATUS_SUCCESSFUL -> {
                        transition(UpdatePhase.VERIFYING, "Checking checksum, package, version and signature…", release)
                        verifyArchive(downloadFile(release), release)
                        transition(UpdatePhase.READY, "Verified. Ready to install without clearing app data.", release, release.sizeBytes)
                    }
                    else -> error("Download failed")
                }
            }
        } catch (_: Exception) {
            clearDownload(id, m)
            transition(UpdatePhase.ERROR, "Download failed verification or was interrupted. Nothing was installed. Check again to retry.", m)
        }
    }
    suspend fun refresh() = withContext(Dispatchers.IO) { mutex.withLock { refreshLocked(force = false) } }
    suspend fun cancel() = withContext(Dispatchers.IO) {
        mutex.withLock {
            val id = prefs.getLong("id", -1)
            val m = runCatching { savedManifest() }.getOrNull()
            clearDownload(id, m)
            transition(UpdatePhase.IDLE, "Download removed. Check for updates to retry.")
        }
    }

    /** Verify again immediately before handoff. Copy to private cache to avoid a
     * writable external path being shared with the system installer. */
    suspend fun prepareInstall(): Intent? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val id = prefs.getLong("id", -1)
            if (id < 0) return@withLock null
            var m: UpdateManifest? = null
            try {
                refreshLocked(force = true)
                if (mutable.value.phase != UpdatePhase.READY) return@withLock null
                m = savedManifest()
                if (!app.packageManager.canRequestPackageInstalls()) {
                    transition(UpdatePhase.READY, "Allow installs from LumaSTATS in Android settings, then return and tap Install.", m)
                    return@withLock Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                }
                val dir = File(app.cacheDir, "updates")
                require(dir.mkdirs() || dir.isDirectory)
                val privateApk = File(dir, "LumaSTATS-${m.versionCode}.apk")
                if (privateApk.exists()) require(privateApk.delete())
                // Recheck length while copying, then verify private bytes and archive signer.
                downloadFile(m).inputStream().use { input ->
                    privateApk.outputStream().use { output ->
                        val buffer = ByteArray(32 * 1024)
                        var count = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            count += n
                            require(count <= m.sizeBytes)
                            output.write(buffer, 0, n)
                        }
                        require(count == m.sizeBytes)
                    }
                }
                verifyArchive(privateApk, m)
                val uri = FileProvider.getUriForFile(app, "${app.packageName}.updates", privateApk)
                transition(UpdatePhase.READY, "Confirm the update in Android's installer.", m)
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
                clearDownload(id, m)
                transition(UpdatePhase.ERROR, "Installation preparation failed. No update was installed; check again to retry.", m)
                null
            }
        }
    }
}
