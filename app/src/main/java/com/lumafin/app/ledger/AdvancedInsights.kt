package com.lumafin.app.ledger

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale

data class MonthSpend(val month: YearMonth, val net: Long, val count: Int)
data class CycleSpend(val range: DateRange, val observedThrough: LocalDate, val net: Long, val count: Int) {
    val partial get() = observedThrough < range.end
}
data class RecurringHint(val merchant: String, val amount: Long, val lastDate: LocalDate, val times: Int)
object AdvancedInsights {
    fun months(s: Snapshot, currency: String, trip: String?, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<MonthSpend> {
        val observed=Ledger.observedThrough(s,today,zone)
        return (5L downTo 0L).map { offset ->
            val month = YearMonth.from(today).minusMonths(offset)
            val totals = Ledger.totals(observed, currency, trip, month.atDay(1), minOf(month.atEndOfMonth(), today), zone)
            MonthSpend(month, totals.net, totals.count)
        }
    }

    /** Six consecutive recurring windows, oldest first. Historical net spending
     * reflects returns observed by today, attributed to the original purchase. */
    fun cycles(s: Snapshot, currency: String, trip: String?, today: LocalDate,
               cycle: RecurringCycle, zone: ZoneId = ZoneId.systemDefault()): List<CycleSpend> {
        val observed = Ledger.observedThrough(s,today,zone)
        var range = cycle.containing(today)
        return List(6) {
            val through = minOf(range.end,today)
            val totals = Ledger.totals(observed,currency,trip,range.start,through,zone)
            CycleSpend(range,through,totals.net,totals.count).also { range = cycle.previous(range) }
        }.reversed()
    }

    /** A pattern, not a subscription contract or a prediction of a future charge.
     * Require 3 consecutive monthly payments at the same merchant and amount. */
    fun recurring(s: Snapshot, currency: String, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<RecurringHint> {
        val observed=Ledger.observedThrough(s,today,zone)
        val adjusted = observed.entries.filter { it.canonical.kind.adjustment && it.canonical.status == Status.SETTLED }
            .mapNotNull { it.canonical.originalId }.toSet()
        return observed.entries.filter { e -> val a = e.canonical
            a.kind == Kind.PURCHASE && a.status == Status.SETTLED && a.currency == currency &&
                a.category == "Subscriptions" && !MerchantLearning.generic(a.party) && e.id !in adjusted
        }.groupBy { it.canonical.party.trim().lowercase(Locale.ROOT) to it.canonical.minor }
            .mapNotNull { (_, entries) ->
                val latest = entries.sortedByDescending { it.canonical.epochMillis }.take(3).map { it.canonical }
                if (latest.size < 3) return@mapNotNull null
                val dates = latest.map { Instant.ofEpochMilli(it.epochMillis).atZone(zone).toLocalDate() }
                if (dates.first() > today || ChronoUnit.DAYS.between(dates.first(),today) > 45 ||
                    dates.zipWithNext().any { (a,b) -> ChronoUnit.DAYS.between(b,a) !in 25..35 || YearMonth.from(a).minusMonths(1) != YearMonth.from(b) }) return@mapNotNull null
                RecurringHint(latest.first().party, latest.first().minor, dates.first(), 3)
            }.sortedByDescending { it.lastDate }.take(12)
    }
}
