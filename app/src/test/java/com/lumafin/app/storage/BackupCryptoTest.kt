package com.lumafin.app.storage

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class BackupCryptoTest {
    private val password="test-only passphrase 2026".toCharArray()
    private val metadata="private merchant and transaction".toByteArray()
    private val attachment=ByteArray(4096){(it%251).toByte()}
    private fun archive():ByteArray=ByteArrayOutputStream().also { out ->
        BackupCrypto.Writer(out,password).apply { record(metadata);record(attachment);finish() }
    }.toByteArray()
    private fun read(bytes:ByteArray,secret:CharArray=password){
        val reader=BackupCrypto.Reader(ByteArrayInputStream(bytes),secret)
        assertArrayEquals(metadata,reader.record())
        assertArrayEquals(attachment,reader.record())
        reader.finish()
    }
    @Test fun portableArchiveRoundTripsAndEncryptsContent(){
        val one=archive();val two=archive()
        assertFalse(one.contentEquals(two))
        assertFalse(String(one,Charsets.ISO_8859_1).contains("private merchant"))
        read(one)
    }
    @Test fun wrongPasswordAndTamperingAreRejected(){
        val bytes=archive()
        assertTrue(runCatching{read(bytes,"incorrect password now".toCharArray())}.isFailure)
        val changed=bytes.copyOf();changed[45]=(changed[45].toInt() xor 1).toByte()
        assertTrue(runCatching{read(changed)}.isFailure)
    }
    @Test fun incompleteOrExtraRecordsAreRejected(){
        val bytes=archive()
        assertTrue(runCatching{read(bytes.copyOf(bytes.size-10))}.isFailure)
        assertTrue(runCatching{read(bytes+byteArrayOf(1))}.isFailure)
    }
    @Test fun shortPassphraseRejected(){
        assertThrows(IllegalArgumentException::class.java){BackupCrypto.Writer(ByteArrayOutputStream(),"short".toCharArray())}
    }
}
