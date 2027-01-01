package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test

class Automation19Test {
    private val now=1_790_000_000_000L
    private fun sms(text:String, id:String="1")=BankSms.candidate("AD-HDFCBK-S",text,id,now,setOf("AD-HDFCBK-S"))

    @Test fun interruptedPaymentPhraseCapturedWithoutInventingPurpose(){
        val alert=sms("Transaction of INR 123.45 successful. UPI ref 123456789012")!!
        assertEquals(12345L,alert.minor)
        assertEquals(Status.SETTLED,alert.status)
        assertEquals(Kind.UNKNOWN,alert.kind)
        assertEquals(0L,Ledger.totals(Ledger.captureAlerts(Snapshot(),listOf(alert)).snapshot,"INR").net)
        assertNull(sms("Payment due INR 123.45. Complete before tomorrow"))
        assertNull(sms("OTP 123456 for successful transaction INR 123.45"))
    }
    @Test fun parenthesizedMaskedNumbersOnly(){
        val alert=sms("INR 500 spent on your credit card (XX1234) at CAFE.")!!
        assertEquals("1234",alert.payment.cardSuffix)
        assertEquals(Kind.PURCHASE,alert.kind)
        assertEquals("••••5678",PaymentDetails.accountSuffix("A/c (XX5678)"))
        assertEquals("",PaymentDetails.accountSuffix("A/c (123456789012)"))
        assertEquals("",PaymentDetails.parse("Card (1234567890123456)",TimeOrigin.SMS).cardSuffix)
    }
    @Test fun receiptSuccessVariantsDoNotOverrideFailedOrAmbiguous(){
        fun receipt(text:String)=ReceiptCapture(ReceiptParser.fingerprint(text.toByteArray()),Source.RECEIPT,text,"image/png",now).evidence()
        val text="Payment done successfully\nAmount paid: INR 500\nMerchant: Example Cafe"
        val e=receipt(text)!!
        assertEquals(Kind.PURCHASE,e.kind)
        assertEquals(Status.SETTLED,e.status)
        assertEquals(50000L,e.minor)
        // Contradictory success/failure must remain unresolved, not a posted payment.
        assertNull(receipt(text+"\nPayment failed"))
        assertNull(receipt(text+"\nTotal paid: INR 600"))
    }
    @Test fun historicalRescanRefinesOnlyUntouchedUnknownAlert(){
        val original=sms("INR 500 debited from A/c XX1234 via UPI")!!
        val prior=Ledger.captureAlerts(Snapshot(),listOf(original)).snapshot
        assertEquals(1,prior.reviews.size)
        val better=original.copy(kind=Kind.PURCHASE,party="Example Cafe")
        val updated=Ledger.captureAlerts(prior,listOf(better)).snapshot
        assertEquals(0,updated.reviews.size)
        assertEquals(1,updated.entries.size)
        assertEquals(50000L,Ledger.totals(updated,"INR").net)
        assertEquals(updated,Ledger.captureAlerts(updated,listOf(better)).snapshot)
        val conflict=better.copy(account="••••9999")
        assertEquals(prior,Ledger.captureAlerts(prior,listOf(conflict)).snapshot)
    }
    @Test fun maskedCardPurchaseAndBillAreNotDoubleCounted(){
        val purchase=sms("INR 500 spent on your credit card (XX1234) at CAFE.","purchase")!!
        val bill=sms("Credit card bill paid INR 500. Card ending 1234.","bill")!!
        val s=Ledger.captureAlerts(Snapshot(),listOf(purchase,bill)).snapshot
        assertEquals(2,s.entries.size)
        assertEquals(50000L,Ledger.totals(s,"INR").net)
        assertEquals(50000L,Ledger.totals(s,"INR").movement)
    }
}
