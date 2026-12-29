package com.lumafin.app.ledger

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class RecognitionRefinementTest {
    private val zone=ZoneId.of("Asia/Kolkata")
    private val received=Instant.parse("2026-12-29T15:00:00Z").toEpochMilli()
    private fun sms(text:String)=BankSms.candidate("AD-HDFCBK-S",text,"inbox:42",received,setOf("AD-HDFCBK-S"))
    @Test fun maskedCardFormatAndBankTime(){
        val e=sms("Card XX1234 used for INR 500 at Example Cafe on 29/12/2026 at 13:30. Avl bal INR 9000")!!
        assertEquals(Kind.PURCHASE,e.kind)
        assertEquals(Status.SETTLED,e.status)
        assertEquals(50000L,e.minor)
        assertEquals("1234",e.payment.cardSuffix)
        assertEquals("Example Cafe",e.party)
        assertEquals(Instant.parse("2026-12-29T08:00:00Z").toEpochMilli(),ReceiptTimes.bankAlertTime("Card XX1234 used for INR 500 at Example Cafe on 29/12/2026 at 13:30",received,zone))
        assertEquals(TimeOrigin.PAYMENT,e.payment.timeOrigin)
    }
    @Test fun referenceAfterBalanceAndMaskedAccountOnly(){
        val e=sms("INR 500 debited from A/c XX1234 via UPI. Avl bal INR 9000. UPI ref 123456789012")!!
        assertEquals("upi:123456789012",e.reference)
        assertEquals("••••1234",e.account)
        assertEquals(50000L,e.minor)
        assertEquals(Kind.UNKNOWN,e.kind)
        assertEquals("",PaymentDetails.accountSuffix("Account 123456789012"))
        assertEquals("",PaymentDetails.accountSuffix("Account XX1234 and A/c XX5678"))
        assertNull(sms("OTP 123456 for INR 500 payment"))
    }
    @Test fun doNotGuessTransfersOrFailedPayments(){
        assertEquals(Kind.UNKNOWN,sms("INR 500 debited via UPI to Example Cafe")!!.kind)
        assertEquals(Status.FAILED,sms("Card XX1234 not used for INR 500 at Example Cafe")!!.status)
        assertEquals("",ReceiptParser.parse("Payment successful: ₹500\nCashback ₹30").amount)
        assertEquals(Status.FAILED,SharedText.parse("Payment failed INR 500").status)
    }
    @Test fun explicitMerchantAndReceiptInlineSuccess(){
        val payment=sms("UPI payment successful INR 500\nMerchant: Example Cafe")!!
        assertEquals(Kind.PURCHASE,payment.kind)
        assertEquals("Example Cafe",payment.party)
        val text="Payment successful: ₹500\nMerchant: Example Cafe"
        val r=ReceiptCapture(ReceiptParser.fingerprint(text.toByteArray()),Source.RECEIPT,text,"image/png",received).evidence()!!
        assertEquals(Kind.PURCHASE,r.kind)
        assertEquals(Status.SETTLED,r.status)
        assertEquals(50000L,r.minor)
    }
}
