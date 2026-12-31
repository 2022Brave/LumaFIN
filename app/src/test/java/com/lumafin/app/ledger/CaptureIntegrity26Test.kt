package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test

class CaptureIntegrity26Test {
    private val sender="AD-HDFCBK-S"
    private val now=1798690000000L
    private val reference="upi:123456789012"
    private fun sms(text:String,id:String="sms")=BankSms.assess(sender,text,id,now,setOf(sender))
    private fun capture(text:String,source:Source=Source.RECEIPT)=
        ReceiptCapture(ReceiptParser.fingerprint(text.toByteArray()),source,text,
            if(source==Source.RECEIPT)"image/png" else "text/plain",now)

    @Test fun explicitReferenceLayoutsAndNoPrefixGuessing(){
        assertEquals(reference,PaymentReference.extract("UPI Txn ID:\n123456789012"))
        assertEquals(reference,PaymentReference.extract("UPI Ref. No.: 123456789012"))
        assertEquals(reference,PaymentReference.extract("UPI ref १२३४५६७८९०१२"))
        assertEquals("",PaymentReference.extract("UPI ref 123456789012-34"))
        assertEquals("",PaymentReference.extract("UPI ref 1234567890123"))
        assertEquals("",PaymentReference.extract("RRN: 123456789012"))
        assertEquals(reference,PaymentReference.extract("UPI ref 123456789012; UPI RRN 123456789012"))
    }

    @Test fun exactAmountsDoNotTurnNegativeOrRangeIntoPositiveSpending(){
        assertEquals("",SharedText.parse("-₹500 paid").amount)
        assertEquals("",SharedText.parse("−500 INR paid").amount)
        assertEquals("",SharedText.parse("− ₹500 paid").amount)
        assertEquals("",SharedText.parse("500 – 600 INR paid").amount)
        assertEquals("",SharedText.parse("₹500-600 paid").amount)
        assertEquals("",SharedText.parse("₹500 – 600 paid").amount)
        assertEquals("",SharedText.parse("₹ -500 paid; INR 300").amount)
        assertEquals("",SharedText.parse("(₹500) paid; INR 300").amount)
        assertEquals("",SharedText.parse("₹ +500 paid; INR 300").amount)
        assertEquals("",SharedText.parse("500 - 600 INR paid; INR 300").amount)
        assertEquals("500",SharedText.parse("₹৫০০ paid").amount)
        assertNull(capture("Payment successful -₹500\nAmount paid: ₹500\nMerchant: Example Cafe").evidence())
        assertNull(capture("Payment successful\nAmount paid: (500)\nAmount: ₹500\nMerchant: Example Cafe").evidence())
        assertEquals("500",SharedText.parse("₹500. paid").amount)
        val signedReceipt="Payment successful\nAmount paid -500\nMerchant: Example Cafe"
        assertNull(capture(signedReceipt).evidence())
        assertNull(capture("Payment successful\nAmount paid: -₹500\nMerchant: Example Cafe").evidence())
        assertEquals(ReceiptRecognition.CONFLICT,ReceiptRecognition.choose(listOf(signedReceipt,signedReceipt.replace("-500","500"))))
        val e=PaymentNotification.candidate("com.phonepe.app","","₹५०० आपके खाते से काटे गए UPI","id",now,setOf("com.phonepe.app"))!!
        assertEquals(50000L,e.minor)
        assertTrue(e.payment.outgoing)
        assertEquals("PhonePe",e.payment.app)
        assertEquals(TimeOrigin.NOTIFICATION,e.payment.timeOrigin)
    }

    @Test fun conflictingReferenceIsAnUnresolvedAlertNotAPurchase(){
        val text="UPI payment successful INR 500\nMerchant: Example Cafe\nUPI Ref 123456789012\nUPI Ref 123456789013"
        val result=sms(text)
        assertEquals(AlertReason.REFERENCE_CONFLICT,result.reason)
        assertNull(result.evidence)
        val signals=SmsIntelligence.observations(sender,text,"sms",now,result)
        assertNotNull(signals.unresolved)
        val s=SmsFinancialBook.capture(Snapshot(),listOf(signals),emptySet())
        assertEquals(1,s.unreadPayments.size)
        assertEquals(0L,Ledger.totals(s,"INR").net)
        assertNull(PaymentNotification.candidate("com.phonepe.app","Payment successful",text,"id",now,setOf("com.phonepe.app")))
        // A previously handled source is not reopened as a second unresolved alert.
        val existing=Ledger.ingest(Snapshot(),purchase("sms")).snapshot
        assertTrue(SmsFinancialBook.capture(existing,listOf(signals),emptySet()).unreadPayments.isEmpty())
    }

    @Test fun receiptLabelsCorroborateInlineValueAndConflictsStayUnposted(){
        val clear="Payment successful\nAmount sent: INR 500\nMerchant: Example Cafe\nUPI Txn ID: 123456789012"
        val event=capture(clear).evidence()!!
        assertEquals(50000L,event.minor)
        assertEquals(Status.SETTLED,event.status)
        assertEquals(reference,event.reference)
        val conflict="Payment successful: ₹500\nAmount paid: ₹600\nMerchant: Example Cafe"
        assertEquals("",ReceiptParser.parse(conflict).amount)
        for(source in listOf(Source.RECEIPT,Source.SHARED_TEXT)){
            val original=capture(conflict,source)
            assertNull(original.evidence())
            val s=Ledger.captureReceipt(Snapshot(),original).snapshot
            assertEquals(1,s.receipts.size)
            assertTrue(s.entries.isEmpty())
            assertEquals(1,Ledger.unresolvedReceipts(s).size)
            assertNull(capture(clear+"\nUPI RRN 123456789013",source).evidence())
        }
        assertEquals("",ReceiptParser.parse("Payment successful: ₹500\n₹600").amount)
        assertEquals("",ReceiptParser.parse("Payment successful: ₹500\nCashback ₹30").amount)
    }

    @Test fun incompatibleOcrPassesAreNotMixed(){
        val base="Payment successful\nAmount paid: ₹500\nMerchant: Example Cafe\nCard ending 1234\nA/c XX1234"
        assertEquals(ReceiptRecognition.CONFLICT,ReceiptRecognition.choose(listOf(base,base.replace("Example Cafe","Example Pharmacy"))))
        assertEquals(ReceiptRecognition.CONFLICT,ReceiptRecognition.choose(listOf(base,base.replace("Card ending 1234","Card ending 9876"))))
        assertEquals(ReceiptRecognition.CONFLICT,ReceiptRecognition.choose(listOf(base,base.replace("A/c XX1234","A/c XX5678"))))
        assertEquals(ReceiptRecognition.CONFLICT,ReceiptRecognition.choose(emptyList(),"Payment successful: ₹500\nAmount paid: ₹600"))
        assertEquals(ReceiptRecognition.CONFLICT,ReceiptRecognition.choose(listOf(base+"\nPayment time: 2026-12-29 10:00",base+"\nPayment time: 2026-12-29 11:00")))
    }

    private fun purchase(id:String,minor:Long=50000)=Evidence(Source.SMS,id,Kind.PURCHASE,minor,
        party="Example Cafe",epochMillis=now,reference=reference)
    private fun debit(id:String,minor:Long)=purchase(id,minor).copy(kind=Kind.UNKNOWN,party="Alert from HDFCBK",payment=PaymentMetadata(outgoing=true))

    @Test fun referenceCollisionNeverBecomesASortableDuplicate(){
        // When both contradictory alerts are available before posting, do
        // not arbitrarily choose one amount (regardless of import order).
        for(order in listOf(listOf(purchase("purchase"),debit("uncertain",60000)),listOf(debit("uncertain",60000),purchase("purchase")))){
            val s=Ledger.captureAlerts(Snapshot(),order).snapshot
            assertTrue(s.entries.isEmpty())
            assertEquals(0L,Ledger.totals(s,"INR").net)
            assertEquals(2,s.reviews.size)
            assertTrue(s.reviews.none{Ledger.readyToSort(it)||it.canKeepSeparate})
            assertEquals(Outcome.DUPLICATE,Ledger.captureAlerts(s,order).outcome)
        }
        // If the purchase had already been posted, never erase history on
        // arrival of contradictory supporting evidence.
        val recorded=Ledger.captureAlerts(Snapshot(),listOf(purchase("purchase"))).snapshot
        val conflicted=Ledger.captureAlerts(recorded,listOf(debit("uncertain",60000))).snapshot
        assertEquals(recorded.entries,conflicted.entries)
        assertEquals(50000L,Ledger.totals(conflicted,"INR").net)
        val r=conflicted.reviews.single()
        assertFalse(Ledger.readyToSort(r))
        assertFalse(r.canKeepSeparate)
        assertEquals(listOf(recorded.entries.single().id),r.candidates)
        assertEquals(conflicted,Ledger.resolve(conflicted,r.id,keepSeparate=true).snapshot)
        // A legacy snapshot with duplicate reference owners must never attach
        // to one owner simply because its amount happens to match.
        val a=purchase("a");val b=purchase("b",60000)
        val prior=Snapshot(entries=listOf(Entry("a",a,listOf(a)),Entry("b",b,listOf(b))))
        val s=Ledger.captureAlerts(prior,listOf(debit("new",50000))).snapshot
        assertEquals(prior.entries,s.entries)
        assertEquals(setOf("a","b"),s.reviews.single().candidates.toSet())
    }

    @Test fun failedAndSettledReferenceRemainOutsideTotalsInEitherOrder(){
        val a=purchase("paid")
        val b=purchase("failed").copy(status=Status.FAILED)
        for(order in listOf(listOf(a,b),listOf(b,a))){
            val s=Ledger.captureAlerts(Snapshot(),order).snapshot
            assertEquals(0L,Ledger.totals(s,"INR").net)
            assertEquals(2,s.reviews.size)
            assertTrue(s.reviews.none{Ledger.readyToSort(it)||it.canKeepSeparate})
        }
        val failedFirst=Ledger.captureAlerts(Snapshot(),listOf(b)).snapshot
        val next=Ledger.captureAlerts(failedFirst,listOf(a)).snapshot
        assertEquals(0L,Ledger.totals(next,"INR").net)
        assertEquals(2,next.reviews.size)
        val receipt=capture("Payment successful\nAmount paid: INR 500\nMerchant: Example Cafe\nUPI Ref 123456789012")
        assertTrue(Ledger.captureReceipt(failedFirst,receipt).snapshot.entries.isEmpty())
        // Pending is not a contradictory terminal status.
        val pending=b.copy(status=Status.PENDING)
        assertEquals(50000L,Ledger.totals(Ledger.captureAlerts(Snapshot(),listOf(pending,a)).snapshot,"INR").net)
    }

    @Test fun ambiguousNotificationQueuesEncryptedMinimalMarker(){
        val pkg="com.phonepe.app"
        val text="UPI payment successful INR 500. UPI Ref 123456789012. UPI Ref 123456789013"
        val a=PaymentNotification.assess(pkg,"Payment",text,"native-key",now,setOf(pkg))
        assertNull(a.event)
        assertNotNull(a.unresolved)
        assertEquals("PHONEPE",a.unresolved!!.issuer)
        assertEquals(64,a.unresolved!!.sourceId.length)
        var snapshot=SmsFinancialBook.capture(Snapshot(),listOf(SmsSignals(unresolved=a.unresolved)),emptySet())
        assertEquals(1,snapshot.unreadPayments.size)
        assertEquals(snapshot,SmsFinancialBook.capture(snapshot,listOf(SmsSignals(unresolved=a.unresolved)),emptySet()))
        snapshot=SmsFinancialBook.dismissUnread(snapshot,a.unresolved!!.sourceId).snapshot
        assertTrue(SmsFinancialBook.capture(snapshot,listOf(SmsSignals(unresolved=a.unresolved)),emptySet()).unreadPayments.single().dismissed)
        assertNull(PaymentNotification.assess(pkg,"OTP","Do not share OTP 1234", "otp",now,setOf(pkg)).unresolved)
        assertNull(PaymentNotification.assess(pkg,"Payment",text,"native-key",now,emptySet()).unresolved)
    }

    @Test fun rescanCannotOverwriteConflictingPrintedDetails(){
        val old=debit("alert",50000).copy(party="Example Cafe",
            account="••••1234",payment=PaymentMetadata(cardSuffix="1234",timeOrigin=TimeOrigin.PAYMENT,outgoing=true))
        val prior=Ledger.captureAlerts(Snapshot(),listOf(old)).snapshot
        listOf(old.copy(account="••••9999"),old.copy(party="Different Cafe"),
            old.copy(payment=old.payment.copy(cardSuffix="9876")),old.copy(epochMillis=now+60_000),
            old.copy(kind=Kind.PURCHASE,epochMillis=now+60_000)).forEach{
            assertEquals(prior,Ledger.captureAlerts(prior,listOf(it)).snapshot)
        }
        val refined=old.copy(kind=Kind.PURCHASE,payment=old.payment.copy(timeOrigin=TimeOrigin.SMS),epochMillis=now+60_000)
        val result=Ledger.captureAlerts(prior,listOf(refined)).snapshot.entries.single().canonical
        assertEquals(now,result.epochMillis)
        assertEquals(TimeOrigin.PAYMENT,result.payment.timeOrigin)
    }

    @Test fun conflictingLearnedAliasesVetoInsteadOfBeingOmitted(){
        fun row(id:String,party:String,category:String)=purchase(id).copy(reference="",party=party,category=category,categoryOrigin=CategoryOrigin.USER)
        fun snapshot(vararg data:Evidence)=Snapshot(entries=data.map{Entry(it.sourceId,it,listOf(it))})
        val a=row("a","North River Books","Shopping")
        val b=row("b","South River Books","Shopping")
        val c=row("c","East River Books","Shopping")
        val target=row("target","West River Books","Other").copy(categoryOrigin=CategoryOrigin.UNSPECIFIED)
        val good=snapshot(a,b,c)
        assertEquals(LocalCategoryHint("Shopping",3),LocalCategoryModel.suggest(good,target))
        assertNull(LocalCategoryModel.suggest(snapshot(a,b,c,c.copy(sourceId="conflict",category="Food")),target))
        val first=row("1","North–River Books","Shopping")
        val same=row("2","North-River Books","Shopping")
        assertNull(LocalCategoryModel.suggest(snapshot(first,same),target))
        val preference=MerchantLearning.setPreference(good,"East River Books","INR",null).snapshot
        assertNull(LocalCategoryModel.suggest(preference,target))
    }
}
