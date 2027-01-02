package com.lumafin.app.storage

import com.lumafin.app.ledger.*
import org.junit.Assert.*
import org.junit.Test

class BackupValidationTest {
    private fun event(id:String,minor:Long=50000,kind:Kind=Kind.PURCHASE,original:String?=null,currency:String="INR")=
        Evidence(Source.SMS,id,kind,minor,currency,party="Example Shop",epochMillis=1798797600000L,originalId=original)
    private fun row(id:String,e:Evidence)=Entry(id,e,listOf(e))
    private fun rejected(s:Snapshot){assertTrue(runCatching{BackupValidation.validate(s)}.isFailure)}

    @Test fun legacyMergedCanonicalAndConflictingReviewAreValid(){
        val original=event("source")
        val merged=original.copy(party="Verified shop",category="Food")
        val entry=Entry("purchase",merged,listOf(original))
        val review=Review("conflict",original.copy(minor=60000),listOf("purchase"),"Source ID conflict",false)
        BackupValidation.validate(Snapshot(entries=listOf(entry),reviews=listOf(review)))
    }

    @Test fun duplicatePostedSourceAndMissingCanonicalSourceAreRejected(){
        val e=event("same")
        rejected(Snapshot(entries=listOf(row("first",e),row("second",e))))
        rejected(Snapshot(entries=listOf(Entry("first",e,listOf(event("other"))))))
    }

    @Test fun validPartialRefundsPreserveExactTotalsButOverAllocationFails(){
        val purchase=row("purchase",event("p"))
        val a=row("a",event("a",20000,Kind.REFUND,"purchase"))
        val b=row("b",event("b",30000,Kind.REFUND,"purchase"))
        val valid=Snapshot(entries=listOf(purchase,a,b))
        BackupValidation.validate(valid)
        assertEquals(0L,Ledger.totals(valid,"INR").net)
        rejected(valid.copy(entries=valid.entries+row("c",event("c",1,Kind.REFUND,"purchase"))))
        rejected(Snapshot(entries=listOf(purchase,row("wrong",event("wrong",1000,Kind.REFUND,"purchase","USD")))))
        rejected(Snapshot(entries=listOf(a)))
    }

    @Test fun totalsOverflowRejectedBeforeRestore(){
        rejected(Snapshot(entries=listOf(row("a",event("a",Long.MAX_VALUE)),row("b",event("b",1)))))
    }

    @Test fun duplicateVehicleTripIdentityRejected(){
        val trip=VehicleTrip("trip",1,2,1000,null)
        rejected(Snapshot(vehicleTrips=listOf(trip,trip)))
        BackupValidation.validate(Snapshot(vehicleTrips=listOf(trip)))
    }

    @Test fun strictArchiveIntegersNeverCoerceFractionsOrStrings(){
        assertEquals(1L,BackupValidation.exactInteger(1))
        assertEquals(Long.MAX_VALUE,BackupValidation.exactInteger(Long.MAX_VALUE))
        for(value in listOf(1.5,1.0,"100",true,Double.NaN)){
            assertTrue(runCatching{BackupValidation.exactInteger(value)}.isFailure)
        }
    }
}
