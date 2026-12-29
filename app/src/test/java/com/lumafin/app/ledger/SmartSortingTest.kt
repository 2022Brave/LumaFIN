package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test
import java.time.*

class SmartSortingTest {
    private val now=Instant.parse("2026-12-29T12:00:00Z").toEpochMilli()
    private fun payment(id:String,party:String="Example Cafe")=Evidence(Source.SMS,id,Kind.PURCHASE,5000,party=party,epochMillis=now)
    @Test fun correctionsTeachButNeverBookAmbiguousTransfers(){
        val candidate=payment("first").copy(kind=Kind.UNKNOWN,payment=PaymentMetadata(outgoing=true))
        val queued=Ledger.captureAlerts(Snapshot(),listOf(candidate)).snapshot
        assertEquals(0L,Ledger.totals(queued,"INR").net)
        assertEquals("Coffee",MerchantLearning.suggest(queued,candidate)?.category)
        val sorted=Ledger.sortReview(queued,queued.reviews.single().id,"Chai").snapshot
        val next=payment("second").copy(epochMillis=now+86400000)
        assertEquals(CategoryOrigin.USER,sorted.entries.single().canonical.categoryOrigin)
        assertEquals("Chai",MerchantLearning.apply(sorted,next).category)
        assertEquals(CategoryOrigin.LEARNED,MerchantLearning.apply(sorted,next).categoryOrigin)
        assertEquals(Kind.UNKNOWN,MerchantLearning.apply(sorted,candidate).kind)
        assertEquals("Other",MerchantLearning.apply(sorted,candidate).category)
        assertEquals("Other",MerchantLearning.apply(sorted,next.copy(kind=Kind.CARD_SETTLEMENT)).category)
    }
    @Test fun explicitConflictsAndUnknownNeverForceRules(){
        val a=Ledger.ingest(Snapshot(),payment("a").copy(category="Other",categoryOrigin=CategoryOrigin.USER)).snapshot
        assertNull(MerchantLearning.suggest(a,payment("b")))
        assertFalse(Ledger.needsSorting(a.entries.single().canonical))
        val b=Ledger.ingest(Snapshot(),payment("a")).snapshot
        val after=Ledger.categorizeExisting(b).snapshot
        assertEquals("Coffee",after.entries.single().canonical.category)
        assertEquals(Ledger.totals(b,"INR"),Ledger.totals(after,"INR"))
        assertEquals("Other",MerchantLearning.apply(Snapshot(),payment("a","Cafe Hotel")).category)
    }
    @Test fun uppercaseReceiptTimeAndBankCardAlert(){
        val zone=ZoneId.of("Asia/Kolkata")
        assertEquals(Instant.parse("2026-12-29T04:06:00Z").toEpochMilli(),ReceiptTimes.paymentTime("Payment date & time: 29-DEC-2026, 09:36 AM",now,zone))
        val sender="AD-HDFCBK-S"
        val paid=BankSms.candidate(sender,"INR 50 charged on HDFC Bank Card XX1234 at Example Cafe on 29 Dec", "a",now,setOf(sender))
        assertNotNull(paid)
        val card=BankSms.candidate(sender,"INR 50 spent on HDFC Bank Card XX1234 at Example Cafe on 29 Dec", "b",now,setOf(sender))!!
        assertEquals(Kind.PURCHASE,card.kind)
        assertEquals("1234",card.payment.cardSuffix)
        assertEquals("Example Cafe",card.party)
        val bill=BankSms.candidate(sender,"INR 50 paid towards credit card bill", "c",now,setOf(sender))!!
        assertEquals(Kind.CARD_SETTLEMENT,bill.kind)
    }
}
