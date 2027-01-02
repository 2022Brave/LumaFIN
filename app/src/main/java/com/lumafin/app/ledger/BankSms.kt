package com.lumafin.app.ledger

import java.util.Locale

enum class AlertReason { UNAPPROVED, INVALID, SENSITIVE, NOTICE, NO_ACTION, AMOUNT_UNCLEAR, REFERENCE_CONFLICT, IDENTITY_CONFLICT, TIME_CONFLICT, SUSPICIOUS, RECOGNIZED }
data class AlertAssessment(val reason:AlertReason,val evidence:Evidence?=null)

/** Untrusted bank alert, converted to a review candidate, never an authorization. */
object BankSms {
    fun approvedSenders(input: String): Set<String> = input.split(',', '\n')
        .map { it.trim() }.filter { it.matches(Regex("[A-Za-z0-9-]{2,40}")) }
        .map { it.uppercase(Locale.ROOT) }.take(50).toSet()

    // Operator/region prefixes and TRAI suffixes can vary. Only opt-in, recognized financial header codes.
    private val bankCodes = setOf("HDFCBK","HDFCBA","HDFCBN","ICICIB","ICICIT","SBIINB","SBIUPI","SBICRD","AXISBK","AXISCC","KOTAKB","KOTAKM","IDFCFB","IDFCBK","INDUSB","INDBNK","YESBNK","BOIIND","BOBUPI","BOBCRD","PNBSMS","CANBNK","RBLBNK","RBLCRD","AMEXIN","FEDBNK","PAYTMB","PHONEP","GPAYUP","AIRTEL","FASTAG","HDFCCC","ICICCC","SBICAR","KOTAKC","AXISCB","AMEXCC","IDFCUP","BOBMSG","UCOBNK","UNIONB")
    private fun knownHeader(sender:String):String? {
        val value=sender.trim().uppercase(Locale.ROOT)
        if(value in bankCodes)return value
        // Recognize dashed and dashless renderings only if the inner code is
        // already allowlisted. No arbitrary phone number or promotional suffix.
        val parsed=Regex("^([A-Z]{2})-?([A-Z0-9]{6})(?:-?([TS]))?$").matchEntire(value)
        if(parsed!=null&&parsed.groupValues[2] in bankCodes)return parsed.groupValues[2]
        val unprefixed=Regex("^([A-Z0-9]{6})-([TS])$").matchEntire(value)
        return unprefixed?.groupValues?.get(1)?.takeIf{it in bankCodes}
    }
    fun recognizedBankHeader(sender:String)=knownHeader(sender)!=null
    fun senderIdentity(sender:String)=knownHeader(sender)?:sender.trim().uppercase(Locale.ROOT)
    fun senderAllowed(sender:String, approved:Set<String>, detect:Boolean):Boolean =
        sender.trim().uppercase(Locale.ROOT) in approved || detect && recognizedBankHeader(sender)
    private val secrets = Regex("\\b(?:otp|one[ -]time (?:password|passcode|pin)|verification code|security code|authentication code|login code|cvv|mpin|upi pin|password)\\b", RegexOption.IGNORE_CASE)
    private val notice = Regex("\\b(?:statement (?:generated|ready|available)|payment due|amount due|minimum due|pay by|pay before|reminder|offer|pre[ -]?approved|reward points|cashback offer)\\b", RegexOption.IGNORE_CASE)
    private val action = Regex("\\b(?:debited|credited|spent|deducted|transferred|used|charged|withdrawn|withdrawal|paid|payment received|payment successful|transaction successful|txn successful|payment completed|transaction completed|money sent|sent successfully|payment failed|transaction failed|declined|refunded|refund|reversal|reversed|recharged|recharge successful|top[ -]?up|topped up|purchased|purchase|pending|processing)\\b", RegexOption.IGNORE_CASE)
    // Some banks/apps place the amount between the event and its outcome.
    private val explicitEvent = Regex("""(?i)\b(?:payment|transaction|txn)\b[^\n]{0,100}\b(?:successful(?:ly)?|completed|received|failed|declined)\b|\b(?:successful|completed)\s+(?:payment|transaction|txn)\b""")

    // A digest or combined alert may include two independent payments of
    // identical value. Distinct numeric tokens alone cannot distinguish them.
    // Do not treat a standalone labelled amount as another payment event.
    private val eventSeparator=Regex("""(?i)[;\n]|(?<!rs)[.!?]\s+(?=[A-Za-z₹0-9])|\s+and\s+(?=(?:₹|INR\b|Rs\.?|[0-9]|your\b|another\b|payment\b|transaction\b|txn\b|card\b))""")
    private val amountOnly=Regex("""(?i)^\s*(?:amount paid|paid amount|total paid|payment amount|transaction amount)\s*[:=]?\s*(?:₹|INR|Rs\.?)?\s*[0-9][0-9,.]*\s*(?:₹|INR|Rs\.?)?\s*\.?\s*$""")
    private fun multiplePaymentEvents(text:String):Boolean =
        eventSeparator.split(text).asSequence().filter{clause->
            !amountOnly.matches(clause)&&(action.containsMatchIn(clause)||explicitEvent.containsMatchIn(clause))&&
                SharedText.parse(clause).amount.isNotBlank()
        }.take(2).count()>1

    // Recognize only literal, credential-free safety footers at the end of an
    // approved known financial header's alert. A credential, link, or arbitrary
    // wording never matches; the remainder still goes through the secret guard.
    private val safetyFooter=Regex("""(?i)(?:[.!;]\s+|\r?\n\s*)?(?:never share (?:your )?(?:OTP|OTP or PIN|OTP/PIN|UPI PIN)|do not share (?:your )?(?:OTP|OTP or PIN|OTP/PIN|UPI PIN))\s+with anyone[.!]?\s*$""")
    // Narrow bank grammar: visibly masked account + Dr/Cr + explicit amount.
    // Do not translate bare DR/CR, ledger balances, or arbitrary references.
    private const val maskedBankAccount="""(?:a/c|acct|account)[ \t]+[xX*•●]{1,16}[ \t]*[0-9]{2,4}(?![0-9A-Za-z])"""
    private const val inrValue="""(?:₹|INR\b|Rs\.?)[ \t]*[0-9][0-9,.]*(?![0-9A-Za-z])"""
    private val accountFirst=Regex("""(?im)(^|[;\n][ \t]*|[.!?][ \t]+)([ \t]*(?:your[ \t]+)?$maskedBankAccount)[ \t]+(Dr|Cr)\.?[ \t]+(by|with)[ \t]+(?=$inrValue)""")
    private val amountFirst=Regex("""(?im)(^|[;\n][ \t]*|[.!?][ \t]+)([ \t]*$inrValue)[ \t]+(Dr|Cr)\.?[ \t]+(to|from)[ \t]+(?=$maskedBankAccount)""")
    internal fun transactionBody(sender:String,raw:String):String {
        val body=SmsIntelligence.normalize(raw)
        if(!recognizedBankHeader(sender))return body
        val footer=safetyFooter.find(body)
        // Require a separate sentence/line, not a substring of a warning or
        // credential-containing payment instruction.
        val without=if(footer!=null&&footer.range.first>0&&
            (footer.value.first() in ".!;\r\n") )body.substring(0,footer.range.first) else body
        val clean=if(without!=body&&
            (action.containsMatchIn(without)||explicitEvent.containsMatchIn(without)||accountFirst.containsMatchIn(without)||amountFirst.containsMatchIn(without))&&
            SharedText.receiptCurrencyCandidates(without).isNotEmpty())without else body
        val first=accountFirst.replace(clean){m->
            val debit=m.groupValues[3].equals("Dr",true)
            if(debit&&m.groupValues[4].equals("by",true)||!debit&&m.groupValues[4].equals("with",true))
                m.groupValues[1]+m.groupValues[2]+(if(debit)" debited by " else " credited with ") else m.value
        }
        return amountFirst.replace(first){m->
            val debit=m.groupValues[3].equals("Dr",true)
            if(debit&&m.groupValues[4].equals("from",true)||!debit&&m.groupValues[4].equals("to",true))
                m.groupValues[1]+m.groupValues[2]+(if(debit)" debited from " else " credited to ") else m.value
        }
    }

    fun candidate(sender:String,body:String,sourceId:String,receivedAt:Long,approved:Set<String>):Evidence? =
        assess(sender,body,sourceId,receivedAt,approved).evidence

    fun assess(sender: String, rawBody: String, sourceId: String, receivedAt: Long, approved: Set<String>): AlertAssessment {
        val normalizedSender = sender.trim().uppercase(Locale.ROOT)
        if (normalizedSender !in approved || !normalizedSender.matches(Regex("[A-Z0-9-]{2,40}"))) return AlertAssessment(AlertReason.UNAPPROVED)
        if (rawBody.length !in 1..8192 || receivedAt < 0 || sourceId.isBlank()) return AlertAssessment(AlertReason.INVALID)
        val body=transactionBody(normalizedSender,rawBody)
        if(secrets.containsMatchIn(body)||Regex("(?i)\\b(?:share|enter|send)\\s+(?:your\\s+)?PIN\\b").containsMatchIn(body))return AlertAssessment(AlertReason.SENSITIVE)
        if(SmsIntelligence.suspicious(body))return AlertAssessment(AlertReason.SUSPICIOUS)
        if(SmsIntelligence.excludedSender(normalizedSender))return AlertAssessment(AlertReason.NOTICE)
        val primary=SmsIntelligence.paymentText(body)
        if(notice.containsMatchIn(primary))return AlertAssessment(AlertReason.NOTICE)
        if(!action.containsMatchIn(primary) && !explicitEvent.containsMatchIn(primary))return AlertAssessment(AlertReason.NO_ACTION)
        if(PaymentReference.candidates(body).size>1)return AlertAssessment(AlertReason.REFERENCE_CONFLICT)
        val draft = SharedText.parse(primary)
        if (draft.amount.isBlank()) return AlertAssessment(AlertReason.AMOUNT_UNCLEAR)
        // Ambiguous masked identifiers must not disappear into an otherwise
        // classifiable purchase. Own-account transfers can name both legs.
        if(PaymentDetails.conflictingCards(primary)||ReceiptDetails.conflictingMerchants(primary)||(draft.kind!=Kind.TRANSFER&&PaymentDetails.conflictingAccounts(primary))||
            (draft.kind !in setOf(Kind.CARD_SETTLEMENT,Kind.TRANSFER)&&PaymentDetails.conflictingCardIdentity(primary)))
            return AlertAssessment(AlertReason.IDENTITY_CONFLICT)
        if(multiplePaymentEvents(primary))return AlertAssessment(AlertReason.AMOUNT_UNCLEAR)
        val lower = primary.lowercase(Locale.ROOT)
        val metadata=PaymentDetails.parse(primary,TimeOrigin.SMS)
        val explicitCardPurchase=metadata.cardSuffix.isNotBlank() && Regex("""(?i)\bcard[^.\n]{0,35}\b(?:used|charged|spent)\b""").containsMatchIn(primary) &&
            Regex("""(?i)\bat\s+[a-z]""").containsMatchIn(primary)
        val labelledMerchant=if(ReceiptDetails.explicitMerchant(primary))ReceiptDetails.suggest(primary).merchant.takeIf{it.isNotBlank()} else null
        // Some alerts delimit a merchant with "Merchant: NAME" on the same
        // line as an amount. Require explicit label and a bounded end marker;
        // never treat a generic bank/UPI recipient as a purchase indication.
        val inlineMerchant=Regex("""(?i)\b(?:merchant(?: name)?|seller|vendor)\s*[:=]\s*([a-z][a-z0-9 &.'*_-]{1,79}?)(?=\s+(?:on|dated|ref(?:erence)?|UPI|VPA|avl|available)\b|[;.\n]|$)""")
            .findAll(primary).map{it.groupValues[1].trim()}
            .filterNot{Regex("""(?i)\b(?:account|card|bank|otp|pin|balance)\b|\d{6,}|@|https?""").containsMatchIn(it)}.distinct().toList().singleOrNull()
        val explicitMerchantPayment=(labelledMerchant!=null || inlineMerchant!=null) && metadata.outgoing && draft.status==Status.SETTLED &&
            metadata.mode in setOf(PaymentMode.UPI,PaymentMode.CREDIT_CARD,PaymentMode.DEBIT_CARD,PaymentMode.CARD,PaymentMode.WALLET) &&
            !Regex("""(?i)\b(?:bill|settlement|outstanding|repayment|emi|cash advance|recharged?|top[ -]?up|topped up|transfer|fee|charges|interest|refund|reversal|request|authorization|authorisation|hold)\b""").containsMatchIn(primary)
        val type = when {
            draft.kind != Kind.UNKNOWN -> draft.kind
            // Explicit card purchase only. Generic UPI/debit/credit is ambiguous.
            (Regex("\\b(?:spent|purchase[d]?)\\b").containsMatchIn(lower) ||
                Regex("\\b(?:was|has been) (?:used|charged)\\b").containsMatchIn(lower) && Regex("\\bat\\s+[a-z]").containsMatchIn(lower)) &&
                Regex("\\b(?:credit card|debit card|rupay credit|bank card|(?:hdfc|icici|sbi|axis|kotak|idfc)\\s+card)\\b").containsMatchIn(lower) &&
                !Regex("\\b(?:bill|settlement|outstanding|repayment|emi|cash advance|recharged?|top[ -]?up|topped up|transfer|fee|charges|interest|refund|reversal|request|authorization|authorisation|hold)\\b").containsMatchIn(lower) -> Kind.PURCHASE
            explicitMerchantPayment -> Kind.PURCHASE
            explicitCardPurchase && !Regex("""(?i)\b(?:bill|settlement|outstanding|repayment|emi|cash advance|recharged?|top[ -]?up|topped up|transfer|fee|charges|interest|refund|reversal|request|authorization|authorisation|hold)\b""").containsMatchIn(primary) -> Kind.PURCHASE
            else -> Kind.UNKNOWN
        }
        val minor = runCatching { SharedText.minor(draft.amount, draft.currency) }.getOrNull() ?: return AlertAssessment(AlertReason.AMOUNT_UNCLEAR)
        // Retain only a clearly delimited merchant, never account numbers, URL or UPI ID.
        val merchant = labelledMerchant ?: inlineMerchant ?: if(type==Kind.PURCHASE || type==Kind.UNKNOWN && draft.status==Status.SETTLED && metadata.outgoing) Regex("(?i)\\bat\\s+([a-z][a-z0-9 &.'*_-]{1,79}?)(?=\\s+(?:on|dated|ref(?:erence)?|avl|available)\\b|[,.]\\s|\\.$|$)")
            .find(primary)?.groupValues?.get(1)?.trim()?.takeUnless {
                Regex("(?i)\\b(?:card|account|otp|pin|balance|bank)\\b|\\d{6,}|@|https?").containsMatchIn(it)
            } else null
        val recipient=if(merchant==null && Regex("""(?i)\bUPI\b""").containsMatchIn(primary) &&
            metadata.outgoing)
            Regex("""(?i)\b(?:paid to|sent to|to)\s+([a-z][a-z0-9 &.'_-]{1,60}?)(?=\s+(?:on|ref(?:erence)?|UPI|VPA|via|avl|available)\b|[,.]\s|\.$|$)""").find(primary)?.groupValues?.get(1)?.trim()
                ?.takeUnless{Regex("""(?i)\b(?:your|own|account|card|bank|otp|pin|balance|from)\b|\d{6,}|@|https?""").containsMatchIn(it)}
            else null
        // A reference or labelled transaction timestamp may appear after an available-balance
        // suffix. Amount parsing stays restricted to primary; metadata/reference uses full text.
        val timeEvidence=ReceiptTimes.assess(body,receivedAt)
        if(timeEvidence.conflict)return AlertAssessment(AlertReason.TIME_CONFLICT)
        val inlineTime=ReceiptTimes.bankAlertAssessment(primary,receivedAt)
        if(inlineTime.conflict || timeEvidence.epochMillis!=null&&inlineTime.epochMillis!=null&&kotlin.math.abs(timeEvidence.epochMillis-inlineTime.epochMillis)>60_000L)
            return AlertAssessment(AlertReason.TIME_CONFLICT)
        val printed=timeEvidence.epochMillis ?: inlineTime.epochMillis
        val payment=metadata.copy(timeOrigin=if(printed!=null)TimeOrigin.PAYMENT else TimeOrigin.SMS)
        return AlertAssessment(AlertReason.RECOGNIZED,Evidence(Source.SMS, sourceId, type, minor, draft.currency,
            party = merchant ?: recipient ?: "Alert from $normalizedSender", epochMillis = printed ?: receivedAt, status = draft.status, reference = PaymentReference.extract(body),
            account=PaymentDetails.accountSuffix(primary),
            category = when (type) { Kind.TOLL -> "Tolls"; Kind.FEE -> "Fees"; else -> "Other" }, payment=payment))
    }
}
