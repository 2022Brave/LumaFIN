package com.lumafin.app.ledger

import java.security.MessageDigest

/** Receipt text is evidence, not a bank-confirmed settlement. Prefer explicitly
 * labelled totals, never subtotal, change, balance, tax or amount due. */
object ReceiptParser {
    private val amountPattern = Regex("(?:₹|INR|Rs\\.?|रु\\.?|रुपये)?\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)\\s*(?:₹|INR|Rs\\.?|रु\\.?|रुपये)?\\s*$", RegexOption.IGNORE_CASE)
    private val paid = Regex("(?i)^\\s*(?:total paid|amount paid|paid amount|payment amount|transaction amount|grand total)\\s*[:=–-]?\\s*")
    private val total = Regex("(?i)^\\s*(?:net total|invoice total|bill total|total amount|total)\\s*[:=–-]?\\s*")
    private fun amounts(text: String, label: Regex): List<String> {
        val lines = SmsIntelligence.normalize(text).lines()
        return lines.mapIndexedNotNull { index, line ->
            val match = label.find(line) ?: return@mapIndexedNotNull null
            val tail = line.substring(match.range.last + 1).trim()
            val value = if (tail.isBlank()) lines.getOrNull(index + 1).orEmpty() else tail
            val found = amountPattern.matchEntire(SharedText.asciiDigits(value.trim())) ?: return@mapIndexedNotNull null
            SharedText.normalizedAmount(found.groupValues[1])
        }.distinct()
    }
    internal fun competingLabelledAmounts(text:String):Boolean = amounts(text,paid).ifEmpty{amounts(text,total)}.ifEmpty{explicitTransferAmounts(text)}.size>1
    fun parse(raw: String): Draft {
        val text=SmsIntelligence.normalize(raw)
        val general = SharedText.parse(text)
        // Do not assume INR for a receipt with signs of another currency.
        val foreign = SharedText.hasForeignCurrency(text)
        val candidates = amounts(text, paid).ifEmpty { amounts(text, total) }.ifEmpty { explicitTransferAmounts(text) }.ifEmpty { if (explicitSuccess(text)) amounts(text, Regex("(?i)^\\s*amount\\s*[:=–-]?\\s*")) else emptyList() }.ifEmpty {
            // A standalone INR amount on a successful payment screen is valid only
            // when there are no competing amounts or balance/due/promo markers.
            if(explicitSuccess(text) && !Regex("""(?i)\b(?:balance|limit|due|statement|subtotal|cashback|offer|refund|tax|discount)\b""").containsMatchIn(text))
                listOfNotNull(general.amount.takeIf{it.isNotBlank()}) else emptyList()
        }
        val amount = if (foreign) "" else candidates.singleOrNull().orEmpty()
        return Draft(amount, "INR", if (general.kind == Kind.UNKNOWN) Kind.UNKNOWN else general.kind, Status.PENDING)
    }
    private val successLine=Regex("""(?im)^\s*(?:paid successfully|payment successful(?:ly)?|money sent successfully|sent successfully|payment completed|transaction successful(?:ly)?|transaction completed|payment done successfully|transaction completed successfully|money sent\s*[✅✔✓])(?:[ \t]+[✅✔✓])?(?:[ \t]+share(?:[ \t]+help)?)?[ \t]*$""")
    // A complete INR amount and explicit success on the same line. Never infer
    // payment from generic "paid", an invoice total, or status-bar numbers.
    private val successWithAmount=Regex("""(?im)^[ \t]*(?:(?:payment successful(?:ly)?|paid successfully|transaction successful(?:ly)?|payment completed|transaction completed|payment done successfully)[ \t]*[:–-]?[ \t]*(?:₹|INR|Rs\.?)\s*[0-9][0-9,]*(?:\.[0-9]{1,2})?|(?:₹|INR|Rs\.?)\s*[0-9][0-9,]*(?:\.[0-9]{1,2})?[ \t]+paid successfully)[ \t]*[✅✔✓]?[ \t]*$""")
    fun explicitSuccess(raw: String): Boolean {
        val text=SmsIntelligence.normalize(raw)
        return (successLine.containsMatchIn(text)||successWithAmount.containsMatchIn(text)) &&
        !Regex("(?i)\\b(?:failed|unsuccessful|declined|reversed|pending|processing|cancelled|canceled|not (?:paid|successful|completed)|amount due|otp)\\b").containsMatchIn(text)
    }
    fun successfulMerchant(text: String): Boolean = explicitSuccess(text) &&
        !Regex("(?i)\\b(?:money transfer|own.account|self transfer|credit card bill|repayment|recharge|cash withdrawal|refund|payment received|received from|credited to|collect request)\\b").containsMatchIn(SmsIntelligence.normalize(text))
    // Some UPI receipts put a standalone number between a success heading and
    // a line that explicitly spells the amount in rupees. Do not guess from an
    // arbitrary number, transaction ID, account suffix, or an unrelated app.
    internal fun explicitTransferAmounts(raw: String): List<String> {
        val text=SmsIntelligence.normalize(raw)
        val lines = text.take(12000).lines().map { it.trim() }.filter { it.isNotBlank() }
        val heading = Regex("(?i)^(?:money sent successfully|payment successful(?:ly)?|paid successfully|sent successfully|transaction successful(?:ly)?|payment done successfully|transaction completed successfully)$")
        val rupees = Regex("(?i)^rupees\\s+[a-z][a-z\\s-]{1,90}\\s+only[.!]?$")
        if (Regex("(?i)\\b(?:failed|unsuccessful|declined|reversed|pending|processing|cancelled|canceled|not (?:paid|successful|completed)|amount due|otp)\\b").containsMatchIn(text)) return emptyList()
        return lines.mapIndexedNotNull { index, line ->
            if (!heading.matches(line)) return@mapIndexedNotNull null
            val next = index + if (lines.getOrNull(index + 1)?.equals("Amount", true) == true) 2 else 1
            val numeric = lines.getOrNull(next)?.replace(Regex("[✅✔✓]"),"")?.trim() ?: return@mapIndexedNotNull null
            if (!rupees.matches(lines.getOrNull(next + 1).orEmpty())) return@mapIndexedNotNull null
            val amount = amountPattern.matchEntire(SharedText.asciiDigits(numeric))?.groupValues?.get(1) ?: return@mapIndexedNotNull null
            SharedText.normalizedAmount(amount)
        }.distinct()
    }
    fun fingerprint(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
