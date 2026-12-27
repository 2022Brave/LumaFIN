package com.lumafin.app.update

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class UpdatePolicyTest {
    private val signer = "ab".repeat(32)
    private val otherSigner = "cd".repeat(32)
    private val payload = "test APK bytes".toByteArray()
    private val meta = UpdateManifest(UpdatePolicy.PACKAGE, 5, "0.3.1", 26, payload.size.toLong(), UpdatePolicy.sha256(payload), signer)
    @Test fun rebrandKeepsInstallIdentityAndNewReleaseChannel() {
        assertEquals("com.lumastats.app", UpdatePolicy.PACKAGE)
        assertEquals("https://github.com/2022Brave/LumaFIN/releases/latest/download/update.json", UpdatePolicy.MANIFEST_URL)
        assertEquals("https://github.com/2022Brave/LumaFIN/releases/download/v0.3.1/LumaFIN.apk", meta.apkUrl)
    }
    @Test fun newerSameIdentity() {
        assertEquals(Eligibility.UPDATE, UpdatePolicy.eligibility(meta, 4, 36, setOf(signer)))
        assertEquals(Eligibility.CURRENT_OR_NEWER, UpdatePolicy.eligibility(meta, 5, 36, setOf(signer)))
        assertEquals(Eligibility.CURRENT_OR_NEWER, UpdatePolicy.eligibility(meta, 6, 36, setOf(signer)))
    }
    @Test fun differentOrUnknownSignerBlocked() {
        assertEquals(Eligibility.SIGNER_MISMATCH, UpdatePolicy.eligibility(meta, 4, 36, setOf(otherSigner)))
        assertEquals(Eligibility.SIGNER_MISMATCH, UpdatePolicy.eligibility(meta, 4, 36, emptySet()))
        assertEquals(Eligibility.SIGNER_MISMATCH, UpdatePolicy.eligibility(meta, 4, 36, setOf(signer, otherSigner)))
    }
    @Test fun unsupportedAndroidBlocked() {
        assertEquals(Eligibility.UNSUPPORTED_ANDROID, UpdatePolicy.eligibility(meta.copy(minSdk = 37), 4, 36, setOf(signer)))
    }
    @Test fun manifestRejectsUnsafeInputs() {
        listOf<() -> Unit>(
            { meta.copy(packageName = "com.other.app") },
            { meta.copy(versionCode = 0) },
            { meta.copy(versionCode = 2_100_000_001L) },
            { meta.copy(versionName = "../../bad") },
            { meta.copy(versionName = "0.3.1?evil=true") },
            { meta.copy(sha256 = "not-a-hash") },
            { meta.copy(signerSha256 = "bad") },
            { meta.copy(sizeBytes = 0) },
            { meta.copy(sizeBytes = UpdatePolicy.MAX_APK_BYTES + 1) }
        ).forEach { change -> assertTrue(runCatching(change).isFailure) }
    }
    @Test fun destinationFixedAndRedirectsRestricted() {
        assertEquals("https://github.com/2022Brave/LumaFIN/releases/download/v0.3.1/LumaFIN.apk", meta.apkUrl)
        assertTrue(UpdatePolicy.allowedHttps(meta.apkUrl))
        assertTrue(UpdatePolicy.allowedHttps("https://release-assets.githubusercontent.com/path?token=123"))
        listOf("http://github.com/x", "https://github.com.evil.net/x", "https://evil.net/x",
            "https://evil@github.com/x", "https://github.com:444/x", "file:///apk.apk").forEach {
            assertFalse(UpdatePolicy.allowedHttps(it))
        }
    }
    @Test fun checksumAndSize() {
        val file = File.createTempFile("ota-policy-test", ".apk")
        try {
            file.writeBytes(payload)
            assertTrue(UpdatePolicy.verifyFile(file, meta))
            file.writeBytes(payload.copyOf().also { it[0] = 9 })
            assertFalse(UpdatePolicy.verifyFile(file, meta))
            file.writeBytes(payload.copyOf(payload.size - 1))
            assertFalse(UpdatePolicy.verifyFile(file, meta))
            file.writeBytes(payload + 1.toByte())
            assertFalse(UpdatePolicy.verifyFile(file, meta))
        } finally { file.delete() }
    }
    @Test fun expectedArchiveIdentity() {
        assertTrue(UpdatePolicy.archiveMatches(meta, UpdatePolicy.PACKAGE, 5, "0.3.1", 26, setOf(signer), 4, setOf(signer)))
        assertFalse(UpdatePolicy.archiveMatches(meta, "com.fake", 5, "0.3.1", 26, setOf(signer), 4, setOf(signer)))
        assertFalse(UpdatePolicy.archiveMatches(meta, UpdatePolicy.PACKAGE, 4, "0.3.1", 26, setOf(signer), 3, setOf(signer)))
        assertFalse(UpdatePolicy.archiveMatches(meta, UpdatePolicy.PACKAGE, 5, "0.3.0", 26, setOf(signer), 4, setOf(signer)))
        assertFalse(UpdatePolicy.archiveMatches(meta, UpdatePolicy.PACKAGE, 5, "0.3.1", 27, setOf(signer), 4, setOf(signer)))
        assertFalse(UpdatePolicy.archiveMatches(meta, UpdatePolicy.PACKAGE, 5, "0.3.1", 26, setOf(otherSigner), 4, setOf(signer)))
        assertFalse(UpdatePolicy.archiveMatches(meta, UpdatePolicy.PACKAGE, 5, "0.3.1", 26, setOf(signer), 5, setOf(signer)))
    }
}
