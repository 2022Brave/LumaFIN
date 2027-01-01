package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test

class Reconciliation28Test {
    private val now=1798761600000L
    private val ref="upi:123456789012"
    private fun event(id:String,kind:Kind=Kind.PURCHASE,minor:Long=50000,status:Status=Status.SETTLED,
                      reference:String=ref,party:String="Example Market",currency:String="INR",original:String?=null)=
        Evidence(Source.SMS,id,kind,minor,currency,party,epochMillis=now,status=status,reference=reference,originalId=original,
            payment=PaymentMetadata(mode=PaymentMode.UPI,timeOrigin=TimeOrigin.SMS,outgoing=true))
    private fun row(e:Evidence)=Entry(e.sourceId,e,listOf(e))
    @Test fun typedPendingAndSettledEvidenceReconcileInBothOrders(){
        val pending=event("pending",status=Status.PENDING).copy(epochMillis=now-30000,payment=PaymentMetadata(timeOrigin=TimeOrigin.PAYMENT))
        val paid=event("paid")
        for(order in listOf(listOf(pending,paid),listOf(paid,pending))){
            val result=Ledger.captureAlerts(Snapshot(),order).snapshot
            assertTrue(result.reviews.isEmpty())
            assertEquals(paid,result.entries.single().canonical)
            assertEquals(setOf(pending.key,paid.key),result.entries.single().evidence.map{it.key}.toSet())
            assertEquals(50000L,Ledger.totals(result,"INR").net)
            assertEquals(result,Ledger.captureAlerts(result,order).snapshot)
        }
    }

    @Test fun pendingDoesNotOverwriteSettledTimestampOrCategory(){
        val paid=event("paid").copy(category="Food",categoryOrigin=CategoryOrigin.USER)
        val pending=event("pending",status=Status.PENDING).copy(epochMillis=now-1000,
            payment=PaymentMetadata(timeOrigin=TimeOrigin.PAYMENT),category="Fuel")
        val s=Ledger.ingest(Snapshot(),paid).snapshot
        val result=Ledger.ingest(s,pending)
        assertEquals(Outcome.ATTACHED,result.outcome)
        assertEquals(paid,result.snapshot.entries.single().canonical)
        assertEquals(2,result.snapshot.entries.single().evidence.size)
    }

    @Test fun conflictingMerchantAndCardEvidenceDoesNotChooseABatchWinner(){
        val a=event("paid").copy(account="••••1234",payment=PaymentMetadata(cardSuffix="1234"))
        val conflicts=listOf(a.copy(sourceId="merchant",party="Different Shop"),a.copy(sourceId="card",payment=PaymentMetadata(cardSuffix="9999")),
            a.copy(sourceId="account",account="••••9999"))
        for(b in conflicts)for(order in listOf(listOf(a,b),listOf(b,a))){
            val s=Ledger.captureAlerts(Snapshot(),order).snapshot
            assertTrue(s.entries.isEmpty());assertEquals(2,s.reviews.size)
            assertTrue(s.reviews.none{it.canKeepSeparate||Ledger.readyToSort(it)})
        }
        val s=Ledger.captureAlerts(Snapshot(),listOf(a)).snapshot
        val r=Ledger.captureAlerts(s,listOf(conflicts.first())).snapshot
        assertEquals(s.entries,r.entries)
        assertEquals(1,r.reviews.size)
    }

    @Test fun uncertainPendingCannotBeSilentlyClassified(){
        val pending=event("pending",Kind.UNKNOWN,status=Status.PENDING).copy(payment=PaymentMetadata())
        val paid=event("paid")
        val s=Ledger.captureAlerts(Snapshot(),listOf(pending,paid)).snapshot
        assertEquals(50000L,Ledger.totals(s,"INR").net)
        val r=s.reviews.single()
        assertEquals(listOf(s.entries.single().id),r.candidates)
        assertFalse(r.canKeepSeparate)
        assertFalse(Ledger.readyToSort(r))
    }

    @Test fun transferOppositeLegsRemainMovementAndLinkWithExactReference(){
        val debit=event("debit",Kind.TRANSFER).copy(account="••••1234")
        val credit=debit.copy(sourceId="credit",account="••••5678",payment=PaymentMetadata(outgoing=false))
        val s=Ledger.captureAlerts(Snapshot(),listOf(debit,credit)).snapshot
        assertEquals(0L,Ledger.totals(s,"INR").net)
        assertEquals(50000L,Ledger.totals(s,"INR").movement)
        assertEquals(2,s.entries.single().evidence.size)
    }

    @Test fun adjustmentOptionsUseRemainingAndExcludeSelfAndOtherCurrency(){
        val original=event("original",reference="")
        val exhausted=event("exhausted",reference="")
        val pending=event("pending",status=Status.PENDING,reference="")
        val other=event("other",currency="USD",reference="")
        val partial=event("partial",Kind.REFUND,20000,reference="",original="original")
        val full=event("full",Kind.REFUND,50000,reference="",original="exhausted")
        val pendingRefund=event("pending-refund",Kind.REFUND,30000,Status.PENDING,reference="",original="original")
        val s=Snapshot(entries=listOf(original,exhausted,pending,other,partial,full,pendingRefund).map(::row))
        val options=Ledger.adjustmentPurchases(s,"INR",30000)
        assertEquals(listOf("original"),options.map{it.entry.id})
        assertEquals(30000L,options.single().remainingMinor)
        assertTrue(Ledger.adjustmentPurchases(s,"INR",30001).isEmpty())
        assertEquals(50000L,Ledger.adjustmentPurchases(s,"INR",50000,editingId="partial").single().remainingMinor)
        assertTrue(Ledger.adjustmentPurchases(s,"INR",editingId="original").isEmpty())
    }

    @Test fun returnedCreditIsRefundEvidenceNotNewIncomeOrAnAutomaticReversal(){
        val text="UPI transaction INR 500 reversed. Amount credited back to your account. UPI ref 123456789012"
        val event=BankSms.candidate("AD-HDFCBK-S",text,"return",now,setOf("AD-HDFCBK-S"))!!
        assertEquals(Kind.REFUND,event.kind)
        assertEquals(Status.SETTLED,event.status)
        val s=Ledger.captureAlerts(Snapshot(),listOf(event)).snapshot
        assertTrue(s.entries.isEmpty());assertEquals(1,s.reviews.size)
        assertEquals(Status.FAILED,SharedText.parse("UPI transaction INR 500 reversed").status)
        assertEquals(Status.PENDING,SharedText.parse("UPI reversal INR 500 will be credited back").status)
        assertEquals(Status.FAILED,SharedText.parse("UPI reversal INR 500 not credited back").status)
    }
}
