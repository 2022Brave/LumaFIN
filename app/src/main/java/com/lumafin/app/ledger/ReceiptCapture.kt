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
    private const val label = "(?:paid at|payment time|transaction time|paid on|payment date and time|transaction date and time)"
    private const val time = "(\\d{1,2}:\\d{2}(?::\\d{2})?\\s*(?:AM|PM)?)"
    private const val date = "(\\d{4}-\\d{2}-\\d{2}|\\d{1,2}\\s+[A-Za-z]{3}\\s+\\d{4}|\\d{1,2}/\\d{1,2}/\\d{4})"
    private val timeFirst = Regex("(?i)\\b$label\\s*:?\\s*$time\\s*[,–-]?\\s*$date(?![0-9])")
    private val dateFirst = Regex("(?i)\\b$label\\s*:?\\s*$date\\s*(?:[,–]|at)?\\s*$time(?![0-9:])")
    fun paymentTime(text: String, capturedAt: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
        fun parse(rawDate:String,rawTime:String):Long?=runCatching{
            val cleanDate=rawDate.replace(Regex("\\s+")," ")
            val cleanTime=rawTime.trim().replace(Regex("\\s+")," ").uppercase(Locale.ENGLISH).replace(Regex("(?<=\\d)(AM|PM)$")){" "+it.value}
            val dateFormat=when {
                cleanDate.matches(Regex("\\d{4}-.*"))->"uuuu-MM-dd"
                "/" in cleanDate -> {
                    // An ambiguous numeric date is only interpreted as day/month
                    // on explicitly INR-denominated evidence.
                    require(!SharedText.hasForeignCurrency(text) && Regex("(?i)₹|\\bINR\\b|\\bRs\\.?").containsMatchIn(text))
                    "d/M/uuuu"
                }
                else->"d MMM uuuu"
            }
            val timeFormat=(if(cleanTime.endsWith("AM")||cleanTime.endsWith("PM"))"h" else "H")+
                (if(cleanTime.count{it==':'}==2)":mm:ss" else ":mm")+
                (if(cleanTime.endsWith("AM")||cleanTime.endsWith("PM"))" a" else "")
            fun strict(pattern:String)=DateTimeFormatter.ofPattern(pattern,Locale.ENGLISH).withResolverStyle(java.time.format.ResolverStyle.STRICT)
            val local=LocalDateTime.of(LocalDate.parse(cleanDate,strict(dateFormat)),LocalTime.parse(cleanTime,strict(timeFormat)))
            // Refuse nonexistent or ambiguous local times (DST).
            val offset=zone.rules.getValidOffsets(local).singleOrNull()?:error("Ambiguous local time")
            local.toInstant(offset).toEpochMilli().takeIf{it in 0..capturedAt}
        }.getOrNull()
        val matches=timeFirst.findAll(text).map{it.groupValues[2] to it.groupValues[1]}+
            dateFirst.findAll(text).map{it.groupValues[1] to it.groupValues[2]}
        val values=matches.map{parse(it.first,it.second)}.toList()
        return if(values.any{it==null})null else values.filterNotNull().distinct().singleOrNull()
    }
}
