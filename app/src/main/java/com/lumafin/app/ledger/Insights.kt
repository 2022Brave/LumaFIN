package com.lumafin.app.ledger

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Currency
import java.util.Locale

enum class HistoryFilter(val label:String){
    ALL("All"),PENDING("Pending"),PURCHASES("Expenses"),CARD_BILLS("Card bills"),REFUNDS("Returns"),MOVEMENT("Money movement"),FAILED("Failed");
    fun matches(e:Evidence):Boolean=when(this){
        ALL->true
        PENDING->e.status==Status.PENDING
        PURCHASES->e.kind.expense
        CARD_BILLS->e.kind==Kind.CARD_SETTLEMENT
        REFUNDS->e.kind.adjustment
        MOVEMENT->!e.kind.expense&&!e.kind.adjustment&&e.kind!=Kind.INCOME&&e.kind!=Kind.UNKNOWN
        FAILED->e.status==Status.FAILED
    }
}
enum class Period(val label: String) { WEEK("7 days"), MONTH("30 days"), THIS_MONTH("This month"), ALL("All time") }
data class DateRange(val start: LocalDate, val end: LocalDate) {
    init { require(!end.isBefore(start)) }
    val days: Long get() = ChronoUnit.DAYS.between(start, end) + 1
    operator fun contains(day: LocalDate) = !day.isBefore(start) && !day.isAfter(end)
}
data class Segment(val label: String, val minor: Long)
data class TrendBucket(val from: LocalDate, val through: LocalDate, val minor: Long)
data class DaySpend(val day: LocalDate, val minor: Long)
data class DayDetails(val totals:Totals,val purchases:List<Entry>)
data class InsightReport(val range: DateRange?, val totals: Totals, val categories: List<Segment>,
                         val merchants: List<Segment>, val trend: List<TrendBucket>, val previousNet: Long?,
                         val recentDays: List<DaySpend> = emptyList(), val spendingDays: Int = 0)
data class TripBudget(val trip: String, val currency: String, val minor: Long) {
    init {
        require(trip.isNotBlank() && trip == trip.trim() && trip.length <= 120 && minor > 0)
        require(Currency.getInstance(currency).defaultFractionDigits >= 0)
    }
}

object Insights {
    /** Day inspection shares the canonical totals function, preserving refund attribution and currency/trip scope. */
    fun dayDetails(s:Snapshot,currency:String,trip:String?,day:LocalDate,zone:ZoneId=ZoneId.systemDefault()):DayDetails {
        val purchases=s.entries.filter { entry ->
            val e=entry.canonical
            e.currency==currency && (trip==null || e.trip==trip) && e.status==Status.SETTLED && e.kind.expense &&
                Instant.ofEpochMilli(e.epochMillis).atZone(zone).toLocalDate()==day
        }.sortedByDescending { it.canonical.epochMillis }
        return DayDetails(Ledger.totals(s,currency,trip,day,day,zone),purchases)
    }

    /** Single indexed pass: adjustments belong to the original purchase's date,
     * merchant, category and trip, never the date on the refund alert. */
    fun report(s: Snapshot, currency: String, trip: String?, period: Period, today: LocalDate,
               zone: ZoneId = ZoneId.systemDefault()): InsightReport {
        val settled = s.entries.filter { it.canonical.currency == currency && it.canonical.status == Status.SETTLED }
        val adjusted = mutableMapOf<String, Long>()
        for (entry in settled) {
            val e = entry.canonical
            if (e.kind.adjustment && e.originalId != null)
                adjusted[e.originalId] = Math.addExact(adjusted[e.originalId] ?: 0L, e.minor)
        }
        fun date(e: Evidence) = Instant.ofEpochMilli(e.epochMillis).atZone(zone).toLocalDate()
        val scoped = settled.filter { !it.canonical.kind.adjustment && (trip == null || it.canonical.trip == trip) }
        val range = when (period) {
            Period.WEEK -> DateRange(today.minusDays(6), today)
            Period.MONTH -> DateRange(today.minusDays(29), today)
            Period.THIS_MONTH -> DateRange(today.withDayOfMonth(1), today)
            Period.ALL -> if (scoped.isEmpty()) null else DateRange(scoped.minOf { date(it.canonical) }, scoped.maxOf { date(it.canonical) })
        }
        val prior = if (period != Period.ALL && range != null)
            DateRange(range.start.minusDays(range.days), range.start.minusDays(1)) else null
        val width = if (range == null) 1L else ((range.days + 11L) / 12L).coerceAtLeast(1L)
        val bins = if (range == null) LongArray(0) else LongArray(((range.days + width - 1) / width).toInt())
        val daily = mutableMapOf<LocalDate, Long>()
        val categories = mutableMapOf<String, Long>()
        val merchants = mutableMapOf<String, Long>()
        var gross = 0L; var refunds = 0L; var income = 0L; var movement = 0L; var count = 0; var previousNet = 0L
        for (entry in scoped) {
            val e = entry.canonical
            val day = date(e)
            val adjustment = if (e.kind.expense) (adjusted[entry.id] ?: 0L) else 0L
            val net = e.minor - adjustment
            if (prior != null && day in prior && e.kind.expense) previousNet = Math.addExact(previousNet, net)
            if (range == null || day !in range) continue
            when {
                e.kind.expense -> {
                    gross = Math.addExact(gross, e.minor)
                    refunds = Math.addExact(refunds, adjustment)
                    count++
                    val category = e.category.ifBlank { "Other" }
                    val merchant = e.party.ifBlank { "Unknown merchant" }
                    categories[category] = Math.addExact(categories[category] ?: 0L, net)
                    merchants[merchant] = Math.addExact(merchants[merchant] ?: 0L, net)
                    val bin = (ChronoUnit.DAYS.between(range.start, day) / width).toInt()
                    bins[bin] = Math.addExact(bins[bin], net)
                    daily[day] = Math.addExact(daily[day] ?: 0L, net)
                }
                e.kind == Kind.INCOME -> income = Math.addExact(income, e.minor)
                e.kind != Kind.UNKNOWN -> movement = Math.addExact(movement, e.minor)
            }
        }
        fun segments(map: Map<String, Long>) = map.filterValues { it > 0 }.entries
            .sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key })
            .map { Segment(it.key, it.value) }
        val trend = if (range == null) emptyList() else bins.mapIndexed { i, n ->
            val from = range.start.plusDays(i * width)
            TrendBucket(from, minOf(range.end, from.plusDays(width - 1)), n)
        }
        val recentDays = if (range == null) emptyList() else {
            val first = maxOf(range.start, range.end.minusDays(34))
            (0..ChronoUnit.DAYS.between(first, range.end)).map { n ->
                val day = first.plusDays(n); DaySpend(day, daily[day] ?: 0L)
            }
        }
        return InsightReport(range, Totals(gross, refunds, income, movement, count), segments(categories), segments(merchants), trend,
            if (prior == null) null else previousNet, recentDays, daily.values.count { it > 0L })
    }

    fun saveBudget(s: Snapshot, trip: String, currency: String, amount: Long?): Snapshot {
        require(trip.isNotBlank() && trip.trim() == trip && trip.length <= 120)
        val new = amount?.let { TripBudget(trip, currency, it) }
        return s.copy(budgets = s.budgets.filterNot { it.trip == trip && it.currency == currency } + listOfNotNull(new),
            activeTrip = s.activeTrip?.takeUnless { amount == null && it.trip == trip && it.currency == currency })
    }

    fun filteredHistory(s:Snapshot,query:String,filter:HistoryFilter):List<Entry> =
        history(s,query,null,null).filter{filter.matches(it.canonical)}

    /** Receipt text stays searchable after a linked transaction is corrected.
     * Build one evidence index, then filter locally without interpreting a
     * transaction type chip as receipt search text. */
    fun receiptHistory(s:Snapshot,query:String):List<ReceiptCapture> {
        val tokens=query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter{it.isNotBlank()}
        if(tokens.isEmpty())return s.receipts.sortedByDescending{it.capturedAt}
        val linked=mutableMapOf<String,Evidence>()
        s.entries.forEach{entry->entry.evidence.forEach{ev->linked[ev.key]=entry.canonical}}
        return s.receipts.filter{capture->
            val e=linked[capture.source.name+":"+capture.fingerprint]
            val fields=listOf(capture.text,e?.party.orEmpty(),e?.category.orEmpty(),e?.kind?.label.orEmpty(),e?.trip.orEmpty(),e?.currency.orEmpty())
                .map{it.lowercase(Locale.ROOT)}
            tokens.all{token->fields.any{token in it}}
        }.sortedByDescending{it.capturedAt}
    }

    /** History includes all statuses and kinds; no data is removed by a filter. */
    fun history(s: Snapshot, query: String, currency: String?, trip: String?): List<Entry> {
        val tokens = query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotBlank() }
        return s.entries.asSequence().filter { entry ->
            val e = entry.canonical
            (currency == null || e.currency == currency) && (trip == null || e.trip == trip) &&
                tokens.all { token -> listOf(e.party, e.category, e.kind.label, e.trip, e.currency, e.status.name, e.account)
                    .any { token in it.lowercase(Locale.ROOT) } }
        }.sortedByDescending { it.canonical.epochMillis }.toList()
    }
}
