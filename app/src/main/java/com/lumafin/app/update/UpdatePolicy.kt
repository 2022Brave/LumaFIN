package com.lumafin.app.update

import java.io.File
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest
import java.util.Locale

/** Public update metadata, not a trust root. The installed APK's signer is the trust root. */
data class UpdateManifest(
    val packageName: String, val versionCode: Long, val versionName: String,
    val minSdk: Int, val sizeBytes: Long, val sha256: String, val signerSha256: String,
    val notes: String = ""
) {
    init {
        require(packageName == UpdatePolicy.PACKAGE)
        require(versionCode in 1..2_100_000_000L)
        require(Regex("[0-9]{1,8}\\.[0-9]{1,8}\\.[0-9]{1,8}").matches(versionName))
        require(minSdk in 26..100)
        require(sizeBytes in 1..UpdatePolicy.MAX_APK_BYTES)
        require(UpdatePolicy.isDigest(sha256) && UpdatePolicy.isDigest(signerSha256))
        require(notes.length <= 4_000)
    }
    val apkUrl get() = "${UpdatePolicy.RELEASES}/download/v$versionName/LumaFIN.apk"
}

enum class Eligibility { UPDATE, CURRENT_OR_NEWER, UNSUPPORTED_ANDROID, SIGNER_MISMATCH }

object UpdatePolicy {
    // Installation identity intentionally survives the source and display-name rename.
    const val PACKAGE = "com.lumastats.app"
    const val RELEASES = "https://github.com/2022Brave/LumaFIN/releases"
    const val MANIFEST_URL = "$RELEASES/latest/download/update.json"
    const val MAX_APK_BYTES = 200L * 1024L * 1024L
    const val MAX_MANIFEST_BYTES = 32 * 1024
    private val allowedHosts = setOf("github.com", "release-assets.githubusercontent.com",
        "objects.githubusercontent.com", "github-releases.githubusercontent.com")

    fun isDigest(value: String) = Regex("[a-f0-9]{64}").matches(value)

    fun allowedHttps(value: String): Boolean = runCatching {
        val uri = URI(value)
        uri.scheme == "https" && uri.host?.lowercase(Locale.ROOT) in allowedHosts &&
            uri.userInfo == null && (uri.port == -1 || uri.port == 443) && uri.fragment == null
    }.getOrDefault(false)

    fun eligibility(manifest: UpdateManifest, installedCode: Long, sdk: Int, installedSigners: Set<String>): Eligibility = when {
        manifest.versionCode <= installedCode -> Eligibility.CURRENT_OR_NEWER
        manifest.minSdk > sdk -> Eligibility.UNSUPPORTED_ANDROID
        installedSigners != setOf(manifest.signerSha256) -> Eligibility.SIGNER_MISMATCH
        else -> Eligibility.UPDATE
    }

    fun sha256(bytes: ByteArray) = hex(MessageDigest.getInstance("SHA-256").digest(bytes))
    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 0xff) }

    /** Limit bytes read even if the supplied file changes during verification. */
    fun digest(input: InputStream, expectedSize: Long): String {
        require(expectedSize in 1..MAX_APK_BYTES)
        val md = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(32 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            require(total <= expectedSize) { "Unexpected APK size" }
            md.update(buffer, 0, n)
        }
        require(total == expectedSize) { "Incomplete APK" }
        return hex(md.digest())
    }

    fun verifyFile(file: File, manifest: UpdateManifest): Boolean = runCatching {
        file.isFile && file.length() == manifest.sizeBytes &&
            file.inputStream().use { digest(it, manifest.sizeBytes) } == manifest.sha256
    }.getOrDefault(false)

    fun archiveMatches(manifest: UpdateManifest, packageName: String, versionCode: Long,
                       versionName: String?, minSdk: Int, signerDigests: Set<String>,
                       installedCode: Long, installedSigners: Set<String>): Boolean =
        packageName == manifest.packageName && versionCode == manifest.versionCode &&
            versionCode > installedCode && versionName == manifest.versionName &&
            minSdk == manifest.minSdk && signerDigests == installedSigners &&
            signerDigests == setOf(manifest.signerSha256)
}
