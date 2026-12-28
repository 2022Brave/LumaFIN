package com.lumafin.app.ledger

import java.math.BigDecimal
import java.time.Instant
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
