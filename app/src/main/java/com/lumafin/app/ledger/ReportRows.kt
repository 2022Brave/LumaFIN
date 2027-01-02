package com.lumafin.app.ledger

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Currency

/** Explicit user export contains normalized ledger fields, not source IDs,
 * payment references, account data, screenshots, raw messages or location. */
object ReportRows {
    val header = listOf("Date (UTC)", "Merchant", "Kind", "Status", "Category", "Currency", "Amount", "Trip")
    fun rows(s: Snapshot): Sequence<List<String>> = s.entries.asSequence().sortedByDescending { it.canonical.epochMillis }.map { entry ->
        val e = entry.canonical
        listOf(Instant.ofEpochMilli(e.epochMillis).toString(), e.party, e.kind.label, e.status.name, e.category,
            e.currency, decimal(e.minor,e.currency), e.trip)
    }
    // A date-bounded export preserves actual cash events and separately identifies
    // late refunds attributed to an in-range purchase. It never fabricates a new expense.
    data class ScopedRow(val entry:Entry,val inDateRange:Boolean,val netExpenseMinor:Long,val attributionDate:String)
    fun scoped(s:Snapshot,range:DateRange?,zone:ZoneId=ZoneId.systemDefault(),asOf:LocalDate?=null):List<ScopedRow>{
        val entries=if(asOf==null)s.entries else Ledger.observedThrough(s,asOf,zone).entries
        fun date(e:Evidence)=Instant.ofEpochMilli(e.epochMillis).atZone(zone).toLocalDate()
        fun within(e:Evidence)=range==null||date(e) in range
        val purchases=entries.filter{it.canonical.kind.expense&&it.canonical.status==Status.SETTLED}.associateBy{it.id}
        return entries.mapNotNull{entry->
            val e=entry.canonical
            val original=e.originalId?.let{purchases[it]?.canonical}?.takeIf{it.currency==e.currency}
            val attributed=if(e.kind.adjustment)original else e.takeIf{it.kind.expense}
            val actual=within(e)
            val attributionInRange=attributed!=null && within(attributed)
            val contribution=if(e.status!=Status.SETTLED || !attributionInRange)0L
                else if(e.kind.expense)e.minor else if(e.kind.adjustment)-e.minor else 0L
            if(!actual && contribution==0L)null
            else ScopedRow(entry,actual,contribution,attributed?.let{date(it).toString()}.orEmpty())
        }.sortedByDescending{it.entry.canonical.epochMillis}
    }
    val scopedHeader=header+listOf("Activity in selected range","Expense attribution date (local)","Net expense contribution")
    fun scopedValues(row:ScopedRow):List<String>{
        val e=row.entry.canonical
        return listOf(Instant.ofEpochMilli(e.epochMillis).toString(),e.party,e.kind.label,e.status.name,e.category,e.currency,
            decimal(e.minor,e.currency),e.trip,if(row.inDateRange)"Yes" else "No - linked adjustment",row.attributionDate,decimal(row.netExpenseMinor,e.currency))
    }
    fun scopedCsv(s:Snapshot,out:Appendable,range:DateRange?,zone:ZoneId=ZoneId.systemDefault(),asOf:LocalDate?=null){
        out.append(scopedHeader.joinToString(","){csvCell(it)}).append("\r\n")
        scoped(s,range,zone,asOf).forEach{row->
            val values=scopedValues(row)
            // Monetary contribution is a validated numeric value, not arbitrary formula text.
            out.append(values.dropLast(1).joinToString(","){csvCell(it)}).append(",").append(values.last()).append("\r\n")
        }
    }
    fun decimal(minor: Long, currency: String) = BigDecimal.valueOf(minor, Currency.getInstance(currency).defaultFractionDigits).toPlainString()
    // Protect spreadsheets against formula injection in all text fields including leading whitespace.
    fun csvCell(value: String): String {
        val safe = if (value.trimStart().firstOrNull() in listOf('=', '+', '-', '@') ||
            value.firstOrNull() in listOf('\t','\r','\n')) "'"+value else value
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }
    fun csv(s: Snapshot, out: Appendable) {
        out.append(header.joinToString(",") { csvCell(it) }).append("\r\n")
        rows(s).forEach { row -> out.append(row.joinToString(",") { csvCell(it) }).append("\r\n") }
    }
}
