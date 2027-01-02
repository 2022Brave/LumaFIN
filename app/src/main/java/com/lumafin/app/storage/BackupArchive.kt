package com.lumafin.app.storage

import android.content.Context
import com.lumafin.app.ledger.*
import com.lumafin.app.receipt.ReceiptVault
import org.json.JSONObject
import java.io.InputStream
import java.io.OutputStream

object BackupArchive {
    /** Include original screenshots/PDFs, ledger, reviews, evidence, budgets, and
     * recorded vehicle trips. Export neither preferences nor pairing credentials. */
    fun write(context:Context,store:SecureStore,output:OutputStream,password:CharArray) {
        val s=store.load()
        BackupValidation.validate(s)
        val writer=BackupCrypto.Writer(output,password)
        val json=SnapshotJson.write(s.copy(activeTrip=null)).toString().toByteArray(Charsets.UTF_8)
        try{writer.record(json)}finally{json.fill(0)}
        for(receipt in s.receipts.filter{it.hasAttachment}.sortedBy{it.fingerprint}) {
            val bytes=ReceiptVault.read(context,receipt.fingerprint)
            try{
                require(ReceiptParser.fingerprint(bytes)==receipt.fingerprint){"Receipt fingerprint mismatch"}
                writer.record(bytes)
            }finally{bytes.fill(0)}
        }
        writer.finish()
    }
    fun restore(context:Context,store:SecureStore,input:InputStream,password:CharArray):Int {
        require(store.load()==Snapshot()){"Restore requires an empty ledger; existing data is untouched"}
        val reader=BackupCrypto.Reader(input,password)
        val json=reader.record()
        val decoded=try{SnapshotJson.read(JSONObject(String(json,Charsets.UTF_8)),strictIntegers=true)}finally{json.fill(0)}
        BackupValidation.validate(decoded)
        ReceiptVault.RestoreStage(context).use { stage ->
            for(receipt in decoded.receipts.filter{it.hasAttachment}.sortedBy{it.fingerprint}) {
                val bytes=reader.record(20*1024*1024)
                try{stage.add(receipt.fingerprint,bytes)}finally{bytes.fill(0)}
            }
            reader.finish()
            store.restoreEmpty(decoded){stage.publish()}
        }
        return decoded.entries.size
    }
}
