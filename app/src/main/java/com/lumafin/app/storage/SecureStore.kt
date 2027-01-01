package com.lumafin.app.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import com.lumafin.app.ledger.*
import com.lumafin.app.ledger.Result
import com.lumafin.app.vehicle.VehicleCodec
import com.luma.shared.carlink.TripTotals
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class SecureStore(context: Context) {
    private val app=context.applicationContext
    private val file = AtomicFile(File(context.noBackupFilesDir, "ledger-v1.enc"))
    // Legacy on-disk cryptographic identifiers are deliberately stable across the rebrand.
    private val alias = "lumastats-ledger-aes-v1"
    companion object { private val lock = Any() }
    /** Reload and commit while holding a process-wide lock. The SMS receiver and
     * UI must never overwrite each other's newer snapshot. */
    fun transact(change: (Snapshot) -> Result): Result = synchronized(lock) {
        val before = load()
        val result = change(before)
        if (result.snapshot != before) {
            save(result.snapshot)
            // A notification failure must never turn an already committed transaction into a reported failure.
            runCatching { BudgetAlerts.onChange(app,before,result.snapshot) }
        }
        result
    }
    /** Restore cannot replace an existing ledger, even if capture raced with the restore.
     * Install originals immediately before atomically publishing authenticated metadata. */
    fun restoreEmpty(snapshot:Snapshot, publishOriginals:()->Unit) = synchronized(lock) {
        require(load()==Snapshot()){"Restore requires an empty ledger; existing data is untouched"}
        publishOriginals()
        save(snapshot.copy(activeTrip=null))
    }
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
        }.generateKey()
    }
    fun load(): Snapshot = synchronized(lock) {
        if (!file.baseFile.exists()) {
            // AtomicFile may recover a legacy .bak. A missing/unreadable
            // base with recovery artifacts is not evidence of an empty ledger.
            val path=file.baseFile.path
            val backupExists=File("$path.bak").exists()
            val pendingExists=File("$path.new").exists()
            // openRead may delete a .new when no base exists. Keep a lone
            // interrupted-write artifact for recovery rather than discard it.
            check(!pendingExists||backupExists){"Interrupted ledger write; recovery required"}
            val recoveryExists=backupExists||pendingExists
            return try { file.openRead().use { decode(it.readBytes()) } }
            catch(e:java.io.FileNotFoundException){
                if(recoveryExists||file.baseFile.exists()||File("$path.bak").exists()||File("$path.new").exists())throw e
                Snapshot()
            }
        }
        return file.openRead().use { decode(it.readBytes()) }
    }
    private fun decode(bytes: ByteArray): Snapshot {
        require(bytes.size >= 30 && bytes[0] == 1.toByte()) { "Invalid encrypted ledger" }
        val nonceLength = bytes[1].toInt() and 0xff
        require(nonceLength == 12 && bytes.size > 2 + nonceLength + 16)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(2, 2 + nonceLength)))
            updateAAD("LumaSTATS/ledger/1".toByteArray())
        }
        val plaintext=cipher.doFinal(bytes.copyOfRange(2 + nonceLength, bytes.size))
        return try{SnapshotJson.read(JSONObject(String(plaintext,Charsets.UTF_8)))}finally{plaintext.fill(0)}
    }
    private fun save(snapshot: Snapshot) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key())
            updateAAD("LumaSTATS/ledger/1".toByteArray())
        }
        val plaintext=SnapshotJson.write(snapshot).toString().toByteArray(Charsets.UTF_8)
        val encrypted=try{cipher.doFinal(plaintext)}finally{plaintext.fill(0)}
        val stream = file.startWrite()
        try {
            stream.write(byteArrayOf(1, cipher.iv.size.toByte()) + cipher.iv + encrypted)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }
}
object SnapshotJson {
    private fun evidence(e: Evidence) = JSONObject().apply {
        put("source", e.source.name); put("sourceId", e.sourceId); put("kind", e.kind.name)
        put("minor", e.minor); put("currency", e.currency); put("party", e.party); put("account", e.account)
        put("epochMillis", e.epochMillis); put("status", e.status.name); put("reference", e.reference)
        put("originalId", e.originalId ?: JSONObject.NULL); put("trip", e.trip); put("category", e.category); put("categoryOrigin",e.categoryOrigin.name)
        put("fuelPurchasedMillilitres", e.fuelPurchasedMillilitres ?: JSONObject.NULL)
        put("payment", JSONObject().apply {
            put("app",e.payment.app); put("mode",e.payment.mode.name); put("card",e.payment.card)
            put("suffix",e.payment.cardSuffix); put("timeOrigin",e.payment.timeOrigin.name); put("outgoing",e.payment.outgoing)
        })
    }
    private fun JSONObject.integer(name:String,strict:Boolean):Long = if(strict)BackupValidation.exactInteger(get(name))else getLong(name)
    private fun readEvidence(j: JSONObject,strict:Boolean) = Evidence(
        Source.valueOf(j.getString("source")), j.getString("sourceId"), Kind.valueOf(j.getString("kind")),
        j.integer("minor",strict), j.getString("currency"), j.getString("party"), j.getString("account"),
        j.integer("epochMillis",strict), Status.valueOf(j.getString("status")), j.getString("reference"),
        if (j.isNull("originalId")) null else j.getString("originalId"), j.getString("trip"), j.getString("category"),
        if (j.isNull("fuelPurchasedMillilitres")) null else j.integer("fuelPurchasedMillilitres",strict),
        j.optJSONObject("payment")?.let { PaymentMetadata(it.optString("app"),PaymentMode.valueOf(it.optString("mode","UNKNOWN")),
            it.optString("card"),it.optString("suffix"),TimeOrigin.valueOf(it.optString("timeOrigin","UNKNOWN")),it.optBoolean("outgoing")) } ?: PaymentMetadata(),
        CategoryOrigin.valueOf(j.optString("categoryOrigin","UNSPECIFIED"))
    )
    private fun review(r:Review)=JSONObject().apply {
        put("id",r.id);put("evidence",evidence(r.evidence));put("candidates",JSONArray(r.candidates))
        put("reason",r.reason);put("separate",r.canKeepSeparate)
    }
    private fun readReview(j:JSONObject,strict:Boolean):Review {
        val candidates=j.getJSONArray("candidates")
        return Review(j.getString("id"),readEvidence(j.getJSONObject("evidence"),strict),
            (0 until candidates.length()).map(candidates::getString),j.getString("reason"),j.getBoolean("separate"))
    }
    fun write(s: Snapshot) = JSONObject().apply {
        put("version", 1)
        put("accountObservations",JSONArray().apply{s.accountObservations.forEach{a->put(JSONObject().apply{
            put("issuer",a.account.issuer);put("suffix",a.account.suffix);put("type",a.account.type.name)
            put("valueType",a.valueType.name);put("minor",a.minor?:JSONObject.NULL);put("at",a.observedAt);put("id",a.sourceId)
        })}})
        put("billObservations",JSONArray().apply{s.billObservations.forEach{b->put(JSONObject().apply{
            put("issuer",b.issuer);put("suffix",b.suffix);put("type",b.type.name);put("minor",b.minor)
            put("due",b.due.toString());put("at",b.observedAt);put("id",b.sourceId);put("state",b.state.name)
        })}})
        put("unreadPayments",JSONArray().apply{s.unreadPayments.forEach{u->put(JSONObject().apply{
            put("id",u.sourceId);put("issuer",u.issuer);put("at",u.observedAt);put("dismissed",u.dismissed)
        })}})
        put("merchantPreferences",JSONArray().apply{s.merchantPreferences.forEach{p->put(JSONObject().apply{
            put("merchant",p.merchant);put("currency",p.currency);put("category",p.category?:JSONObject.NULL)
        })}})
        put("categoryBudgets",JSONArray().apply { s.categoryBudgets.forEach { b -> put(JSONObject().apply {
            put("category",b.category); put("currency",b.currency); put("limitMinor",b.limitMinor)
        }) } })
        s.activeTrip?.let { t -> put("activeTrip", JSONObject().apply {
            put("trip", t.trip); put("currency", t.currency); put("startedAt", t.startedAt); put("endsAt", t.endsAt)
        }) }
        put("receipts", JSONArray().apply { s.receipts.forEach { r -> put(JSONObject().apply {
            put("fingerprint",r.fingerprint); put("source",r.source.name); put("text",r.text); put("mime",r.mime)
            put("capturedAt",r.capturedAt); put("paymentAt",r.paymentAt ?: JSONObject.NULL);put("ignoredForReview",r.ignoredForReview)
            r.location?.let { l -> put("location",JSONObject().apply {
                put("latitude",l.latitude); put("longitude",l.longitude); put("accuracy",l.accuracyMetres.toDouble()); put("observedAt",l.observedAt)
            }) }
        }) } })
        put("carTrips", JSONArray().apply { s.carTrips.forEach { trip ->
            require(trip.valid())
            put(JSONObject().apply {
                put("id", trip.id); put("startedMs", trip.startedMs); put("endedMs", trip.endedMs)
                put("priceMinor", trip.priceMinor ?: JSONObject.NULL); put("label", trip.label)
                val t = trip.totals
                put("durationMs", t.durationMs); put("speedCoverageMs", t.speedCoverageMs); put("fuelCoverageMs", t.fuelCoverageMs)
                put("commonCoverageMs", t.commonCoverageMs); put("distanceKm", t.distanceKm); put("fuelLitres", t.fuelLitres)
                put("commonKm", t.commonKm); put("commonLitres", t.commonLitres)
            })
        } })
        put("vehicleTrips", JSONArray().apply { s.vehicleTrips.forEach { put(VehicleCodec.encode(it)) } })
        put("entries", JSONArray().apply { s.entries.forEach { e -> put(JSONObject().apply {
            put("id", e.id); put("canonical", evidence(e.canonical))
            put("evidence", JSONArray().apply { e.evidence.forEach { put(evidence(it)) } })
            put("revisions", JSONArray().apply { e.revisions.forEach { r -> put(JSONObject().apply {
                put("before", evidence(r.before)); put("after", evidence(r.after)); put("editedAt", r.editedAt); put("undo", r.undo)
            }) } })
        }) } })
        put("reviews",JSONArray().apply{s.reviews.forEach{put(review(it))}})
        put("reviewHistory",JSONArray().apply{s.reviewHistory.forEach{d->put(JSONObject().apply{
            put("original",review(d.original));put("action",d.action.name)
            put("submitted",d.submitted?.let(::evidence)?:JSONObject.NULL)
            put("targetId",d.targetId?:JSONObject.NULL);put("verifiedConflict",d.verifiedConflict)
            put("outcome",d.outcome.name);put("decidedAt",d.decidedAt)
        })}})
        put("dismissed", JSONArray().apply { s.dismissed.forEach { put(evidence(it)) } })
        put("budgets", JSONArray().apply { s.budgets.forEach { budget -> put(JSONObject().apply {
            put("trip", budget.trip); put("currency", budget.currency); put("minor", budget.minor)
        }) } })
    }
    fun read(j:JSONObject):Snapshot = read(j,false)
    fun read(j: JSONObject,strictIntegers:Boolean): Snapshot {
        require(if(strictIntegers)j.integer("version",true)==1L else j.getInt("version")==1)
        fun <T> JSONArray.objects(map: (JSONObject) -> T) = (0 until length()).map { map(getJSONObject(it)) }
        return Snapshot(
            j.getJSONArray("entries").objects { Entry(it.getString("id"), readEvidence(it.getJSONObject("canonical"),strictIntegers), it.getJSONArray("evidence").objects{e->readEvidence(e,strictIntegers)},
                (it.optJSONArray("revisions") ?: JSONArray()).objects { r ->
                    EditRevision(readEvidence(r.getJSONObject("before"),strictIntegers), readEvidence(r.getJSONObject("after"),strictIntegers), r.integer("editedAt",strictIntegers), r.optBoolean("undo"))
                }) },
            j.getJSONArray("reviews").objects{readReview(it,strictIntegers)},
            j.getJSONArray("dismissed").objects{e->readEvidence(e,strictIntegers)},
            (j.optJSONArray("budgets") ?: JSONArray()).objects {
                TripBudget(it.getString("trip"), it.getString("currency"), it.integer("minor",strictIntegers))
            },
            (j.optJSONArray("vehicleTrips") ?: JSONArray()).objects { trip ->
                if(strictIntegers){
                    for(name in listOf("startedAt","endedAt","distanceMetres"))trip.integer(name,true)
                    if(!trip.isNull("fuelMillilitres"))trip.integer("fuelMillilitres",true)
                }
                VehicleCodec.decode(trip)
            },
            receipts = (j.optJSONArray("receipts") ?: JSONArray()).objects { r ->
                ReceiptCapture(r.getString("fingerprint"),Source.valueOf(r.getString("source")),r.getString("text"),r.getString("mime"),
                    r.integer("capturedAt",strictIntegers),if(r.isNull("paymentAt")) null else r.integer("paymentAt",strictIntegers),
                    r.optJSONObject("location")?.let { l -> CaptureLocation(l.getDouble("latitude"),l.getDouble("longitude"),l.getDouble("accuracy").toFloat(),l.integer("observedAt",strictIntegers)) },r.optBoolean("ignoredForReview",false))
            },
            carTrips = (j.optJSONArray("carTrips") ?: JSONArray()).objects {
                RecordedCarTrip(it.getString("id"), it.integer("startedMs",strictIntegers), it.integer("endedMs",strictIntegers),
                    if (it.isNull("priceMinor")) null else it.integer("priceMinor",strictIntegers),
                    TripTotals(it.integer("durationMs",strictIntegers), it.integer("speedCoverageMs",strictIntegers), it.integer("fuelCoverageMs",strictIntegers),
                        it.integer("commonCoverageMs",strictIntegers), it.getDouble("distanceKm"), it.getDouble("fuelLitres"), it.getDouble("commonKm"), it.getDouble("commonLitres")),
                    it.optString("label", "")).also { trip -> require(trip.valid()) }
            },
            activeTrip = j.optJSONObject("activeTrip")?.let { t -> ActiveTrip(t.getString("trip"), t.getString("currency"), t.integer("startedAt",strictIntegers), t.integer("endsAt",strictIntegers)) },
            merchantPreferences=(j.optJSONArray("merchantPreferences")?:JSONArray()).objects{p->
                MerchantPreference(p.getString("merchant"),p.getString("currency"),if(p.isNull("category"))null else p.getString("category"))
            }.also{require(it.size<=1000&&it.distinctBy{p->p.currency to p.merchant}.size==it.size)},
            accountObservations=(j.optJSONArray("accountObservations")?:JSONArray()).objects{a->
                AccountObservation(AccountIdentity(a.getString("issuer"),a.getString("suffix"),AccountType.valueOf(a.getString("type"))),
                    ReportedValue.valueOf(a.getString("valueType")),if(a.isNull("minor"))null else a.integer("minor",strictIntegers),a.integer("at",strictIntegers),a.getString("id"))
            }.also{require(it.size<=500&&it.distinctBy{a->a.account to a.valueType}.size==it.size)},
            billObservations=(j.optJSONArray("billObservations")?:JSONArray()).objects{b->
                BillObservation(b.getString("issuer"),b.getString("suffix"),BillType.valueOf(b.getString("type")),b.integer("minor",strictIntegers),
                    java.time.LocalDate.parse(b.getString("due")),b.integer("at",strictIntegers),b.getString("id"),BillState.valueOf(b.getString("state")))
            }.also{require(it.size<=1000&&it.distinctBy{b->b.key}.size==it.size)},
            unreadPayments=(j.optJSONArray("unreadPayments")?:JSONArray()).objects{u->
                UnreadPayment(u.getString("id"),u.getString("issuer"),u.integer("at",strictIntegers),u.optBoolean("dismissed"))
            }.also{require(it.size<=500&&it.distinctBy{u->u.sourceId}.size==it.size)},
            reviewHistory=(if(j.has("reviewHistory"))j.getJSONArray("reviewHistory")else JSONArray()).objects{d->
                ReviewDecision(readReview(d.getJSONObject("original"),strictIntegers),ReviewAction.valueOf(d.getString("action")),
                    if(d.isNull("submitted"))null else readEvidence(d.getJSONObject("submitted"),strictIntegers),
                    if(d.isNull("targetId"))null else d.getString("targetId"),d.getBoolean("verifiedConflict"),
                    Outcome.valueOf(d.getString("outcome")),d.integer("decidedAt",strictIntegers))
            }.also{history->require(history.distinctBy{it.original.id}.size==history.size)},
            categoryBudgets = (j.optJSONArray("categoryBudgets") ?: JSONArray()).objects { b ->
                CategoryBudget(b.getString("category"),b.getString("currency"),b.integer("limitMinor",strictIntegers))
            }
        )
    }
}
