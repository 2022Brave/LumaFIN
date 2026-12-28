package com.lumafin.app.ledger

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class InsightsTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val today = LocalDate.of(2026, 12, 27)
    private fun entry(id: String, minor: Long, day: LocalDate = today, kind: Kind = Kind.PURCHASE,
                      trip: String = "Road trip", currency: String = "INR", status: Status = Status.SETTLED,
                      original: String? = null, category: String = "Fuel", party: String = "Fuel station"): Entry {
        val e = Evidence(Source.MANUAL, id, kind, minor, currency, party, "", day.atStartOfDay(zone).toInstant().toEpochMilli(),
            status, originalId = original, trip = trip, category = category)
        return Entry(id, e, listOf(e))
    }
    @Test fun cashFlowAndRefundsNeverInflateSpend() {
        val s = Snapshot(listOf(entry("purchase", 50000), entry("bill", 50000, kind = Kind.CARD_SETTLEMENT),
            entry("recharge", 100000, kind = Kind.WALLET_TOPUP), entry("refund", 10000, kind = Kind.REFUND, original = "purchase"),
            entry("pending", 10000, status = Status.PENDING), entry("failed", 20000, status = Status.FAILED)))
        val r = Insights.report(s, "INR", "Road trip", Period.WEEK, today, zone)
        assertEquals(40000L, r.totals.net)
        assertEquals(150000L, r.totals.movement)
        assertEquals(1, r.totals.count)
        assertEquals(40000L, r.categories.sumOf { it.minor })
        assertEquals(40000L, r.merchants.sumOf { it.minor })
        assertEquals(40000L, r.trend.sumOf { it.minor })
        assertEquals(Ledger.totals(s, "INR", "Road trip", today.minusDays(6), today, zone), r.totals)
    }
    @Test fun refundDateIsNotItsCategoryOrTripDate() {
        val first = today.minusDays(8)
        val s = Snapshot(listOf(entry("old", 50000, first), entry("new", 20000),
            entry("return", 30000, today, Kind.REFUND, trip = "Elsewhere", original = "old", category = "Other")))
        val report = Insights.report(s, "INR", "Road trip", Period.WEEK, today, zone)
        assertEquals(20000L, report.totals.net)
        assertEquals(20000L, report.previousNet)
        assertEquals(listOf(Segment("Fuel", 20000)), report.categories)
        assertEquals(7, report.trend.size)
    }
    @Test fun dayDrillDownMatchesHeatmapAndExcludesMoneyMovement() {
        val s=Snapshot(listOf(entry("fuel",50000),entry("bill",50000,kind=Kind.CARD_SETTLEMENT),
            entry("return",10000,today.plusDays(1),Kind.REFUND,original="fuel"),
            entry("pending",600,status=Status.PENDING),entry("foreign",900,currency="USD"),
            entry("other",900,trip="Other trip")))
        val day=Insights.dayDetails(s,"INR","Road trip",today,zone)
        val heat=Insights.report(s,"INR","Road trip",Period.WEEK,today,zone).recentDays.last()
        assertEquals(listOf("fuel"),day.purchases.map{it.id})
        assertEquals(40000L,day.totals.net)
        assertEquals(heat.minor,day.totals.net)
        assertEquals(10000L,day.totals.adjustments)
    }
    @Test fun dateBoundaryAndMixedCurrencies() {
        val s = Snapshot(listOf(entry("a", 100, today.minusDays(6)), entry("b", 300, today.minusDays(7)),
            entry("foreign", 900, currency = "USD"), entry("other", 900, trip = "Another trip"),
            entry("future", 900, today.plusDays(1))))
        val report = Insights.report(s, "INR", "Road trip", Period.WEEK, today, zone)
        assertEquals(100L, report.totals.net)
        assertEquals(300L, report.previousNet)
        assertEquals(100L, report.trend.first().minor)
        assertEquals(0L, report.trend.last().minor)
    }
    @Test fun longHistoryUsesBoundedBinsAndPreservesTotal() {
        val s = Snapshot(listOf(entry("old", 100, today.minusYears(12)), entry("now", 300)))
        val r = Insights.report(s, "INR", null, Period.ALL, today, zone)
        assertTrue(r.trend.size in 1..12)
        assertEquals(400L, r.trend.sumOf { it.minor })
        assertEquals(today, r.trend.last().through)
        assertNull(r.previousNet)
        assertTrue(r.trend.zipWithNext().all { (a,b) -> a.through.plusDays(1) == b.from })
    }
    @Test fun emptyAndFullyRefundedHaveNoBreakdown() {
        val empty = Insights.report(Snapshot(), "INR", null, Period.ALL, today, zone)
        assertTrue(empty.trend.isEmpty())
        val s = Snapshot(listOf(entry("purchase", 500), entry("refund", 500, kind = Kind.REFUND, original = "purchase")))
        val r = Insights.report(s, "INR", null, Period.MONTH, today, zone)
        assertEquals(0L, r.totals.net)
        assertTrue(r.categories.isEmpty())
        assertTrue(r.merchants.isEmpty())
        assertEquals(0L, r.trend.sumOf { it.minor })
    }
    @Test fun budgetUpsertDeleteAndCurrencyIsolation() {
        var s = Insights.saveBudget(Snapshot(), "Road trip", "INR", 100000)
        s = Insights.saveBudget(s, "Road trip", "USD", 3000)
        s = Insights.saveBudget(s, "Road trip", "INR", 150000)
        assertEquals(2, s.budgets.size)
        assertEquals(150000L, s.budgets.single { it.currency == "INR" }.minor)
        s = Insights.saveBudget(s, "Road trip", "INR", null)
        assertEquals(listOf(TripBudget("Road trip", "USD", 3000)), s.budgets)
    }
    @Test fun searchableHistoryIncludesNonExpensesAndStatuses() {
        val s = Snapshot(listOf(entry("purchase", 100), entry("bill", 100, kind = Kind.CARD_SETTLEMENT,
            party = "Card issuer"), entry("pending", 600, status = Status.PENDING)))
        assertEquals(listOf("bill"), Insights.history(s, "CARD bill", "INR", null).map { it.id })
        assertEquals(listOf("pending"), Insights.history(s, "fuel pending", null, null).map { it.id })
        assertEquals(3, Insights.history(s, "", null, null).size)
    }
    @Test fun typedFiltersNeverMatchUnrelatedMerchantWords() {
        val s=Snapshot(listOf(entry("shop",500,party="Pending Purchase credit card bill payment"),
            entry("bill",500,kind=Kind.CARD_SETTLEMENT),entry("wait",200,status=Status.PENDING),
            entry("failed",100,status=Status.FAILED),entry("returned",100,kind=Kind.REFUND,original="shop")))
        assertEquals(listOf("bill"),Insights.filteredHistory(s,"",HistoryFilter.CARD_BILLS).map{it.id})
        assertEquals(listOf("wait"),Insights.filteredHistory(s,"",HistoryFilter.PENDING).map{it.id})
        assertEquals(listOf("failed"),Insights.filteredHistory(s,"",HistoryFilter.FAILED).map{it.id})
        assertEquals(listOf("returned"),Insights.filteredHistory(s,"",HistoryFilter.REFUNDS).map{it.id})
        assertEquals(listOf("shop"),Insights.filteredHistory(s,"card bill",HistoryFilter.PURCHASES).map{it.id})
        // Free text also searches status and type, so both are legitimate matches.
        assertEquals(setOf("shop","wait"),Insights.filteredHistory(s,"Pending Purchase",HistoryFilter.PURCHASES).map{it.id}.toSet())
    }
    @Test fun receiptsSearchOriginalTextAndCorrectedLinkedMerchantIndependently() {
        val capture=ReceiptCapture("a".repeat(64),Source.RECEIPT,"Original OCR total 500","image/png",1000)
        val original=entry("original",500).canonical.copy(source=Source.RECEIPT,sourceId=capture.fingerprint,party="Unclear")
        val corrected=original.copy(party="Corrected Fuel Station")
        val other=ReceiptCapture("b".repeat(64),Source.SHARED_TEXT,"Other receipt","text/plain",2000)
        val s=Snapshot(entries=listOf(Entry("id",corrected,listOf(original))),receipts=listOf(capture,other))
        assertEquals(listOf(capture),Insights.receiptHistory(s,"corrected fuel"))
        assertEquals(listOf(capture),Insights.receiptHistory(s,"ocr station"))
        assertEquals(listOf(other,capture),Insights.receiptHistory(s,""))
        assertTrue(Insights.receiptHistory(s,"credit card bill").isEmpty())
    }
    @Test fun batchSmsDeduplicatesPreviouslySeenAndSameBatch() {
        val a = entry("a", 100).canonical.copy(source = Source.SMS)
        val b = entry("b", 100).canonical.copy(source = Source.SMS)
        val c = entry("c", 100).canonical.copy(source = Source.SMS)
        val first = Ledger.queueSms(Snapshot(dismissed = listOf(b)), a).snapshot
        val second = Ledger.queueSmsBatch(first, listOf(a, b, c, c))
        assertEquals(Outcome.REVIEW, second.outcome)
        assertEquals(2, second.snapshot.reviews.size)
        assertEquals(Outcome.DUPLICATE, Ledger.queueSmsBatch(second.snapshot, listOf(a,b,c)).outcome)
        assertEquals(0L, Ledger.totals(second.snapshot, "INR").net)
    }
}
