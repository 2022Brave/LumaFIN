package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate
import java.time.ZoneId

class Intelligence22Test{
    private val sender="AD-HDFCBK-S"
    private val at=1767225600000L
    private fun parse(text:String)=BankSms.assess(sender,text,"test",at,setOf(sender))
    @Test fun regionalDebitCreditAndNegationDoNotInventSpending(){
        listOf("₹५०० तुमच्या खात्यातून रक्कम वजा झाली","₹৫০০ আপনার অ্যাকাউন্ট থেকে টাকা কাটা হয়েছে","₹૫૦૦ તમારા ખાતામાંથી રકમ કપાઈ").forEach{
            val e=parse(it).evidence!!
            assertEquals(it,50000L,e.minor)
            assertEquals(Kind.UNKNOWN,e.kind)
            assertTrue(e.payment.outgoing)
        }
        listOf("₹५०० रक्कम वजा झाली नाही","₹৫০০ টাকা কাটা হয়নি","₹૫૦૦ રકમ કપાઈ નથી","₹५०० भुगतान सफल नहीं").forEach{
            val e=parse(it).evidence!!
            assertEquals(it,Status.FAILED,e.status)
        }
        assertEquals(AlertReason.SENSITIVE,parse("ওটিপি ১২৩৪৫৬ পেমেন্ট সফল ₹৫০০").reason)
    }
    @Test fun recipientMaskedAccountIsNotAnOwnedAccount(){
        val cases=listOf("INR 500 debited to A/c XX1234 via UPI. Available balance INR 4000",
            "INR 500 credited from A/c XX1234. Available balance INR 4000",
            "INR 500 debited to beneficiary account XX1234. Available balance INR 4000",
            "Credit card bill paid INR 500 to credit card XX1234")
        for(text in cases)assertTrue(text,SmsIntelligence.observations(sender,text,"case",at,parse(text)).accounts.isEmpty())
        val text="INR 500 debited from A/c XX1234. Available balance INR 4000"
        assertEquals(400000L,SmsIntelligence.observations(sender,text,"own",at,parse(text)).accounts.first{it.valueType==ReportedValue.BALANCE}.minor!!)
    }
    @Test fun localizedReceiptInterpretationPreservesOriginalEvidence(){
        val raw="भुगतान सफल\nकुल भुगतान: ₹५००\nव्यापारी का नाम: Example Coffee"
        val capture=ReceiptCapture("a".repeat(64),Source.RECEIPT,raw,"image/png",at)
        val e=capture.evidence()!!
        assertEquals(50000L,e.minor)
        assertEquals(Kind.PURCHASE,e.kind)
        assertEquals(Status.SETTLED,e.status)
        assertEquals(raw,capture.text)
        assertFalse(ReceiptParser.explicitSuccess("भुगतान सफल नहीं\nकुल भुगतान: ₹५००"))
        assertEquals("",ReceiptParser.parse("Total paid: ₹৫০০\nUSD 30").amount)
    }
    private fun evidence(id:String,party:String,category:String="Other",origin:CategoryOrigin=CategoryOrigin.UNSPECIFIED,currency:String="INR")=
        Evidence(Source.SMS,id,Kind.PURCHASE,50000,currency,party,epochMillis=at,category=category,categoryOrigin=origin)
    @Test fun localModelRequiresTwoDistinctExplicitExamplesAndNoConflict(){
        val a=evidence("1","North River Books","Shopping",CategoryOrigin.USER)
        val b=evidence("2","South River Books","Shopping",CategoryOrigin.USER)
        val target=evidence("3","West River Books")
        fun snap(vararg rows:Evidence)=Snapshot(entries=rows.map{Entry(it.sourceId,it,listOf(it))})
        val s=snap(a,b)
        assertEquals(LocalCategoryHint("Shopping",2),LocalCategoryModel.suggest(s,target))
        assertNull(LocalCategoryModel.suggest(snap(a,a.copy(sourceId="duplicate")),target))
        assertNull(LocalCategoryModel.suggest(snap(a,b.copy(categoryOrigin=CategoryOrigin.RULE)),target))
        assertNull(LocalCategoryModel.suggest(snap(a,b,b.copy(sourceId="conflict",party="East River Books",category="Food")),target))
        assertNull(LocalCategoryModel.suggest(s,target.copy(currency="USD")))
        assertNull(LocalCategoryModel.suggest(s,target.copy(kind=Kind.CARD_SETTLEMENT)))
        val blocked=MerchantLearning.setPreference(s,target.party,"INR",null).snapshot
        assertNull(LocalCategoryModel.suggest(blocked,target))
    }
    @Test fun referenceAndTripEstimatesNeverUseFloatingPointMoney(){
        val quote=ReferenceRate("USD",LocalDate.of(2026,12,30),BigDecimal("83.125"))
        assertEquals(8313L,quote.inr(BigDecimal.ONE))
        val trip=ReferenceEstimates.trip(BigDecimal("240"),BigDecimal("16"),BigDecimal("100.50"))
        assertEquals(BigDecimal("15.00"),trip.litres)
        assertEquals(150750L,trip.costMinor)
        assertEquals(628L,trip.costPerKmMinor)
        assertNull(ReferenceEstimates.number("1e9"))
        assertNull(ReferenceEstimates.number("-100"))
        assertTrue(runCatching{ReferenceEstimates.trip(BigDecimal.ONE,BigDecimal.ZERO,BigDecimal.ONE)}.isFailure)
    }
}
