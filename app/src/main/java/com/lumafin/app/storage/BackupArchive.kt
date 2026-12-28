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
        val decoded=try{SnapshotJson.read(JSONObject(String(json,Charsets.UTF_8)))}finally{json.fill(0)}
        validate(decoded)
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
    private fun validate(s:Snapshot) {
        require(s.entries.map{it.id}.distinct().size==s.entries.size&&s.entries.all{it.id.isNotBlank()&&it.evidence.isNotEmpty()})
        require(s.receipts.map{it.fingerprint}.distinct().size==s.receipts.size)
        require(s.reviews.map{it.id}.distinct().size==s.reviews.size)
        require(s.categoryBudgets.map{it.currency to it.category}.distinct().size==s.categoryBudgets.size)
        require(s.budgets.map{it.currency to it.trip}.distinct().size==s.budgets.size)
        require(s.carTrips.all{it.valid()}&&s.carTrips.map{it.id}.distinct().size==s.carTrips.size)
        val entries=s.entries.associateBy{it.id}
        val linked=s.entries.filter{it.canonical.kind.adjustment&&it.canonical.status==Status.SETTLED}.groupBy{it.canonical.originalId}
        linked.forEach{(id,rows)->
            val original=requireNotNull(entries[id]?.canonical)
            require(original.kind.expense&&original.status==Status.SETTLED&&rows.all{it.canonical.currency==original.currency})
            require(rows.fold(0L){sum,row->Math.addExact(sum,row.canonical.minor)}<=original.minor)
        }
    }
}
