package com.lumastats.app.ledger
import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class LedgerTest {
    private val date = Instant.parse("2026-12-27T12:00:00Z").toEpochMilli()
    private var seq = 0
    private fun tx(kind: Kind = Kind.PURCHASE, minor: Long = 50000, source: Source = Source.MANUAL,
                   reference: String = "", party: String = "Cafe", status: Status = Status.SETTLED,
                   originalId: String? = null, currency: String = "INR", time: Long = date, trip: String = "Haridwar",
                   category: String = "Food", account: String = "Card") =
        Evidence(source, "event-${++seq}", kind, minor, currency, party, account, time, status, reference, originalId, trip, category)
    private fun add(vararg e: Evidence): Snapshot = e.fold(Snapshot()) { s, item -> Ledger.ingest(s, item).snapshot }
    private fun total(s: Snapshot) = Ledger.totals(s, "INR").net
    @Test fun creditCardBillNotExpense() {
        val s = add(tx(), tx(Kind.CARD_SETTLEMENT, party = "Card bill"))
        assertEquals(50000L, total(s)); assertEquals(50000L, Ledger.totals(s, "INR").movement)
        assertEquals(2, s.entries.size)
    }
    @Test fun billPaymentAloneIsNotExpense() { assertEquals(0L, total(add(tx(Kind.CARD_SETTLEMENT)))) }
    @Test fun cardPaymentAndReceiptReferenceMatch() {
        val s = add(tx(source = Source.SMS, reference = "upi:123"), tx(source = Source.RECEIPT, reference = "upi:123"))
        assertEquals(50000L, total(s)); assertEquals(2, s.entries.single().evidence.size)
    }
    @Test fun repeatSourceReplayIsIdempotent() { val e = tx(); assertEquals(1, add(e,e,e).entries.size) }
    @Test fun conflictingSourceIdGoesToReview() {
        val e = tx()
        val s = add(e, e.copy(minor = 100000))
        assertEquals(50000L, total(s)); assertEquals(1, s.reviews.size)
    }
    @Test fun sameAmountDifferentReferenceIsNotDuplicate() {
        val s = add(tx(reference="upi:1"),tx(reference="upi:2"))
        assertEquals(100000L,total(s)); assertTrue(s.reviews.isEmpty())
    }
    @Test fun weakDuplicateRequiresReviewAndExplicitLink() {
        val s = add(tx(source=Source.SMS),tx(source=Source.RECEIPT))
        assertEquals(50000L,total(s)); assertEquals(1,s.reviews.size)
        val result=Ledger.resolve(s,s.reviews.single().id,targetId=s.entries.single().id)
        assertEquals(Outcome.ATTACHED,result.outcome); assertEquals(50000L,total(result.snapshot))
    }
    @Test fun twoGenuinePaymentsCanBeKept() {
        val s=add(tx(),tx())
        val result=Ledger.resolve(s,s.reviews.single().id,keepSeparate=true)
        assertEquals(100000L,total(result.snapshot)); assertTrue(result.snapshot.reviews.isEmpty())
    }
    @Test fun differentAmountsWithSameReferenceConflict() {
        val s=add(tx(reference="upi:1"),tx(minor=60000,reference="upi:1"))
        assertEquals(50000L,total(s)); assertFalse(s.reviews.single().canKeepSeparate)
    }
    @Test fun ownedTransferDoesNotCount() {
        val s=add(tx(Kind.TRANSFER,reference="bank:1",account="Savings"),tx(Kind.TRANSFER,reference="bank:1",account="Current"))
        assertEquals(0L,total(s)); assertEquals(1,s.entries.size)
    }
    @Test fun cashWithdrawThenPurchase() {
        assertEquals(20000L,total(add(tx(Kind.CASH_WITHDRAWAL,100000),tx(Kind.CASH_PURCHASE,20000))))
    }
    @Test fun fastagRechargeAndToll() { assertEquals(15000L,total(add(tx(Kind.WALLET_TOPUP,100000),tx(Kind.TOLL,15000)))) }
    @Test fun failedAndPendingExcluded() { assertEquals(0L,total(add(tx(status=Status.FAILED,party="A"),tx(status=Status.PENDING,party="B")))) }
    @Test fun pendingPromotesToSettledWithVerifiedRef() {
        val s=add(tx(status=Status.PENDING,reference="upi:1"),tx(status=Status.SETTLED,reference="upi:1",source=Source.STATEMENT))
        assertEquals(50000L,total(s)); assertEquals(Status.SETTLED,s.entries.single().canonical.status)
    }
    @Test fun settledCannotBeSilentlyDowngraded() {
        val s=add(tx(reference="upi:1"),tx(status=Status.FAILED,reference="upi:1"))
        assertEquals(50000L,total(s)); assertEquals(1,s.reviews.size)
    }
    @Test fun linkedRefundReducesOriginal() {
        val base=add(tx())
        val s=Ledger.ingest(base,tx(Kind.REFUND,20000,originalId=base.entries.single().id)).snapshot
        assertEquals(30000L,total(s)); assertEquals(30000L,Ledger.categories(s,"INR")["Food"])
    }
    @Test fun unlinkedAndOversizedRefundsExcluded() {
        val base=add(tx())
        val s=Ledger.ingest(base,tx(Kind.REFUND,60000,originalId=base.entries.single().id)).snapshot
        val s2=Ledger.ingest(s,tx(Kind.REFUND,20000)).snapshot
        assertEquals(50000L,total(s2)); assertEquals(2,s2.reviews.size)
    }
    @Test fun accumulatedRefundsCannotExceedOriginal() {
        val base=add(tx())
        val id=base.entries.single().id
        val s=Ledger.ingest(base,tx(Kind.REFUND,30000,originalId=id,reference="bank:refund1")).snapshot
        val s2=Ledger.ingest(s,tx(Kind.REFUND,30000,originalId=id,reference="bank:refund2")).snapshot
        assertEquals(20000L,total(s2)); assertEquals(1,s2.reviews.size)
    }
    @Test fun repeatedRefundEvidenceDoesNotReduceTwice() {
        val base=add(tx())
        val id=base.entries.single().id
        val a=Ledger.ingest(base,tx(Kind.REFUND,10000,originalId=id,reference="bank:r")).snapshot
        val b=Ledger.ingest(a,tx(Kind.REFUND,10000,originalId=id,reference="bank:r",source=Source.RECEIPT)).snapshot
        assertEquals(40000L,total(b))
    }
    @Test fun reimbursementReducesPersonalShare() {
        val base=add(tx(minor=100000))
        val s=Ledger.ingest(base,tx(Kind.REIMBURSEMENT,40000,originalId=base.entries.single().id,party="Friend")).snapshot
        assertEquals(60000L,total(s)); assertEquals(0L,Ledger.totals(s,"INR").income)
    }
    @Test fun emiPrincipalAndLoanDisbursementExcludedFeeIncluded() {
        val s=add(tx(minor=500000),tx(Kind.PRINCIPAL,100000),tx(Kind.FEE,10000),tx(Kind.LOAN_DISBURSEMENT,900000))
        assertEquals(510000L,total(s)); assertEquals(0L,Ledger.totals(s,"INR").income)
    }
    @Test fun refundableDepositNotExpense() { assertEquals(0L,total(add(tx(Kind.REFUNDABLE_DEPOSIT),tx(Kind.DEPOSIT_RETURN)))) }
    @Test fun currenciesNeverCombined() {
        val s=add(tx(),tx(currency="USD"))
        assertEquals(50000L,total(s)); assertEquals(50000L,Ledger.totals(s,"USD").net)
    }
    @Test fun refundInOtherTripReducesOriginalTripAndPeriod() {
        val base=add(tx())
        val s=Ledger.ingest(base,tx(Kind.REFUND,10000,trip="Other",time=date+86400000,originalId=base.entries.single().id)).snapshot
        assertEquals(40000L,Ledger.totals(s,"INR","Haridwar",LocalDate.parse("2026-12-27"),LocalDate.parse("2026-12-27"),ZoneId.of("UTC")).net)
        assertEquals(0L,Ledger.totals(s,"INR","Other").net)
    }
    @Test fun unknownIsQuarantined() { val s=add(tx(Kind.UNKNOWN)); assertEquals(0L,total(s)); assertEquals(1,s.reviews.size) }
    @Test fun dismissedObservationRemainsIdempotent() {
        val e=tx(Kind.UNKNOWN)
        val s=add(e); val d=Ledger.resolve(s,s.reviews.single().id,dismiss=true)
        assertEquals(Outcome.DUPLICATE,Ledger.ingest(d.snapshot,e).outcome)
    }
    @Test fun incomeKeptSeparate() { val s=add(tx(Kind.INCOME,100000)); assertEquals(0L,total(s)); assertEquals(100000L,Ledger.totals(s,"INR").income) }
    @Test fun rupeeMinorUnitsExact() { assertEquals(50001L,SharedText.minor("500.01","INR")); assertThrows(ArithmeticException::class.java) { SharedText.minor("0.001","INR") } }
    @Test fun parserDoesNotMistakeBalanceForAmount() { assertEquals("",SharedText.parse("INR 500 debited. Available balance INR 12,500").amount) }
    @Test fun parserDetectsCardBillButDoesNotGuessGeneralDebit() {
        val bill=SharedText.parse("Your credit card bill paid INR 500")
        assertEquals(Kind.CARD_SETTLEMENT,bill.kind); assertEquals("500",bill.amount)
        assertEquals(Kind.UNKNOWN,SharedText.parse("Your account debited INR 500").kind)
    }
    @Test fun parserFailedAndOtp() {
        assertEquals(Status.FAILED,SharedText.parse("UPI payment INR 500 failed").status)
        assertEquals(Kind.UNKNOWN,SharedText.parse("OTP 123456 for credit card bill Rs 500").kind)
    }
    @Test fun sharedReceiptRepeatsWithinDayRequireReview() {
        val s=add(tx(source=Source.SHARED_TEXT),tx(source=Source.SHARED_TEXT,time=date+600000))
        assertEquals(50000L,total(s)); assertEquals(1,s.reviews.size)
    }
}
