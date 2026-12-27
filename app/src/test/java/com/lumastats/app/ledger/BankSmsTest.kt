package com.lumastats.app.ledger

import org.junit.Assert.*
import org.junit.Test

class BankSmsTest {
    private val allowed = setOf("VM-EXBANK", "AD-EXCARD")
    private val time = 1_790_000_000_000L
    private fun parse(body: String, sender: String = "VM-EXBANK", id: String = "inbox:1:$time") =
        BankSms.candidate(sender,body,id,time,allowed)
    @Test fun exactSenderOnly() {
        assertNull(parse("INR 500 debited","UNAPPROVED"))
        assertNull(parse("INR 500 debited","VM-EXBANKX"))
        assertNotNull(parse("INR 500 debited","vm-exbank"))
    }
    @Test fun otpAndCodeIgnoredEvenWithAmount() {
        assertNull(parse("OTP 789012 for INR 500 purchase on your credit card"))
        assertNull(parse("Verification code 999999 for INR 500 purchase"))
        assertNull(parse("Do not disclose CVV. INR 500 debited"))
    }
    @Test fun nonPaymentIgnored() { assertNull(parse("Your card limit is INR 50,000")) }
    @Test fun statementAndDueReminderIgnored() {
        assertNull(parse("Credit card statement generated. Payment due INR 500"))
        assertNull(parse("Payment reminder: INR 500 due"))
    }
    @Test fun explicitCardPurchaseSuggested() {
        val e=parse("INR 500 spent on your credit card at CAFE. Available credit limit INR 20,000")!!
        assertEquals(Kind.PURCHASE,e.kind); assertEquals(50000L,e.minor); assertEquals(Status.SETTLED,e.status)
        assertEquals("Alert from VM-EXBANK",e.party); assertEquals("",e.reference); assertEquals("",e.account)
    }
    @Test fun balanceExcludedFromPaymentAmount() {
        val e=parse("INR 1,234.50 debited. Avl bal INR 50,000")!!
        assertEquals(123450L,e.minor)
    }
    @Test fun unknownDebitNotAssumedExpense() {
        assertEquals(Kind.UNKNOWN,parse("INR 500 debited via UPI")!!.kind)
        assertEquals(Kind.UNKNOWN,parse("INR 500 credited to account")!!.kind)
    }
    @Test fun billSettlementSeparate() {
        assertEquals(Kind.CARD_SETTLEMENT,parse("Your credit card bill paid INR 500")!!.kind)
    }
    @Test fun multiplePayableAmountsSkipped() {
        assertNull(parse("Payment successful INR 500 and INR 700"))
    }
    @Test fun tollAndTopupDifferent() {
        assertEquals(Kind.TOLL,parse("INR 150 deducted for FASTag toll")!!.kind)
        assertEquals(Kind.WALLET_TOPUP,parse("FASTag recharge successful INR 500")!!.kind)
    }
    @Test fun failedNotExpense() {
        val e=parse("Payment failed INR 500")!!
        assertEquals(Status.FAILED,e.status)
        assertEquals(0L,Ledger.totals(Ledger.queueSms(Snapshot(),e).snapshot,"INR").net)
    }
    @Test fun capturedPurchaseIsPendingReviewNotPosted() {
        val e=parse("INR 500 spent on your credit card")!!
        val r=Ledger.queueSms(Snapshot(),e)
        assertEquals(Outcome.REVIEW,r.outcome); assertEquals(0L,Ledger.totals(r.snapshot,"INR").net)
        assertEquals(e,r.snapshot.reviews.single().evidence)
    }
    @Test fun inboxReplayIsIdempotentAfterCorrection() {
        val e=parse("INR 500 spent on your credit card")!!
        val captured=Ledger.queueSms(Snapshot(),e).snapshot
        val corrected=e.copy(party="Cafe")
        val verified=Ledger.ingest(captured.copy(reviews=emptyList()),corrected).snapshot
        val replay=Ledger.queueSms(verified,e)
        assertEquals(Outcome.DUPLICATE,replay.outcome); assertEquals(50000L,Ledger.totals(replay.snapshot,"INR").net)
        assertTrue(replay.snapshot.reviews.isEmpty())
    }
    @Test fun inboxReplayIsIdempotentAfterDismissal() {
        val e=parse("INR 500 spent on your credit card")!!
        val captured=Ledger.queueSms(Snapshot(),e).snapshot
        val dismissed=Ledger.resolve(captured,captured.reviews.single().id,dismiss=true).snapshot
        assertEquals(Outcome.DUPLICATE,Ledger.queueSms(dismissed,e).outcome)
    }
    @Test fun twoProviderRowsDoNotCollapseByAmount() {
        val a=parse("INR 500 spent on your credit card",id="inbox:1:$time")!!
        val b=parse("INR 500 spent on your credit card",id="inbox:2:$time")!!
        val result=Ledger.queueSms(Ledger.queueSms(Snapshot(),a).snapshot,b).snapshot
        assertEquals(2,result.reviews.size)
    }
    @Test fun cardPurchaseAndBillImportedThenVerifiedCountOnce() {
        val purchase=parse("INR 500 spent on your credit card",id="inbox:1:$time")!!.copy(party="Cafe")
        val settlement=parse("Your credit card bill paid INR 500",id="inbox:2:$time")!!.copy(party="Card")
        val ledger=Ledger.ingest(Ledger.ingest(Snapshot(),purchase).snapshot,settlement).snapshot
        assertEquals(50000L,Ledger.totals(ledger,"INR").net)
        assertEquals(50000L,Ledger.totals(ledger,"INR").movement)
    }
    @Test fun malformedSenderIdsAreRejected() {
        assertEquals(setOf("VM-EXBANK","AD-EXCARD"),BankSms.approvedSenders(" VM-EXBANK, ad-excard, ' OR 1=1; "))
    }
}
