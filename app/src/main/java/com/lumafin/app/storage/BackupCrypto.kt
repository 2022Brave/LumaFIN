package com.lumafin.app.storage

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Portable versioned container. A random salt and per-archive nonce prefix,
 * PBKDF2-HMAC-SHA256, AES-256-GCM per record with header + index AAD. Every
 * record and terminal marker must authenticate before restoring the ledger.
 * No plaintext temporary files; bounded individual records. */
object BackupCrypto {
    private val magic="LFINBK01".toByteArray(Charsets.US_ASCII)
    private const val HEADER_SIZE=32
    const val MAX_RECORD=32*1024*1024
    private const val ROUNDS=600_000
    private const val MAX_RECORDS=100_002
    private fun header():ByteArray=ByteArray(HEADER_SIZE).also { SecureRandom().nextBytes(it); magic.copyInto(it) }
    private fun derive(password:CharArray,header:ByteArray):SecretKeySpec {
        require(password.size in 12..256){"Use a 12–256 character backup passphrase"}
        val spec=PBEKeySpec(password,header.copyOfRange(8,24),ROUNDS,256)
        return try {
            val bytes=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            try{SecretKeySpec(bytes,"AES")}finally{bytes.fill(0)}
        }finally{spec.clearPassword()}
    }
    private fun cipher(mode:Int,key:SecretKeySpec,header:ByteArray,index:Int):Cipher {
        val nonce=ByteBuffer.allocate(12).put(header,24,8).putInt(index).array()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode,key,GCMParameterSpec(128,nonce))
            updateAAD(header);updateAAD(ByteBuffer.allocate(4).putInt(index).array())
        }
    }
    class Writer(output:OutputStream,password:CharArray) {
        private val out=DataOutputStream(output)
        private val header=BackupCrypto.header()
        private val key=derive(password,header)
        private var index=0
        private var finished=false
        init{out.write(header)}
        fun record(bytes:ByteArray){
            require(!finished&&index<MAX_RECORDS&&bytes.size in 1..MAX_RECORD)
            val encrypted=cipher(Cipher.ENCRYPT_MODE,key,header,index++).doFinal(bytes)
            out.writeInt(encrypted.size);out.write(encrypted)
        }
        fun finish(){record("END-LUMAFIN".toByteArray());finished=true;out.flush()}
    }
    class Reader(input:InputStream,password:CharArray) {
        private val input=DataInputStream(input)
        private val header=ByteArray(HEADER_SIZE).also{this.input.readFully(it);require(it.copyOfRange(0,8).contentEquals(magic)){"Unknown backup format"}}
        private val key=derive(password,header)
        private var index=0
        private var finished=false
        fun record(max:Int=MAX_RECORD):ByteArray {
            require(!finished&&index<MAX_RECORDS&&max in 1..MAX_RECORD)
            val length=input.readInt()
            require(length in 17..(max+16)){"Invalid encrypted record length"}
            val encrypted=ByteArray(length);input.readFully(encrypted)
            return cipher(Cipher.DECRYPT_MODE,key,header,index++).doFinal(encrypted)
        }
        fun finish(){
            require(record(11).contentEquals("END-LUMAFIN".toByteArray())){"Incomplete backup"}
            require(input.read()==-1){"Unexpected trailing bytes"};finished=true
        }
    }
}
