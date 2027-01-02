package com.lumafin.app.receipt

import com.lumafin.app.ledger.ReceiptParser
import java.io.DataInputStream
import java.io.InputStream

/** The content-addressed original must match its encrypted file identity.
 * Bound the read before allocation, including nonce and authentication tag. */
internal object ReceiptIntegrity {
    private const val MAX_ORIGINAL=20*1024*1024
    fun requireOriginal(fingerprint:String,bytes:ByteArray){
        require(bytes.size in 1..MAX_ORIGINAL){"Invalid receipt size"}
        require(ReceiptParser.fingerprint(bytes)==fingerprint){"Receipt fingerprint mismatch"}
    }
    fun readEncrypted(input:InputStream,length:Long):ByteArray {
        require(length in 29L..(MAX_ORIGINAL.toLong()+28L)){"Invalid encrypted receipt size"}
        return ByteArray(length.toInt()).also{bytes->
            DataInputStream(input).readFully(bytes)
            require(input.read()==-1){"Encrypted receipt size changed"}
        }
    }
}
