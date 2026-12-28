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
        val candidates = amounts(text, paid).ifEmpty { amounts(text, total) }.ifEmpty { explicitTransferAmounts(text) }.ifEmpty { if (explicitSuccess(text)) amounts(text, Regex("(?i)^\\s*amount\\s*[:=–-]?\\s*")) else emptyList() }
        val amount = if (foreign) "" else candidates.singleOrNull().orEmpty()
        return Draft(amount, "INR", if (general.kind == Kind.UNKNOWN) Kind.UNKNOWN else general.kind, Status.PENDING)
    }
    fun explicitSuccess(text: String): Boolean =
        Regex("(?im)^\\s*(?:paid successfully|payment successful(?:ly)?|money sent successfully|sent successfully|payment completed)(?:\\s+share(?:\\s+help)?)?\\s*$").containsMatchIn(text) &&
        !Regex("(?i)\\b(?:failed|unsuccessful|declined|reversed|pending|processing|amount due|otp)\\b").containsMatchIn(text)
    fun successfulMerchant(text: String): Boolean = explicitSuccess(text) &&
        !Regex("(?i)\\b(?:money transfer|own.account|credit card bill|repayment|recharge|cash withdrawal|refund)\\b").containsMatchIn(text)
    // Some UPI receipts put a standalone number between a success heading and
    // a line that explicitly spells the amount in rupees. Do not guess from an
    // arbitrary number, transaction ID, account suffix, or an unrelated app.
    internal fun explicitTransferAmounts(text: String): List<String> {
        val lines = text.take(12000).lines().map { it.trim() }.filter { it.isNotBlank() }
        val heading = Regex("(?i)^(?:money sent successfully|payment successful(?:ly)?|paid successfully|sent successfully)$")
        val rupees = Regex("(?i)^rupees\\s+[a-z][a-z\\s-]{1,90}\\s+only[.!]?$")
        if (Regex("(?i)\\b(?:failed|unsuccessful|declined|reversed|pending|processing|amount due|otp)\\b").containsMatchIn(text)) return emptyList()
        return lines.mapIndexedNotNull { index, line ->
            if (!heading.matches(line)) return@mapIndexedNotNull null
            val next = index + if (lines.getOrNull(index + 1)?.equals("Amount", true) == true) 2 else 1
            val numeric = lines.getOrNull(next) ?: return@mapIndexedNotNull null
            if (!rupees.matches(lines.getOrNull(next + 1).orEmpty())) return@mapIndexedNotNull null
            val amount = amountPattern.matchEntire(numeric)?.groupValues?.get(1)?.replace(",", "") ?: return@mapIndexedNotNull null
            runCatching {
                SharedText.minor(amount, "INR")
                BigDecimal(amount).stripTrailingZeros().toPlainString()
            }.getOrNull()
        }.distinct()
    }
    fun fingerprint(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
