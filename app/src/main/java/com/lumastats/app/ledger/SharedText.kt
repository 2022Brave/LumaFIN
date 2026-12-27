package com.lumastats.app.ledger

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
    // Deliberately conservative: only propose an INR amount if there is exactly
    // one distinct currency-tagged amount. Never treat balance or limit as payable.
    fun parse(text: String): Draft {
        val t = text.lowercase(Locale.ROOT)
        val amounts = Regex("(?:₹|\\binr\\b|\\brs\\.?)\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)", RegexOption.IGNORE_CASE)
            .findAll(text).map { it.groupValues[1].replace(",", "") }.mapNotNull {
                runCatching { BigDecimal(it).stripTrailingZeros().toPlainString() }.getOrNull()
            }.distinct().toList()
        val status = when {
            Regex("\\b(failed|declined|unsuccessful|cancelled|reversed)\\b").containsMatchIn(t) -> Status.FAILED
            Regex("\\b(pending|processing|initiated|due|otp)\\b").containsMatchIn(t) -> Status.PENDING
            Regex("\\b(successful|debited|credited|paid|spent|deducted|received)\\b").containsMatchIn(t) -> Status.SETTLED
            else -> Status.PENDING
        }
        val kind = when {
            ("otp" in t || "statement" in t || "payment due" in t || "amount due" in t) -> Kind.UNKNOWN
            Regex("credit card bill|payment towards (?:your )?credit card|payment received (?:for|towards) (?:your )?credit card").containsMatchIn(t) -> Kind.CARD_SETTLEMENT
            Regex("\\b(refund|refunded|reversal)\\b").containsMatchIn(t) -> Kind.REFUND
            "fastag" in t && Regex("\\b(recharge|top.?up)\\b").containsMatchIn(t) -> Kind.WALLET_TOPUP
            "fastag" in t && Regex("\\b(toll|deducted)\\b").containsMatchIn(t) -> Kind.TOLL
            "atm" in t && "withdraw" in t -> Kind.CASH_WITHDRAWAL
            "wallet" in t && Regex("\\b(recharge|top.?up)\\b").containsMatchIn(t) -> Kind.WALLET_TOPUP
            // Debits might be own-account transfers; credits might be refunds or transfers.
            else -> Kind.UNKNOWN
        }
        return Draft(amounts.singleOrNull().orEmpty(), "INR", kind, status)
    }
}
