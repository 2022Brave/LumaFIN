package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test

class ReferenceGroupQuarantineTest {
    private val ref="upi:123456789012"
    private val now=1798797600000L
    private fun payment(id:String,suffix:String="",status:Status=Status.SETTLED,kind:Kind=Kind.PURCHASE)=
        Evidence(Source.SMS,id,kind,50000,party="Example Cafe",epochMillis=now,
            status=status,reference=ref,payment=PaymentMetadata(cardSuffix=suffix,outgoing=true))

    private fun assertQuarantined(s:Snapshot,count:Int){
        assertTrue(s.entries.isEmpty())
        assertEquals(0L,Ledger.totals(s,"INR").net)
        assertEquals(count,s.reviews.size)
        assertTrue(s.reviews.none{it.canKeepSeparate||Ledger.readyToSort(it)})
        assertTrue(s.reviews.all{it.reason.contains("Conflicting payment alerts")})
    }

    @Test fun sparseConfirmationCannotWinAgainstConflictingCardIdentityInAnyBatchOrder(){
        val a=payment("card-a","1234")
        val b=payment("card-b","5678")
        val sparse=payment("sparse").copy(source=Source.NOTIFICATION)
        val group=listOf(a,b,sparse)
        for(first in group)for(second in group.filter{it!=first}){
            val order=listOf(first,second,group.single{it!=first&&it!=second})
            val s=Ledger.captureAlerts(Snapshot(),order).snapshot
            assertQuarantined(s,3)
            assertEquals(s,Ledger.captureAlerts(s,order).snapshot)
        }
    }

    @Test fun contradictoryPendingAlertsQuarantineLaterSparseSettlement(){
        val a=payment("pending-a","1234",Status.PENDING)
        val b=payment("pending-b","5678",Status.PENDING)
        val s=Ledger.captureAlerts(Snapshot(),listOf(a,b)).snapshot
        assertQuarantined(s,2)
        val settled=payment("settled")
        val next=Ledger.captureAlerts(s,listOf(settled)).snapshot
        assertQuarantined(next,3)
        assertEquals(next,Ledger.captureAlerts(next,listOf(settled)).snapshot)
    }

    @Test fun sparseReceiptIsRetainedButCannotBypassQueuedConflict(){
        val a=payment("pending-a","1234",Status.PENDING)
        val b=payment("pending-b","5678",Status.PENDING)
        val s=Ledger.captureAlerts(Snapshot(),listOf(a,b)).snapshot
        val raw="UPI payment successful\nAmount paid: ₹500\nMerchant: Example Cafe\nUPI Ref: 123456789012"
        val receipt=ReceiptCapture("a".repeat(64),Source.RECEIPT,raw,"image/png",now)
        assertEquals(ref,receipt.evidence()?.reference)
        val next=Ledger.captureReceipt(s,receipt).snapshot
        assertQuarantined(next,3)
        assertEquals(listOf(receipt),next.receipts)
        assertEquals(next,Ledger.captureReceipt(next,receipt).snapshot)
    }

    @Test fun unknownOutgoingAlertsDisagreeBeforeClassifiedConfirmation(){
        val a=payment("unknown-a","1234",kind=Kind.UNKNOWN)
        val b=payment("unknown-b","5678",kind=Kind.UNKNOWN)
        val group=listOf(payment("classified"),a,b)
        assertQuarantined(Ledger.captureAlerts(Snapshot(),group).snapshot,3)
    }

    @Test fun previouslyRecordedExpenseSurvivesConflictAndUnrelatedReferencesStillPost(){
        val original=payment("paid","1234")
        val recorded=Ledger.captureAlerts(Snapshot(),listOf(original)).snapshot
        val conflict=payment("different-card","5678")
        val sparse=payment("sparse")
        val after=Ledger.captureAlerts(recorded,listOf(conflict,sparse)).snapshot
        assertEquals(recorded.entries,after.entries)
        assertEquals(2,after.reviews.size)
        val unrelated=payment("unrelated").copy(reference="upi:123456789013")
        val result=Ledger.captureAlerts(after,listOf(unrelated)).snapshot
        assertEquals(2,result.entries.size)
        assertEquals(100000L,Ledger.totals(result,"INR").net)
        assertEquals(2,result.reviews.size)
    }

    @Test fun deliberateDismissalsClearQuarantineWithoutReopeningDismissedEvidence(){
        val a=payment("pending-a","1234",Status.PENDING)
        val b=payment("pending-b","5678",Status.PENDING)
        val conflict=Ledger.captureAlerts(Snapshot(),listOf(a,b)).snapshot
        val cleared=conflict.reviews.fold(conflict){state,r->Ledger.resolve(state,r.id,dismiss=true).snapshot}
        val settled=payment("verified-later","1234")
        val next=Ledger.captureAlerts(cleared,listOf(a,b,settled)).snapshot
        assertTrue(next.reviews.isEmpty())
        assertEquals(2,next.dismissed.size)
        assertEquals(50000L,Ledger.totals(next,"INR").net)
    }

    @Test fun compatiblePendingAndSettledStillReconcileAndCountOnce(){
        val pending=payment("pending","1234",Status.PENDING)
        val paid=payment("paid","1234")
        for(order in listOf(listOf(pending,paid),listOf(paid,pending))){
            val s=Ledger.captureAlerts(Snapshot(),order).snapshot
            assertTrue(s.reviews.isEmpty())
            assertEquals(2,s.entries.single().evidence.size)
            assertEquals(50000L,Ledger.totals(s,"INR").net)
        }
    }
}
