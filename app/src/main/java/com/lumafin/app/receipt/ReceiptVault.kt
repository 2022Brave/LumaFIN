package com.lumafin.app.receipt

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Original receipt bytes encrypted locally; no external URI grants or cloud storage required. */
object ReceiptVault {
    private const val alias = "lumafin-receipts-aes-v1"
    @Synchronized private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias,null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }
    private fun file(context:Context, fingerprint:String): AtomicFile {
        require(fingerprint.matches(Regex("[a-f0-9]{64}")))
        val dir = File(context.noBackupFilesDir,"receipts").apply { mkdirs() }
        return AtomicFile(File(dir,"$fingerprint.enc"))
    }
    @Synchronized fun put(context:Context, fingerprint:String, bytes:ByteArray) {
        require(bytes.size in 1..20*1024*1024)
        val target=file(context,fingerprint)
        if(target.baseFile.exists()) return
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE,key()); updateAAD(fingerprint.toByteArray()) }
        val stream=target.startWrite()
        try { stream.write(cipher.iv + cipher.doFinal(bytes)); target.finishWrite(stream) }
        catch(e:Exception) { target.failWrite(stream); throw e }
    }
    fun read(context:Context,fingerprint:String):ByteArray {
        val raw=file(context,fingerprint).openRead().use { it.readBytes() }
        require(raw.size in 29..(20*1024*1024+28))
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,raw.copyOfRange(0,12))); updateAAD(fingerprint.toByteArray())
        }
        return cipher.doFinal(raw.copyOfRange(12,raw.size))
    }
}
