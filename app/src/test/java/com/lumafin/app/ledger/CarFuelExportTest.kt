package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test

class CarFuelExportTest {
    private fun entry(id:String,kind:Kind=Kind.PURCHASE,status:Status=Status.SETTLED,category:String="Fuel",currency:String="INR",minor:Long=10000,original:String?=null):Entry{
        val e=Evidence(Source.MANUAL,id,kind,minor,currency,epochMillis=1760000000000L,status=status,category=category,originalId=original)
        return Entry(id,e,listOf(e))
    }
    @Test fun liveAndCompletedOverlapIsNotASecondJourney(){
        val live=RecordedCarTrip(startedMs=1000,endedMs=3000,priceMinor=null,totals=com.luma.shared.carlink.TripTotals(durationMs=2000))
        assertTrue(overlapsRecordedJourney(VehicleTrip("overlap",2000,4000,1000,null),live))
        assertFalse(overlapsRecordedJourney(VehicleTrip("adjacent",3000,4000,1000,null),live))
        assertFalse(overlapsRecordedJourney(VehicleTrip("manual",2000,4000,1000,null,source="Manual"),live))
    }
    @Test fun exportsConfirmedFuelOnlyAndDeductsLinkedRefund(){
        val snapshot=Snapshot(entries=listOf(entry("fuel"),entry("cash",Kind.CASH_PURCHASE),entry("pending",status=Status.PENDING),entry("bill",Kind.CARD_SETTLEMENT),entry("foreign",currency="USD"),entry("food",category="Food"),entry("refund",Kind.REFUND,minor=3000,original="fuel"),entry("pending-refund",Kind.REFUND,status=Status.PENDING,minor=5000,original="fuel")))
        val result=exportCarFuel(snapshot)
        assertEquals(2,result.totalCount)
        assertEquals(setOf("fuel","cash"),result.payments.map{it.id}.toSet())
        assertEquals(7000L,result.payments.first{it.id=="fuel"}.netMinor)
        assertEquals(10000L,result.payments.first{it.id=="fuel"}.grossMinor)
    }
    @Test fun futurePurchasesAndRefundsDoNotChangeCurrentHeadUnitSnapshot(){
        val cutoff=1760000000000L
        fun dated(e:Entry,at:Long):Entry {
            val evidence=e.canonical.copy(epochMillis=at)
            return e.copy(canonical=evidence,evidence=listOf(evidence))
        }
        val s=Snapshot(entries=listOf(entry("now"),dated(entry("future"),cutoff+1000),
            dated(entry("refund",Kind.REFUND,minor=3000,original="now"),cutoff+1000)))
        assertEquals(10000L,exportCarFuel(s,cutoff).payments.single().netMinor)
        assertEquals(2,exportCarFuel(s,cutoff+1000).totalCount)
        assertEquals(7000L,exportCarFuel(s,cutoff+1000).payments.first{it.id=="now"}.netMinor)
    }
    @Test fun invalidSnapshotCannotSilentlyReplacePreviouslySavedFuel(){
        val over=Snapshot(entries=listOf(entry("fuel"),entry("refund",Kind.REFUND,minor=11000,original="fuel")))
        assertTrue(runCatching{exportCarFuel(over)}.isFailure)
        assertTrue(runCatching{exportCarFuel(Snapshot(entries=listOf(entry("same"),entry("same"))))}.isFailure)
        assertTrue(runCatching{exportCarFuel(Snapshot(entries=listOf(entry("bad:id"))))}.isFailure)
        assertEquals(0,exportCarFuel(Snapshot()).totalCount)
    }
}
