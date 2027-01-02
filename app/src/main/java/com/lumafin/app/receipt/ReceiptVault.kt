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
        ReceiptIntegrity.requireOriginal(fingerprint,bytes)
        val target=file(context,fingerprint)
        // Reuse only an authenticated original of the same content. If a
        // previous ciphertext is damaged, the supplied exact original may
        // repair it atomically; never replace with different content.
        if(target.baseFile.exists()||File(target.baseFile.path+".bak").exists()){
            val current=runCatching{read(context,fingerprint)}.getOrNull()
            if(current!=null){current.fill(0);return}
        }
        writeEncrypted(target,fingerprint,bytes)
    }
    private fun writeEncrypted(target:AtomicFile,fingerprint:String,bytes:ByteArray) {
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE,key()); updateAAD(fingerprint.toByteArray()) }
        val stream=target.startWrite()
        try { stream.write(cipher.iv + cipher.doFinal(bytes)); target.finishWrite(stream) }
        catch(e:Exception) { target.failWrite(stream); throw e }
    }
    @Synchronized fun read(context:Context,fingerprint:String):ByteArray {
        val raw=file(context,fingerprint).openRead().use { input ->
            // Check the encrypted size BEFORE allocating, not after reading
            // an arbitrarily large damaged file into memory.
            ReceiptIntegrity.readEncrypted(input,input.channel.size())
        }
        val cipher=Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,raw.copyOfRange(0,12))); updateAAD(fingerprint.toByteArray())
        }
        val plaintext=cipher.doFinal(raw.copyOfRange(12,raw.size))
        try{ReceiptIntegrity.requireOriginal(fingerprint,plaintext)}
        catch(e:Exception){plaintext.fill(0);throw e}
        return plaintext
    }
    /** Restore stages encrypted originals in a separate private directory.
     * Only publish after the full archive authenticates and the ledger is empty. */
    class RestoreStage(private val context:Context):AutoCloseable {
        private val dir=File(context.noBackupFilesDir,"restore-"+java.util.UUID.randomUUID()).apply { check(mkdir()) }
        private val fingerprints=mutableListOf<String>()
        fun add(fingerprint:String,bytes:ByteArray) {
            require(fingerprint.matches(Regex("[a-f0-9]{64}")) && fingerprint !in fingerprints)
            ReceiptIntegrity.requireOriginal(fingerprint,bytes)
            writeEncrypted(AtomicFile(File(dir,"$fingerprint.enc")),fingerprint,bytes)
            fingerprints.add(fingerprint)
        }
        fun publish() = synchronized(ReceiptVault) {
            val missing=mutableListOf<String>()
            for(fingerprint in fingerprints){
                val target=file(context,fingerprint)
                if(target.baseFile.exists()||File(target.baseFile.path+".bak").exists()){
                    val current=read(context,fingerprint)
                    current.fill(0)
                }else missing.add(fingerprint)
            }
            // All existing originals authenticated before publishing any
            // new file. A retry can reuse previously authenticated originals.
            for(fingerprint in missing){
                val target=file(context,fingerprint)
                check(File(dir,"$fingerprint.enc").renameTo(target.baseFile)){"Could not restore receipt"}
            }
        }
        override fun close(){dir.deleteRecursively()}
    }

}
