package com.lumafin.app.ledger

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class ReceiptMatchAndLayoutTest {
    private val at=Instant.parse("2026-12-31T18:00:00Z").toEpochMilli()
    private fun raw(merchant:String="Example Market",amount:String="₹500.00",mode:String="UPI")=
        "Paytm\nPaid Successfully\nAmount paid: $amount\nPayee: $merchant\n$mode"
    private fun receipt(text:String=raw(),paidAt:Long?=null)=
        ReceiptCapture("b".repeat(64),Source.RECEIPT,text,"image/png",at,paidAt)
    private fun purchase(id:String="p",party:String="Example Market",minor:Long=50000,
                         time:Long=at-3600000,mode:PaymentMode=PaymentMode.UPI,origin:TimeOrigin=TimeOrigin.SMS):Entry{
        val e=Evidence(Source.SMS,"source-"+id,Kind.PURCHASE,minor,party=party,epochMillis=time,category="Groceries",
            payment=PaymentMetadata(mode=mode,timeOrigin=origin,outgoing=true))
        return Entry(id,e,listOf(e))
    }

    @Test fun splitCurrencyAndAmountLabelsAreReadInExactMinorUnits(){
        val text="Payment successful\nAmount paid\n₹\n1,234.50\nMerchant: Example Market"
        assertEquals("1234.5",ReceiptParser.parse(text).amount)
        assertEquals(123450L,requireNotNull(receipt(text).evidence()).minor)
        assertEquals("1234.5",ReceiptParser.parse(text.replace("Amount paid\n₹","Amount paid: INR")).amount)
    }

    @Test fun signedAndMalformedWrappedAmountsCannotHideBehindAnotherLabel(){
        val prefix="Paid Successfully\nAmount paid: ₹500\nTransaction amount\n₹\n"
        for(bad in listOf("-500","−500","(500)","1,23","500.001","0")){
            val text=prefix+bad+"\nPayee: Example Market"
            assertEquals("Rejected "+bad,"",ReceiptParser.parse(text).amount)
            assertNull(receipt(text).evidence())
        }
    }

    @Test fun conflictingOcrAppsAndSpecificPaymentModesStayInReview(){
        val paytm=raw()
        assertTrue(ReceiptRecognition.chooseForCapture(listOf(paytm,paytm.replace("Paytm","PhonePe")),at).contains(ReceiptRecognition.CONFLICT))
        assertTrue(ReceiptRecognition.chooseForCapture(listOf(paytm,paytm.replace("UPI","credit card")),at).contains(ReceiptRecognition.CONFLICT))
        // A generic card label may safely be refined to the same card class.
        val card=raw(mode="card")
        assertFalse(ReceiptRecognition.chooseForCapture(listOf(card,card.replace("card","debit card")),at).contains(ReceiptRecognition.CONFLICT))
    }

    @Test fun supplementaryDocumentPageCannotInventMerchantOrPaymentMode(){
        val page="Paid Successfully\nAmount paid: ₹500"
        val invented=ReceiptRecognition.document(listOf(page,"Merchant: Example Market"),at=at)
        assertTrue(invented.contains(ReceiptRecognition.CONFLICT))
        assertNull(receipt(invented).evidence())
        assertTrue(ReceiptRecognition.document(listOf(page,"UPI"),at=at).contains(ReceiptRecognition.CONFLICT))
        val complete=raw()
        assertFalse(ReceiptRecognition.document(listOf(complete,"Support information"),at=at).contains(ReceiptRecognition.CONFLICT))
    }

    @Test fun receiptWithoutReferenceSuggestsPurchaseButNeverAutoPosts(){
        val p=purchase()
        val c=receipt()
        val saved=Ledger.captureReceipt(Snapshot(entries=listOf(p)),c)
        assertEquals(Outcome.REVIEW,saved.outcome)
        assertEquals(listOf(p),saved.snapshot.entries)
        val r=saved.snapshot.reviews.single()
        assertTrue(Ledger.isReceiptLinkSuggestion(r))
        assertEquals(listOf(p.id),r.candidates)
        assertFalse(r.canKeepSeparate)
        assertFalse(Ledger.readyToSort(r))
        assertEquals(50000L,Ledger.totals(saved.snapshot,"INR").net)
        val linked=Ledger.resolveExpected(saved.snapshot,r,target=p)
        assertEquals(Outcome.ATTACHED,linked.outcome)
        assertEquals(p.canonical,linked.snapshot.entries.single().canonical)
        assertEquals(r.evidence,linked.snapshot.entries.single().evidence.last())
        assertEquals(Kind.UNKNOWN,linked.snapshot.entries.single().evidence.last().kind)
        assertEquals(ReviewAction.LINK,linked.snapshot.reviewHistory.single().action)
        assertEquals(50000L,Ledger.totals(linked.snapshot,"INR").net)
        assertEquals(Outcome.DUPLICATE,Ledger.captureReceipt(linked.snapshot,c).outcome)
    }

    @Test fun weakReceiptMatchRejectsWrongMerchantAmountDateModeAndFutureRecords(){
        for(p in listOf(purchase(party="Other Market"),purchase(minor=50100),
            purchase(time=at-8*86_400_000L),purchase(time=at+1000),
            purchase(mode=PaymentMode.CREDIT_CARD))){
            val saved=Ledger.captureReceipt(Snapshot(entries=listOf(p)),receipt())
            assertTrue(saved.snapshot.reviews.single().candidates.isEmpty())
            assertEquals(listOf(p),saved.snapshot.entries)
        }
    }

    @Test fun multipleSimilarPurchasesRequireExplicitSelectionAndRecheckStaleTarget(){
        val a=purchase("a")
        val b=purchase("b",time=at-7200000)
        val s=Ledger.captureReceipt(Snapshot(entries=listOf(a,b)),receipt()).snapshot
        val r=s.reviews.single()
        assertEquals(listOf("a","b"),r.candidates)
        assertEquals(100000L,Ledger.totals(s,"INR").net)
        val edited=a.copy(canonical=a.canonical.copy(minor=60000))
        val latest=s.copy(entries=listOf(edited,b))
        assertTrue(runCatching{Ledger.resolveExpected(latest,r,target=a)}.isFailure)
        assertEquals(latest,Ledger.resolve(latest,r.id,targetId=a.id).snapshot)
        val linked=Ledger.resolveExpected(s,r,target=b).snapshot
        assertEquals(a,linked.entries.first())
        assertEquals(b.canonical,linked.entries.last().canonical)
        assertEquals(100000L,Ledger.totals(linked,"INR").net)
    }

    @Test fun laterBankCaptureCanSurfaceReceiptSuggestionWithoutPostingReceipt(){
        val first=Ledger.captureReceipt(Snapshot(),receipt()).snapshot
        assertTrue(first.entries.isEmpty())
        assertTrue(first.reviews.single().candidates.isEmpty())
        val next=Ledger.captureAlerts(first,listOf(purchase().canonical)).snapshot
        assertTrue(Ledger.isReceiptLinkSuggestion(next.reviews.single()))
        assertEquals(50000L,Ledger.totals(next,"INR").net)
        assertEquals(1,next.entries.size)
    }

    @Test fun knownPaymentTimeMustAgreeWithinPrintedMinute(){
        val paidAt=at-3600000
        val c=receipt(raw()+"\nTransaction date: 2026-12-31 17:00",paidAt)
        val near=purchase(time=paidAt+60_000,origin=TimeOrigin.PAYMENT)
        val late=purchase("late",time=paidAt+61_000,origin=TimeOrigin.PAYMENT)
        val s=Ledger.captureReceipt(Snapshot(entries=listOf(near,late)),c).snapshot
        assertEquals(listOf(near.id),s.reviews.single().candidates)
    }
}
