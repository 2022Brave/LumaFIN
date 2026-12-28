package com.lumafin.app.ledger

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.math.BigDecimal
import java.util.Locale

data class ReceiptHints(val merchant: String = "", val date: String = "", val category: String = "Other",
                        val fuelLitres: String = "")
/** High-confidence suggestions only. All fields remain visibly editable and are never posted automatically. */
object ReceiptDetails {
    private val merchantLabel = Regex("(?i)^\\s*(?:merchant|seller|vendor|store name|outlet|station name|paid to|payee)\\s*[:=]\\s*(.{2,100})$")
    private val dateLabel = Regex("(?i)^\\s*(?:invoice date|transaction date|payment date|sale date|date)\\s*[:=]?\\s*(\\d{4}-\\d{2}-\\d{2}|\\d{1,2}[/-]\\d{1,2}[/-]\\d{4})(?:\\s.*)?$")
    private val privateValue = Regex("(?i)\\b(?:otp|pin|password|account|card number|cvv)\\b|\\d{8,}|@|https?://")
    private val categoryRules = listOf(
        "Fuel" to Regex("(?i)\\b(?:petrol|diesel|unleaded|motor spirit|fuel quantity|fuel qty|fuel dispensed)\\b"),
        "Tolls" to Regex("(?i)\\b(?:toll plaza|toll fee|toll deduction)\\b"),
        "Stay" to Regex("(?i)\\b(?:hotel room|room tariff|room booking|accommodation)\\b"),
        "Food" to Regex("(?i)\\b(?:food order|restaurant bill|dine.in|food and beverage)\\b"),
        "Transport" to Regex("(?i)\\b(?:cab fare|train ticket|bus ticket|ride fare)\\b"),
        "Parking" to Regex("(?i)\\b(?:parking fee|parking charge|parking receipt|office parking|car parking)\\b")
    )
    private val volume = Regex("(?i)^\\s*(?:fuel\\s+(?:quantity|qty|dispensed)|volume|quantity|qty)\\s*[:=]?\\s*(\\d{1,5}(?:\\.\\d{1,3})?)\\s*(?:L|LTRS?|LITRES?|LITERS?)\\s*$")
    fun suggest(text: String, today: LocalDate = LocalDate.now()): ReceiptHints {
        val lines = text.take(12000).lines()
        // "To:" is only a recipient suggestion on the specific receipts identified by the amount-layout rule.
        val confirmedLayout = ReceiptParser.explicitTransferAmounts(text).size == 1
        val recipientLabel = Regex("(?i)^\\s*to\\s*:\\s*(.{2,100})$")
        val merchants = lines.mapNotNull { line ->
            (merchantLabel.matchEntire(line) ?: if (confirmedLayout) recipientLabel.matchEntire(line) else null)?.groupValues?.get(1)?.trim()
        }
            .filter { it.any(Char::isLetter) && !privateValue.containsMatchIn(it) }.distinct()
        val inr = Regex("(?i)₹|\\b(?:INR|Rs\\.?)\\b").containsMatchIn(text)
        val dates = lines.mapNotNull { line ->
            val raw = dateLabel.matchEntire(line)?.groupValues?.get(1) ?: return@mapNotNull null
            runCatching {
                if (raw.matches(Regex("\\d{4}-.*"))) LocalDate.parse(raw)
                else if (inr) LocalDate.parse(raw.replace('-', '/'), DateTimeFormatter.ofPattern("d/M/uuuu", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT))
                else return@mapNotNull null
            }.getOrNull()?.takeIf { !it.isAfter(today) && it.year >= 1990 }
        }.distinct()
        val categories = categoryRules.filter { (_, rule) -> rule.containsMatchIn(text) }.map { it.first }
        val category = categories.singleOrNull() ?: "Other"
        val volumes = if (category == "Fuel") lines.mapNotNull { volume.matchEntire(it)?.groupValues?.get(1) }
            .mapNotNull { runCatching { BigDecimal(it).stripTrailingZeros().toPlainString() }.getOrNull() }
            .filter { runCatching { millilitres(it) }.isSuccess }.distinct() else emptyList()
        return ReceiptHints(merchants.singleOrNull().orEmpty(), dates.singleOrNull()?.toString().orEmpty(), category, volumes.singleOrNull().orEmpty())
    }
    fun millilitres(litres: String): Long = BigDecimal(litres.trim()).movePointRight(3).longValueExact().also { require(it in 1L..10_000_000L) }
}
