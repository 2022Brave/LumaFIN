package com.lumafin.app.ledger

import java.math.BigDecimal
import java.security.MessageDigest

/** Receipt text is evidence, not a bank-confirmed settlement. Prefer explicitly
 * labelled totals, never subtotal, change, balance, tax or amount due. */
object ReceiptParser {
    private val amountPattern = Regex("(?:₹|INR|Rs\\.?\\s*)?\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)\\s*$", RegexOption.IGNORE_CASE)
    private val paid = Regex("(?i)^\\s*(?:total paid|amount paid|paid amount|payment amount|transaction amount|grand total)\\s*[:=–-]?\\s*")
    private val total = Regex("(?i)^\\s*(?:net total|invoice total|bill total|total amount|total)\\s*[:=–-]?\\s*")
    private fun amounts(text: String, label: Regex): List<String> {
        val lines = text.lines()
        return lines.mapIndexedNotNull { index, line ->
            val match = label.find(line) ?: return@mapIndexedNotNull null
            val tail = line.substring(match.range.last + 1).trim()
            val value = if (tail.isBlank()) lines.getOrNull(index + 1).orEmpty() else tail
            val found = amountPattern.matchEntire(value.trim()) ?: return@mapIndexedNotNull null
            runCatching { BigDecimal(found.groupValues[1].replace(",", "")).stripTrailingZeros().toPlainString() }
                .getOrNull()?.takeIf { runCatching { SharedText.minor(it, "INR") }.isSuccess }
        }.distinct()
    }
    fun parse(text: String): Draft {
        val general = SharedText.parse(text)
        // Do not assume INR for a receipt with signs of another currency.
        val foreign = Regex("(?i)(?:\\b(?:USD|EUR|GBP|AED|SGD|CAD|AUD|JPY)\\b|[$€£¥])").containsMatchIn(text)
        val candidates = amounts(text, paid).ifEmpty { amounts(text, total) }
        val amount = if (foreign) "" else candidates.singleOrNull().orEmpty()
        return Draft(amount, "INR", if (general.kind == Kind.UNKNOWN) Kind.UNKNOWN else general.kind, Status.PENDING)
    }
    fun fingerprint(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
