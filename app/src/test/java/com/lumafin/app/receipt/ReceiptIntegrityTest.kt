package com.lumafin.app.receipt

import com.lumafin.app.ledger.ReceiptParser
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream

class ReceiptIntegrityTest {
    @Test fun identicalOriginalAllowedAndDifferentContentRejected(){
        val bytes="synthetic receipt".toByteArray()
        val key=ReceiptParser.fingerprint(bytes)
        ReceiptIntegrity.requireOriginal(key,bytes)
        assertTrue(runCatching{ReceiptIntegrity.requireOriginal(key,"different".toByteArray())}.isFailure)
        assertTrue(runCatching{ReceiptIntegrity.requireOriginal(key,ByteArray(0))}.isFailure)
    }

    @Test fun boundsCheckedBeforeAllocatingAndTruncationOrTrailingBytesRejected(){
        val bytes=ByteArray(30){it.toByte()}
        assertArrayEquals(bytes,ReceiptIntegrity.readEncrypted(ByteArrayInputStream(bytes),30L))
        for(length in listOf(28L,Long.MAX_VALUE,20L*1024*1024+29,31L,29L)){
            assertTrue(runCatching{ReceiptIntegrity.readEncrypted(ByteArrayInputStream(bytes),length)}.isFailure)
        }
    }
}
