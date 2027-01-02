package com.lumafin.app.ledger

import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

/** The capture is retained even when OCR is incomplete. It is not itself an expense. */
data class CaptureLocation(val latitude: Double, val longitude: Double, val accuracyMetres: Float, val observedAt: Long) {
    init { require(latitude in -90.0..90.0 && longitude in -180.0..180.0 && accuracyMetres.isFinite() && accuracyMetres >= 0 && observedAt >= 0) }
}
data class ReceiptCapture(val fingerprint: String, val source: Source, val text: String, val mime: String,
                          val capturedAt: Long, val paymentAt: Long? = null, val location: CaptureLocation? = null, val ignoredForReview:Boolean=false) {
    init {
        require(fingerprint.matches(Regex("[a-f0-9]{64}")) && source in setOf(Source.RECEIPT, Source.SHARED_TEXT))
        require(text.length <= 12000 && capturedAt >= 0 && (paymentAt == null || paymentAt in 0..capturedAt))
    }
    val hasAttachment get() = source == Source.RECEIPT
    fun evidence(): Evidence? {
        val text=SmsIntelligence.normalize(this.text)
        if(text.contains(ReceiptRecognition.CONFLICT)||text.contains("OCR amount conflict",true)||ReceiptParser.hasAmbiguousSignedAmount(text)||ReceiptParser.malformedPaymentAmount(text)||ReceiptParser.competingLabelledAmounts(text)||ReceiptParser.writtenAmountConflict(text)||PaymentReference.candidates(text).size>1)return null
        if(ReceiptTimes.assessCapture(text,capturedAt,paymentAt).conflict||ReceiptParser.settlementHeading(text)&&ReceiptParser.blocksSettlement(text))return null
        val ranked = ReceiptParser.parse(text)
        val parsed = if(source == Source.SHARED_TEXT && ranked.amount.isBlank()) {
            val general=SharedText.parse(text)
            // Unlabelled shared text is not trusted when it has balance/due/secret terms.
            if(Regex("(?i)\\b(?:balance|limit|due|otp|statement|cashback|offer)\\b").containsMatchIn(text)) ranked else general
        } else ranked
        if(PaymentDetails.conflictingCards(text)||ReceiptDetails.conflictingMerchants(text)||parsed.kind!=Kind.TRANSFER&&PaymentDetails.conflictingAccounts(text))return null
        val hint = ReceiptDetails.suggest(text)
        val minor = runCatching { SharedText.minor(parsed.amount, parsed.currency) }.getOrNull() ?: return null
        val payment = ReceiptParser.successfulMerchant(text)
        val kind = if (parsed.kind != Kind.UNKNOWN) parsed.kind else if (payment && hint.merchant.isNotBlank() && (hint.category != "Other" || ReceiptDetails.explicitMerchant(text))) Kind.PURCHASE else Kind.UNKNOWN
        val status = when {
            SharedText.parse(PhonePeReceipt.statusText(text)).status == Status.FAILED -> Status.FAILED
            ReceiptParser.explicitSuccess(text) -> Status.SETTLED
            else -> Status.PENDING
        }
        val metadata=PaymentDetails.parse(text,if(paymentAt!=null)TimeOrigin.PAYMENT else TimeOrigin.SHARED)
        // Refunds need an original purchase, and generic transfers cannot be inferred.
        return Evidence(source, fingerprint, kind, minor, parsed.currency, hint.merchant.ifBlank { "Shared receipt" },
            epochMillis = paymentAt ?: capturedAt, status = status, reference = PaymentReference.extract(text), account=PaymentDetails.accountSuffix(text), category = if(kind.expense) hint.category else "Other",
            fuelPurchasedMillilitres = if(kind.expense && hint.category == "Fuel") runCatching { ReceiptDetails.millilitres(hint.fuelLitres) }.getOrNull() else null, payment=metadata)
    }
}
data class PaymentTimeAssessment(val epochMillis:Long?=null,val conflict:Boolean=false)
object ReceiptTimes {
    private const val label = "(?:paid at|payment time|transaction time|paid on|payment date (?:and|&) time|transaction date (?:and|&) time|payment date|transaction date)"
    private const val time = "(\\d{1,2}:\\d{2}(?::\\d{2})?[ \\t]*(?:AM|PM)?)"
    private const val date = "(\\d{4}-\\d{2}-\\d{2}|\\d{1,2}[ -][A-Za-z]{3,9}[ -]\\d{4}|\\d{1,2}[-/]\\d{1,2}[-/]\\d{4})"
    private val timeFirst = Regex("(?i)\\b$label[ \\t]*:?[ \\t]*$time[ \\t]*[,–-]?[ \\t]*$date(?![0-9])")
    private val dateFirst = Regex("(?i)\\b$label[ \\t]*:?[ \\t]*$date[ \\t]*(?:[,–]|at)?[ \\t]*$time(?![0-9:])")
    fun bankAlertTime(text:String,capturedAt:Long,zone:ZoneId=ZoneId.systemDefault()):Long? =
        bankAlertAssessment(text,capturedAt,zone).epochMillis
    fun bankAlertAssessment(text:String,capturedAt:Long,zone:ZoneId=ZoneId.systemDefault()):PaymentTimeAssessment {
        if(!Regex("""(?i)\b(?:debited|credited|spent|paid|used|charged|withdrawn)\b""").containsMatchIn(text))return PaymentTimeAssessment()
        val pair=Regex("(?i)\\bon[ \\t]+$date[ \\t]+(?:at[ \\t]+)?$time(?![0-9:])")
        val pairs=pair.findAll(text).map{"Transaction date: ${it.groupValues[1]} ${it.groupValues[2]}"}.distinct().toList()
        if(pairs.isEmpty())return PaymentTimeAssessment()
        if(pairs.size!=1)return PaymentTimeAssessment(conflict=true)
        // Preserve explicit currency for ambiguous numeric date interpretation.
        return assess(pairs.single()+"\n"+if(Regex("""(?i)₹|\bINR\b|\bRs\.?""").containsMatchIn(text))"INR" else "",capturedAt,zone)
    }
    fun paymentTime(raw:String,capturedAt:Long,zone:ZoneId=ZoneId.systemDefault()):Long? =
        assess(raw,capturedAt,zone).epochMillis
    /**
     * A previously resolved receipt epoch belongs to the import-time timezone,
     * not whatever timezone is active during replay, review or restore.
     * Check the printed civil timestamp(s) independently of today's zone,
     * then validate that the retained epoch corresponds to a possible original
     * UTC offset. New captures without an epoch still use strict zone rules.
     */
    fun assessCapture(raw:String,capturedAt:Long,paymentAt:Long?,zone:ZoneId=ZoneId.systemDefault()):PaymentTimeAssessment {
        if(paymentAt==null)return assess(raw,capturedAt,zone)
        if(paymentAt !in 0..capturedAt)return PaymentTimeAssessment(conflict=true)
        val civil=assess(raw,Long.MAX_VALUE,ZoneOffset.UTC)
        if(civil.conflict)return civil
        // Older captures may lack recognisable printed time; retain their
        // existing timestamp rather than inventing one or shifting it.
        val wall=civil.epochMillis?:return PaymentTimeAssessment(paymentAt)
        val offsetMillis=wall-paymentAt
        if(offsetMillis % 1000L != 0L || offsetMillis !in -64_800_000L..64_800_000L)
            return PaymentTimeAssessment(conflict=true)
        val originalOffset=ZoneOffset.ofTotalSeconds((offsetMillis/1000L).toInt())
        val validated=assess(raw,capturedAt,originalOffset)
        return if(validated.conflict||validated.epochMillis!=paymentAt)PaymentTimeAssessment(conflict=true)
            else validated
    }
    /** Distinguish absent timestamps from contradictory/invalid printed timestamps. */
    fun assess(raw: String, capturedAt: Long, zone: ZoneId = ZoneId.systemDefault()): PaymentTimeAssessment {
        val text=SmsIntelligence.normalize(raw)
        fun parse(rawDate:String,rawTime:String):Long?=runCatching{
            val cleanDate=rawDate.replace(Regex("\\s+")," ").let{if(it.any(Char::isLetter))it.replace('-',' ') else if(it.matches(Regex("\\d{1,2}-.*")))it.replace('-','/') else it}
            val cleanTime=rawTime.trim().replace(Regex("\\s+")," ").uppercase(Locale.ENGLISH).replace(Regex("(?<=\\d)(AM|PM)$")){" "+it.value}
            val dateFormat=when {
                cleanDate.matches(Regex("\\d{4}-.*"))->"uuuu-MM-dd"
                cleanDate.matches(Regex("\\d{1,2}[-/]\\d{1,2}[-/]\\d{4}")) -> {
                    // An ambiguous numeric date is only interpreted as day/month
                    // on explicitly INR-denominated evidence.
                    require(!SharedText.hasForeignCurrency(text) && Regex("(?i)₹|\\bINR\\b|\\bRs\\.?").containsMatchIn(text))
                    "d/M/uuuu"
                }
                else-> if(cleanDate.split(" ").getOrNull(1)?.length==3) "d MMM uuuu" else "d MMMM uuuu"
            }
            val timeFormat=(if(cleanTime.endsWith("AM")||cleanTime.endsWith("PM"))"h" else "H")+
                (if(cleanTime.count{it==':'}==2)":mm:ss" else ":mm")+
                (if(cleanTime.endsWith("AM")||cleanTime.endsWith("PM"))" a" else "")
            fun strict(pattern:String)=java.time.format.DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(pattern).toFormatter(Locale.ENGLISH).withResolverStyle(java.time.format.ResolverStyle.STRICT)
            val local=LocalDateTime.of(LocalDate.parse(cleanDate,strict(dateFormat)),LocalTime.parse(cleanTime,strict(timeFormat)))
            // Refuse nonexistent or ambiguous local times (DST).
            val offset=zone.rules.getValidOffsets(local).singleOrNull()?:error("Ambiguous local time")
            local.toInstant(offset).toEpochMilli().takeIf{it in 0..capturedAt}
        }.getOrNull()
        val matches=timeFirst.findAll(text).map{it.groupValues[2] to it.groupValues[1]}+
            dateFirst.findAll(text).map{it.groupValues[1] to it.groupValues[2]}
        val labelled=matches.map{parse(it.first,it.second)}.toList()
        // Paytm and similar UPI receipt layouts print an unlabelled timestamp
        // directly after a labelled reference. Never use a phone status-bar clock.
        val printed = if(ReceiptParser.explicitSuccess(text) && PaymentReference.extract(text).isNotBlank()) {
            val lines=text.lines().map{it.trim()}.filter{it.isNotBlank()}
            val refLine=Regex("""(?i)\b(?:UPI\s+ref(?:erence)?(?:\s+(?:id|number|no))?|UPI\s+(?:transaction|txn)\s+(?:id|number|no|ref(?:erence)?)|RRN|UTR)\b""")
            val tf=Regex("(?i)^$time\\s*[,–-]?\\s*$date$")
            val df=Regex("(?i)^$date\\s*(?:[,–]|at)?\\s*$time$")
            lines.mapIndexedNotNull { index,line ->
                if(!refLine.containsMatchIn(line)) return@mapIndexedNotNull null
                val next=lines.getOrNull(index+1).orEmpty()
                // OCR frequently wraps the labelled reference onto its own line.
                // Skip only the exact extracted reference, never arbitrary digits.
                val reference=PaymentReference.extract(text).removePrefix("upi:")
                val following=if(next==reference && !line.contains(reference))lines.getOrNull(index+2).orEmpty() else next
                val a=tf.matchEntire(following);val b=df.matchEntire(following)
                when { a!=null -> a.groupValues[2] to a.groupValues[1]; b!=null -> b.groupValues[1] to b.groupValues[2]; else -> null }
            }.map{parse(it.first,it.second)}
        }else emptyList()
        // Pair separately labelled payment/transaction Date and Time fields only.
        // A date label alone does not justify inventing the clock time.
        val separateDate=Regex("(?im)^[ \\t]*(?:payment|transaction) date[ \\t]*[:=][ \\t]*$date[ \\t]*$")
        val separateTime=Regex("(?im)^[ \\t]*(?:payment|transaction) time[ \\t]*[:=][ \\t]*$time[ \\t]*$")
        val dates=separateDate.findAll(text).map{it.groupValues[1]}.distinct().toList()
        val times=separateTime.findAll(text).map{it.groupValues[1].trim()}.distinct().toList()
        val separate=if(dates.isNotEmpty()&&times.isNotEmpty()){
            if(dates.size==1&&times.size==1)listOf(parse(dates.single(),times.single()))else listOf(null)
        }else emptyList()
        // PhonePe prints the actual clock directly under Transaction Successful.
        // Never accept the status-bar clock or a timestamp elsewhere in the image.
        val phonePePattern=Regex("(?i)^$time[ \\t]+on[ \\t]+$date$")
        val phonePe=PhonePeReceipt.headerTimestamp(text).mapNotNull{line->
            phonePePattern.matchEntire(line)?.let{it.groupValues[2] to it.groupValues[1]}
        }.map{parse(it.first,it.second)}
        val values=labelled+printed+separate+phonePe
        val distinct=values.filterNotNull().distinct()
        return if(values.any{it==null}||distinct.size>1)PaymentTimeAssessment(conflict=true)
            else PaymentTimeAssessment(distinct.singleOrNull())
    }
}

