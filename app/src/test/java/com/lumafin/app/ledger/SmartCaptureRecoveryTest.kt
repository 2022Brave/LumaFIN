package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test
import java.time.*

class SmartCaptureRecoveryTest {
    private val now=Instant.parse("2026-12-29T15:00:00Z").toEpochMilli()
    private val zone=ZoneId.of("Asia/Kolkata")
    private fun expense(id:String,party:String="Example Cafe")=Evidence(Source.SMS,id,Kind.PURCHASE,10000,party=party,epochMillis=now)
    @Test fun explicitPreferenceResolvesConflictingCorrectionsWithoutChangingType(){
        val a=Ledger.ingest(Snapshot(),expense("a").copy(category="Chai",categoryOrigin=CategoryOrigin.USER)).snapshot
        val b=Ledger.ingest(a,expense("b").copy(epochMillis=now+3*86400000L,category="Parking",categoryOrigin=CategoryOrigin.USER)).snapshot
        assertEquals(2,b.entries.size)
        assertNull(MerchantLearning.suggest(b,expense("c")))
        val configured=MerchantLearning.setPreference(b,"  EXAMPLE Cafe  ","INR","Coffee").snapshot
        assertEquals(b.entries,configured.entries)
        val fresh=expense("c")
        assertEquals("Coffee",MerchantLearning.apply(configured,fresh).category)
        assertEquals(CategoryOrigin.PREFERENCE,MerchantLearning.apply(configured,fresh).categoryOrigin)
        assertEquals("Other",MerchantLearning.apply(configured,fresh.copy(kind=Kind.CARD_SETTLEMENT)).category)
        assertEquals("Other",MerchantLearning.apply(configured,fresh.copy(kind=Kind.UNKNOWN,payment=PaymentMetadata(outgoing=true))).category)
        val paused=MerchantLearning.setPreference(configured,fresh.party,"INR",null).snapshot
        assertNull(MerchantLearning.suggest(paused,fresh))
        val restored=MerchantLearning.removePreference(paused,paused.merchantPreferences.single()).snapshot
        assertNull(MerchantLearning.suggest(restored,fresh))
    }
    @Test fun quickSortCanRememberOnlyAfterConfirmedLog(){
        val e=expense("a").copy(kind=Kind.UNKNOWN,payment=PaymentMetadata(outgoing=true))
        val queued=Ledger.captureAlerts(Snapshot(),listOf(e)).snapshot
        val sorted=Ledger.sortReview(queued,queued.reviews.single().id,"Coffee",true).snapshot
        assertEquals("Coffee",sorted.merchantPreferences.single().category)
        assertEquals(10000L,Ledger.totals(sorted,"INR").net)
        assertFalse(MerchantLearning.canRemember("Alert from UNKNOWN"))
        assertFalse(MerchantLearning.canRemember("upi@bank"))
    }
    @Test fun retryUsesSameOriginalAndNeverCountsTwice(){
        val capture=ReceiptCapture("a".repeat(64),Source.RECEIPT,"Unreadable","image/png",now)
        val first=Ledger.captureReceipt(Snapshot(),capture).snapshot
        assertEquals(listOf(capture),Ledger.unresolvedReceipts(first))
        val ignored=Ledger.setReceiptIgnored(first,capture.fingerprint,true).snapshot
        assertTrue(Ledger.unresolvedReceipts(ignored).isEmpty())
        assertEquals(1,ignored.receipts.size)
        val restored=Ledger.setReceiptIgnored(ignored,capture.fingerprint,false).snapshot
        val text="Paid successfully\nMerchant: Example Cafe\nAmount paid: ₹100"
        val recovered=Ledger.captureReceipt(restored,capture.copy(text=text)).snapshot
        assertEquals(1,recovered.entries.size)
        assertEquals(1,recovered.receipts.size)
        assertEquals(now,recovered.receipts.single().capturedAt)
        assertTrue(Ledger.unresolvedReceipts(recovered).isEmpty())
        assertEquals(Outcome.DUPLICATE,Ledger.captureReceipt(recovered,capture.copy(text=text)).outcome)
        assertEquals(10000L,Ledger.totals(recovered,"INR").net)
    }
    @Test fun ocrChooseRejectsConflictingAmountsReferencesAndStatuses(){
        val confident="Paid successfully\nMerchant: Example Cafe\nAmount paid: ₹100\nUPI ref 123456789012"
        assertEquals(confident,ReceiptRecognition.choose(listOf("Example Cafe",confident)))
        assertEquals(ReceiptRecognition.CONFLICT,ReceiptRecognition.choose(listOf(confident,confident.replace("₹100","₹900"))))
        assertEquals(ReceiptRecognition.CONFLICT,ReceiptRecognition.choose(listOf(confident,confident.replace("123456789012","123456789013"))))
        assertEquals(ReceiptRecognition.CONFLICT,ReceiptRecognition.choose(listOf(confident,confident+"\nAmount paid: ₹200")))
        assertEquals(ReceiptRecognition.CONFLICT,ReceiptRecognition.choose(listOf(confident,confident.replace("Paid successfully","Payment failed"))))
    }
    @Test fun labelledDateAndTimeAndAmountFormatting(){
        val expected=Instant.parse("2026-12-29T14:30:00Z").toEpochMilli()
        assertEquals(expected,ReceiptTimes.paymentTime("₹100\nTransaction date: 29-12-2026\nTransaction time: 8:00 PM",now,zone))
        assertNull(ReceiptTimes.paymentTime("Transaction date: 29-12-2026\nTransaction time: 8:00 PM",now,zone))
        assertNull(ReceiptTimes.paymentTime("₹100\nTransaction date: 29-12-2026\n8:00 PM",now,zone))
        assertNull(ReceiptTimes.paymentTime("₹100\nTransaction time: 8:00 PM\n29-12-2026",now,zone))
        assertEquals("500",SharedText.parse("INR: 500 spent on credit card").amount)
        assertEquals("1234",PaymentDetails.parse("Debit card ending with XX1234",TimeOrigin.SMS).cardSuffix)
    }
    @Test fun diagnosticReasonsAreCategoricalAndNeverReturnOtpEvidence(){
        val sender="AD-HDFCBK-S"
        fun assess(body:String)=BankSms.assess(sender,body,"a",now,setOf(sender))
        assertEquals(AlertReason.SENSITIVE,assess("OTP 123456 for INR 100 payment").reason)
        assertNull(assess("OTP 123456 for INR 100 payment").evidence)
        assertEquals(AlertReason.NOTICE,assess("Credit card payment due INR 100").reason)
        assertEquals(AlertReason.AMOUNT_UNCLEAR,assess("INR 100 and INR 200 debited").reason)
        assertEquals(AlertReason.RECOGNIZED,assess("INR: 100 spent on credit card ending with XX1234 at Example Cafe").reason)
    }
}
