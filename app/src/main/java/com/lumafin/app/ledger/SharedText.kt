package com.lumafin.app.ledger

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Currency
import java.util.Locale

data class Draft(val amount: String = "", val currency: String = "INR", val kind: Kind = Kind.UNKNOWN, val status: Status = Status.PENDING)
object SharedText {
    fun minor(amount: String, currency: String): Long {
        val digits = Currency.getInstance(currency).defaultFractionDigits
        require(digits >= 0)
        val value = BigDecimal(amount.trim()).movePointRight(digits).setScale(0, RoundingMode.UNNECESSARY).longValueExact()
        require(value > 0)
        return value
    }
    // Accept well-formed Indian/Western grouping and an explicit INR marker on
    // either side. Reject partial matches (e.g. malformed 1,23 or 12.345).
    private const val numeric = "(?:[0-9]+|[0-9]{1,3}(?:,[0-9]{3})+|[0-9]{1,2}(?:,[0-9]{2})+,[0-9]{3})(?:[.][0-9]{1,2})?"
    private const val marker = "(?:₹|\\bINR\\b|\\bRs\\.?(?![A-Za-z])|रु\\.?|रुपये)"
    // First collect whole currency-adjacent tokens, then validate grouping.
    // A malformed second amount must not disappear and make a different
    // valid amount look unambiguous. Sentence punctuation is not a decimal.
    private const val rawNumber = "[0-9][0-9,.]*"
    private val prefix = Regex("""(?i)$marker\s*[:=]?\s*($rawNumber[A-Za-z]*)""")
    private val suffix = Regex("""(?i)(?<![0-9A-Za-z,.−–—-])($rawNumber)[ \t]*$marker""")
    private fun currencyTokens(text:String):List<String> =
        (prefix.findAll(text).map { it.groupValues[1].let{v->if(v.endsWith(".")||v.endsWith(","))v.dropLast(1) else v} } +
            suffix.findAll(text).map{it.groupValues[1]}).toList()
    internal fun receiptCurrencyCandidates(text:String):List<String> {
        val digits=asciiDigits(text)
        if(hasForeignCurrency(digits)||hasAmbiguousSign(digits)||malformedCurrencyAmount(digits))return emptyList()
        return currencyTokens(digits).mapNotNull(::normalizedAmount).distinct()
    }
    internal fun malformedCurrencyAmount(text:String):Boolean =
        currencyTokens(asciiDigits(text)).any{!numericPattern.matches(it) || (normalizedAmount(it)==null && !it.matches(Regex("0+(?:\\.0{1,2})?")))}
    // A signed amount or range cannot be safely converted into a positive
    // expense, including when OCR inserted spaces around the minus sign.
    private val ambiguousSign=Regex("""(?i)(?:[-−–—+][ \t]*$marker[ \t]*[:=]?[ \t]*[0-9]|$marker[ \t]*[:=]?[ \t]*[-−–—+][ \t]*[0-9]|[-−–—+][ \t]*$numeric[ \t]*$marker|$marker[ \t]*[:=]?[ \t]*$numeric[ \t]*[-−–—][ \t]*[0-9]|$numeric[ \t]*[-−–—][ \t]*$numeric[ \t]*$marker|\([ \t]*(?:$marker[ \t]*$numeric|$numeric[ \t]*$marker)[ \t]*\))""")
    private val foreign = Regex("(?i)\\b(?:USD|EUR|GBP|AED|SGD|CAD|AUD|JPY|HKD|CHF|CNY|THB|SAR|NZD|MYR|IDR|NPR|BDT|PKR|LKR|BHD|KWD|OMR|QAR|KRW|RUB|ZAR)\\b|[$€£¥]")
    private val numericPattern=Regex("^$numeric$")
    internal fun asciiDigits(text:String):String=text.map{Character.digit(it,10).takeIf{digit->digit in 0..9}?.let{digit->'0'+digit}?:it}.joinToString("")
    fun hasForeignCurrency(text:String)=foreign.containsMatchIn(text)
    internal fun hasAmbiguousSign(text:String)=ambiguousSign.containsMatchIn(asciiDigits(text))
    internal fun normalizedAmount(raw:String):String? = runCatching {
        val digits=asciiDigits(raw)
        require(numericPattern.matches(digits))
        val amount=BigDecimal(digits.replace(",","")).stripTrailingZeros().toPlainString()
        minor(amount,"INR");amount
    }.getOrNull()
    private val failedStatus = Regex("\\b(failed|declined|unsuccessful|not (?:a )?success|cancelled|canceled|not (?:been )?(?:paid|successful|completed|debited|credited|received|deducted|refunded|transferred|spent|charged|used))\\b")
    private val pendingStatus = Regex("\\b(pending|processing|initiated|due|otp|not yet (?:been )?(?:paid|successful|completed|debited|credited|received|deducted|refunded|transferred|spent|charged|used)|will be (?:charged|debited|credited|used|paid|deducted|refunded|reversed|transferred|processed|completed)|to be (?:debited|credited|paid|charged|deducted|refunded)|awaiting (?:payment|confirmation|approval)|(?:payment|collect) request|request(?:ed)? (?:money|payment)|authori[sz]ation hold|scheduled)\\b")
    private val settledStatus = Regex("\\b(successful(?:ly)?|payment completed|transaction completed|charged|purchased|(?:was|has been) used|card[^.\\n]{0,24}used|debited|credited|paid|spent|deducted|received|transferred|withdrawn|recharged|topped up|refunded|money sent|sent successfully)\\b")
    private val reversed=Regex("""\b(?:reversed|reversal)\b""")
    private val returnedCredit=Regex("""\b(?:credited back|refunded to (?:your )?(?:account|a/c|card|wallet)|returned to (?:your )?(?:account|a/c|card|wallet))\b""")
    internal fun blocksSettlement(text:String)=text.lowercase(Locale.ROOT).let{
        failedStatus.containsMatchIn(it)||pendingStatus.containsMatchIn(it)||reversed.containsMatchIn(it)
    }
    fun parse(text: String): Draft {
        val t = text.lowercase(Locale.ROOT)
        val digits=asciiDigits(text)
        val tokens=currencyTokens(digits)
        val amounts = if(hasForeignCurrency(text)||hasAmbiguousSign(digits)||tokens.any{normalizedAmount(it)==null}) emptyList()
            else tokens.mapNotNull(::normalizedAmount).distinct()
        val status = when {
            failedStatus.containsMatchIn(t) -> Status.FAILED
            pendingStatus.containsMatchIn(t) -> Status.PENDING
            // Reversal of the original payment is not a confirmed credit.
            // Only explicit returned-credit evidence may be reviewed as a
            // settled refund; never auto-post or erase the original expense.
            reversed.containsMatchIn(t) -> if(returnedCredit.containsMatchIn(t))Status.SETTLED else if(Regex("""\b(reversed)\b""").containsMatchIn(t))Status.FAILED else Status.PENDING
            settledStatus.containsMatchIn(t) -> Status.SETTLED
            else -> Status.PENDING
        }
        val kind = when {
            ("otp" in t || "statement" in t || "payment due" in t || "amount due" in t) -> Kind.UNKNOWN
            Regex("\\b(refund|refunded|reversal)\\b").containsMatchIn(t) || reversed.containsMatchIn(t)&&returnedCredit.containsMatchIn(t) -> Kind.REFUND
            Regex("credit card bill|credit card payment received|payment towards (?:your )?credit card|payment received (?:for|towards|on) (?:your )?(?:[a-z]+ )?credit card|credit card (?:repayment|settlement)|payment (?:of|to) (?:your )?(?:[a-z]+ )?credit card|credit card[^.\\n]{0,50}payment (?:received|successful)|payment[^.\\n]{0,50}(?:received|credited)[^.\\n]{0,50}credit card").containsMatchIn(t) -> Kind.CARD_SETTLEMENT
            Regex("\\b(?:own[ -]account transfer|transfer(?:red)? (?:to|from) (?:your )?own account|self transfer)\\b").containsMatchIn(t) -> Kind.TRANSFER
            "fastag" in t && Regex("\\b(recharged?|top.?up|topped up)\\b").containsMatchIn(t) -> Kind.WALLET_TOPUP
            "fastag" in t && Regex("\\b(toll|deducted)\\b").containsMatchIn(t) -> Kind.TOLL
            "atm" in t && ("withdraw" in t || "cash withdrawn" in t) -> Kind.CASH_WITHDRAWAL
            "wallet" in t && Regex("\\b(recharged?|top.?up|topped up)\\b").containsMatchIn(t) -> Kind.WALLET_TOPUP
            Regex("\\b(?:salary (?:credited|received)|credited[^.]{0,40}salary|salary credit)\\b").containsMatchIn(t) && status==Status.SETTLED -> Kind.INCOME
            // Debits might be own-account transfers; credits might be refunds or transfers.
            else -> Kind.UNKNOWN
        }
        return Draft(amounts.singleOrNull().orEmpty(), "INR", kind, status)
    }
}
