package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

class CaptureRecognitionTest {
    private val timestamp=Instant.parse("2026-12-29T10:00:00Z").toEpochMilli()
    private val zone=ZoneId.of("Asia/Kolkata")
    private fun sms(text:String,id:String="alert")=BankSms.candidate("AD-EXBANK",text,id,timestamp,setOf("AD-EXBANK"))
    @Test fun amountGroupingAndSuffixesAreExact(){
        assertEquals("123456.78",SharedText.parse("Spent 1,23,456.78 INR").amount)
        assertEquals("1234.5",SharedText.parse("Rs.1,234.50 debited.").amount)
        assertEquals("500",SharedText.parse("₹500. paid").amount)
        assertEquals("500",SharedText.parse("रु ५०० paid").amount)
        assertEquals("",SharedText.parse("₹1,23 paid").amount)
        assertEquals("",SharedText.parse("₹12.345 paid").amount)
        assertEquals("",SharedText.parse("-500 INR paid").amount)
        assertEquals("",SharedText.parse("₹500abc paid").amount)
        assertEquals("",SharedText.parse("USD 5 (INR 400) paid").amount)
        assertEquals("",SharedText.parse("₹500 and ₹600 paid").amount)
        assertNull(sms("USD 5 charged to card, INR 400 equivalent"))
    }
    @Test fun suffixTransferAndRepaymentDoNotInflateSpending(){
        val purchase=sms("500 INR spent on your credit card at Cafe.", "purchase")!!
        val bill=sms("Credit card repayment paid INR 500", "bill")!!
        val transfer=sms("INR 500 transferred to your own account", "transfer")!!
        assertEquals(Kind.PURCHASE,purchase.kind)
        assertEquals(Kind.CARD_SETTLEMENT,bill.kind)
        assertEquals(Kind.TRANSFER,transfer.kind)
        val snapshot=Ledger.captureAlerts(Snapshot(),listOf(purchase,bill,transfer)).snapshot
        assertEquals(50000L,Ledger.totals(snapshot,"INR").net)
        assertEquals(100000L,Ledger.totals(snapshot,"INR").movement)
        assertEquals(Kind.UNKNOWN,sms("₹500 debited via UPI")!!.kind)
        assertNull(sms("OTP 123456 for ₹500 purchase"))
        assertEquals(Status.FAILED, sms("₹500 not charged on credit card at Cafe")!!.status)
    }
    @Test fun labelledSuccessfulMerchantReceiptWithDateFirstPostsOnce(){
        val text="Transaction Successful\nAmount paid: ५०० INR\nMerchant name: Example Parking\nParking payment\nTransaction date and time: 29/12/2026 at 13:15"
        val time=ReceiptTimes.paymentTime(text,timestamp,zone)
        assertEquals(Instant.parse("2026-12-29T07:45:00Z").toEpochMilli(),time)
        val c=ReceiptCapture(ReceiptParser.fingerprint(text.toByteArray()),Source.RECEIPT,text,"image/png",timestamp,time)
        val s=Ledger.captureReceipt(Snapshot(),c).snapshot
        assertEquals(50000L,Ledger.totals(s,"INR").net)
        assertEquals("Parking",s.entries.single().canonical.category)
        assertEquals(Outcome.DUPLICATE,Ledger.captureReceipt(s,c).outcome)
        assertEquals("",ReceiptParser.parse("Grand total 12.345 INR").amount)
        assertEquals("",ReceiptParser.parse("Amount paid: 500 THB").amount)
        assertFalse(ReceiptParser.successfulMerchant("Transaction successful\nPayment received from Example"))
    }
    @Test fun strictTimestampNeverNormalizesInvalidCalendarDates(){
        assertNull(ReceiptTimes.paymentTime("Paid at 10:00 AM, 31 Feb 2026",timestamp,zone))
        assertNull(ReceiptTimes.paymentTime("Payment time: 2026-12-29 25:00",timestamp,zone))
        assertNull(ReceiptTimes.paymentTime("Payment time: 29/12/2026 13:15",timestamp,zone))
        assertNull(ReceiptTimes.paymentTime("Payment time: 2026-12-30 10:00",timestamp,zone))
        assertNull(ReceiptTimes.paymentTime("Paid at 10:00 AM, 28 Dec 2026\nPayment time: 2026-12-29 13:00",timestamp,zone))
    }
}
