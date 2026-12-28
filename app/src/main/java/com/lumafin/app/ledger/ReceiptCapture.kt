package com.lumafin.app.ledger

import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The capture is retained even when OCR is incomplete. It is not itself an expense. */
data class CaptureLocation(val latitude: Double, val longitude: Double, val accuracyMetres: Float, val observedAt: Long) {
    init { require(latitude in -90.0..90.0 && longitude in -180.0..180.0 && accuracyMetres.isFinite() && accuracyMetres >= 0 && observedAt >= 0) }
}
data class ReceiptCapture(val fingerprint: String, val source: Source, val text: String, val mime: String,
                          val capturedAt: Long, val paymentAt: Long? = null, val location: CaptureLocation? = null) {
    init {
        require(fingerprint.matches(Regex("[a-f0-9]{64}")) && source in setOf(Source.RECEIPT, Source.SHARED_TEXT))
        require(text.length <= 12000 && capturedAt >= 0 && (paymentAt == null || paymentAt in 0..capturedAt))
    }
    val hasAttachment get() = source == Source.RECEIPT
    fun evidence(): Evidence? {
        val ranked = ReceiptParser.parse(text)
        val parsed = if(source == Source.SHARED_TEXT && ranked.amount.isBlank()) {
            val general=SharedText.parse(text)
            // Unlabelled shared text is not trusted when it has balance/due/secret terms.
            if(Regex("(?i)\\b(?:balance|limit|due|otp|statement)\\b").containsMatchIn(text)) ranked else general
        } else ranked
        val hint = ReceiptDetails.suggest(text)
        val minor = runCatching { SharedText.minor(parsed.amount, parsed.currency) }.getOrNull() ?: return null
        val payment = ReceiptParser.successfulMerchant(text)
        val kind = if (parsed.kind != Kind.UNKNOWN) parsed.kind else if (payment && hint.category != "Other" && hint.merchant.isNotBlank()) Kind.PURCHASE else Kind.UNKNOWN
        val status = if (ReceiptParser.explicitSuccess(text) && kind != Kind.UNKNOWN) Status.SETTLED else Status.PENDING
        // Refunds need an original purchase, and generic transfers cannot be inferred.
        return Evidence(source, fingerprint, kind, minor, parsed.currency, hint.merchant.ifBlank { "Shared receipt" },
            epochMillis = paymentAt ?: capturedAt, status = status, reference = PaymentReference.extract(text), category = if(kind.expense) hint.category else "Other",
            fuelPurchasedMillilitres = if(kind.expense && hint.category == "Fuel") runCatching { ReceiptDetails.millilitres(hint.fuelLitres) }.getOrNull() else null)
    }
}
object ReceiptTimes {
    private val pattern = Regex("(?i)\\b(?:paid at|payment time|transaction time|paid on)\\s*[:]?\\s*(\\d{1,2}:\\d{2}(?::\\d{2})?\\s*(?:AM|PM))\\s*[,–-]?\\s*(\\d{1,2}\\s+[A-Za-z]{3}\\s+\\d{4})")
    fun paymentTime(text: String, capturedAt: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
        val values = pattern.findAll(text).mapNotNull { m ->
            val time = m.groupValues[1].trim().replace(Regex("\\s+"), " ").uppercase(Locale.ENGLISH)
            val date = m.groupValues[2].replace(Regex("\\s+"), " ")
            runCatching {
                val format = DateTimeFormatter.ofPattern(if(time.count { it == ':' } == 2) "h:mm:ss a" else "h:mm a", Locale.ENGLISH)
                val local = LocalDateTime.of(LocalDate.parse(date, DateTimeFormatter.ofPattern("d MMM uuuu", Locale.ENGLISH)), LocalTime.parse(time, format))
                local.atZone(zone).toInstant().toEpochMilli()
            }.getOrNull()?.takeIf { it in 0..capturedAt }
        }.distinct().toList()
        return values.singleOrNull()
    }
}
