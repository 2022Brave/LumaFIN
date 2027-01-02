package com.lumafin.app.ledger

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

/** Synthetic, anonymized arrangements modeled on the four share examples. */
class PhonePeReceiptRegressionTest {
    private val zone=ZoneId.of("Asia/Kolkata")
    private val at=Instant.parse("2027-01-02T16:00:00Z").toEpochMilli()
    private fun phone(amount:String,merchant:String,time:String,ref:String="123456789012",banking:Boolean=true):String =
        "Transaction Successful\n$time on 02 Jan 2027\nPaid to\n$merchant $amount\nexample@bank\n"+
            (if(banking)"Banking Name : Not Received\n" else "")+
            "Transfer Details\nPhonePe Transaction ID\nT000000000000000000\nDebited from\n000000XXXXXXXX42 $amount\nUPI Ref No : $ref"
    private fun capture(text:String):ReceiptCapture=ReceiptCapture(ReceiptParser.fingerprint(text.toByteArray()),Source.RECEIPT,text,"image/png",at,ReceiptTimes.paymentTime(text,at,zone))
    @Test fun threePhonePeLayoutsRecognizeAmountRecipientReferenceAndPrintedTime(){
        val examples=listOf(
            Triple("₹100","Example Sweets","07:51 pm"),
            Triple("150 ₹","Example Cafe","07:25 pm"),
            Triple("₹ 120.00","Example Service Station","01:22 pm"))
        val expected=listOf("2027-01-02T14:21:00Z","2027-01-02T13:55:00Z","2027-01-02T07:52:00Z")
        for((i,x) in examples.withIndex()){
            val text=phone(x.first,x.second,x.third,banking=i!=0)
            assertTrue(ReceiptParser.explicitSuccess(text))
            val c=capture(text)
            val e=requireNotNull(c.evidence())
            assertEquals(listOf(10000L,15000L,12000L)[i],e.minor)
            assertEquals(x.second,e.party)
            assertEquals("PhonePe",e.payment.app)
            assertEquals(PaymentMode.UPI,e.payment.mode)
            assertEquals("upi:123456789012",e.reference)
            assertEquals(Instant.parse(expected[i]).toEpochMilli(),e.epochMillis)
            assertEquals(TimeOrigin.PAYMENT,e.payment.timeOrigin)
            assertEquals(Status.SETTLED,e.status)
            // A successful transfer to a named person is not inherently a purchase.
            assertEquals(Kind.UNKNOWN,e.kind)
            val saved=Ledger.captureReceipt(Snapshot(),c)
            assertTrue(Ledger.readyToSort(saved.snapshot.reviews.single()))
            val sorted=Ledger.sortReview(saved.snapshot,saved.snapshot.reviews.single().id,"Food").snapshot
            assertEquals(e.minor,Ledger.totals(sorted,"INR").net)
            assertEquals(Outcome.DUPLICATE,Ledger.captureReceipt(sorted,c).outcome)
        }
    }
    @Test fun statusNegationIsScopedAndConflictingAmountsStayUnposted(){
        val raw=phone("₹100","Example Cafe","07:51 pm")
        assertFalse(ReceiptParser.explicitSuccess(raw+"\nPayment not received"))
        assertFalse(ReceiptParser.explicitSuccess(raw+"\nPayment pending"))
        assertFalse(ReceiptParser.explicitSuccess(raw.replace("Banking Name : Not Received","Payment not received")))
        val different=raw.replace("000000XXXXXXXX42 ₹100","000000XXXXXXXX42 ₹150")
        assertEquals("",ReceiptParser.parse(different).amount)
        assertNull(capture(different).evidence())
        assertNull(capture(raw+"\nUPI Ref No: 654321098765").evidence())
        val signed=raw.replace("000000XXXXXXXX42 ₹100","000000XXXXXXXX42 −₹100")
        assertNull(capture(signed).evidence())
        assertTrue(ReceiptTimes.assess(raw+"\nPayment date: 2027-01-02 18:00",at,zone).conflict)
        assertEquals(ReceiptRecognition.CONFLICT,ReceiptRecognition.choose(listOf(raw,raw+"\nPayment pending"),at=at))
    }
    @Test fun geometryReassemblesSameRowWithoutCreatingDigits(){
        val lines=listOf(ReceiptLayout.Line("₹100",200,40,57),ReceiptLayout.Line("Paid to",10,10,25),ReceiptLayout.Line("Example Market",15,41,56),ReceiptLayout.Line("example@bank",15,65,78))
        assertEquals("Paid to\nExample Market ₹100\nexample@bank",ReceiptLayout.readingRows(lines))
    }
    @Test fun paytmWrittenAmountAndTimestampStillRecognized(){
        val text="Paytm\nPaid Successfully\n₹75\nRupees Seventy Five Only\nTo: Example Cafe\nUPI ID: sample@bank\nHDFC Bank RuPay Credit\nCard - XX42\nUPI Ref No: 123456789012\n07:23 PM, 28 Dec 2026"
        val e=requireNotNull(capture(text).evidence())
        assertEquals(7500L,e.minor)
        assertEquals("Example Cafe",e.party)
        assertEquals("42",e.payment.cardSuffix)
        assertEquals(Instant.parse("2026-12-28T13:53:00Z").toEpochMilli(),e.epochMillis)
    }
}
