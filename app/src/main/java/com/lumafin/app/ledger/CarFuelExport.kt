package com.lumafin.app.ledger

import com.luma.shared.carlink.*
import java.util.Locale
import java.util.UUID

/** Exact category and settled purchase only. Never export SMS, merchant, account,
 * reference, unrelated spending or payment-card settlement. */
fun exportCarFuel(snapshot:Snapshot,asOfMs:Long=System.currentTimeMillis()):FuelBatch{
    require(asOfMs>0)
    val adjustments=mutableMapOf<String,Long>()
    for(entry in snapshot.entries){
        val e=entry.canonical;val id=e.originalId?:continue
        if(e.status==Status.SETTLED&&e.currency=="INR"&&e.kind.adjustment&&e.epochMillis<=asOfMs){
            val previous=adjustments[id]?:0L
            adjustments[id]=Math.addExact(previous,e.minor)
        }
    }
    val all=snapshot.entries.mapNotNull{entry->
        val e=entry.canonical
        if(e.status!=Status.SETTLED||e.currency!="INR"||e.kind !in setOf(Kind.PURCHASE,Kind.CASH_PURCHASE)||
            e.category.trim().lowercase(Locale.ROOT)!="fuel"||e.epochMillis>asOfMs)return@mapNotNull null
        val returned=adjustments[entry.id]?:0L
        require(returned in 0..e.minor){"Invalid linked fuel adjustment"}
        FuelPayment(entry.id,e.epochMillis,e.minor,e.minor-returned).also{require(it.valid()){"Fuel purchase outside CarLink limits"}}
    }.sortedWith(compareByDescending<FuelPayment>{it.atMs}.thenBy{it.id})
    require(all.distinctBy{it.id}.size==all.size){"Duplicate fuel payment identity"}
    return FuelBatch(all.size,all.take(CarLinkProtocol.MAX_PAYMENTS)).also{require(it.valid())}
}

data class RecordedCarTrip(val id:String=UUID.randomUUID().toString(),val startedMs:Long,val endedMs:Long,
    val priceMinor:Long?,val totals:TripTotals,val label:String=""){
    fun valid():Boolean{
        val t=totals
        return id.matches(Regex("[A-Za-z0-9_-]{1,80}"))&&startedMs>0&&endedMs>=startedMs&&
            (priceMinor==null||priceMinor in 1..100000)&&t.durationMs in 0..604800000L&&
            t.speedCoverageMs in 0..t.durationMs&&t.fuelCoverageMs in 0..t.durationMs&&
            t.commonCoverageMs in 0..minOf(t.speedCoverageMs,t.fuelCoverageMs)&&
            listOf(t.distanceKm,t.fuelLitres,t.commonKm,t.commonLitres).all{it.isFinite()&&it in 0.0..1_000_000.0}&&
            label.length<=120&&t.commonKm<=t.distanceKm+0.000001&&t.commonLitres<=t.fuelLitres+0.000001
    }
}


/** Completed exporter and live recorder may describe the same drive. Half-open
 * time windows distinguish adjacent drives; overlap is quarantined rather than summed. */
fun overlapsRecordedJourney(completed: VehicleTrip, live: RecordedCarTrip): Boolean =
    completed.source == "LumaOS" && completed.startedAt < live.endedMs && live.startedMs < completed.endedAt
