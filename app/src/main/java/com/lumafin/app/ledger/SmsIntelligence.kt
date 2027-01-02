package com.lumafin.app.ledger

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatterBuilder
import java.time.format.ResolverStyle
import java.util.Locale

/** Original, deterministic SMS interpretation. Only explicitly labelled INR values
 * are accepted here; no raw text, links, full account numbers or credentials survive. */
object SmsIntelligence {
    private val translations=listOf(
        "आपके खाते से" to "from your account", "आपके खाते में" to "to your account",
        "aapke khate se" to "from your account", "aapke khate mein" to "to your account",
        "क्रेडिट कार्ड" to "credit card", "डेबिट कार्ड" to "debit card",
        "उपलब्ध शेष" to "available balance", "उपलब्ध बैलेंस" to "available balance",
        "भुगतान लंबित" to "payment pending", "भुगतान विफल" to "payment failed",
        "भुगतान सफल नहीं" to "payment failed", "भुगतान सफल" to "payment successful", "डेबिट नहीं" to "not debited", "क्रेडिट नहीं" to "not credited",
        "काटे नहीं गए" to "not debited", "जमा नहीं हुए" to "not credited", "काटे गए" to "debited", "जमा हुए" to "credited", "खर्च किए" to "spent",
        "की देय राशि" to "amount due", "देय तिथि" to "due date",
        "ओटीपी" to "OTP", "पिन" to "PIN", "पासवर्ड" to "password",
        "कुल भुगतान" to "total paid", "भुगतान राशि" to "payment amount",
        "कुल राशि" to "total amount", "व्यापारी का नाम" to "merchant name",
        "भुगतान की तारीख" to "payment date", "भुगतान का समय" to "payment time",
        "रक्कम वजा झाली नाही" to "not debited", "रक्कम जमा झाली नाही" to "not credited",
        "तुमच्या खात्यातून" to "from your account", "तुमच्या खात्यात" to "to your account",
        "रक्कम वजा झाली" to "debited", "रक्कम जमा झाली" to "credited",
        "पेमेंट अयशस्वी" to "payment failed", "पेमेंट प्रलंबित" to "payment pending", "पेमेंट यशस्वी नाही" to "payment failed", "पेमेंट यशस्वी" to "payment successful",
        "আপনার অ্যাকাউন্ট থেকে" to "from your account", "আপনার অ্যাকাউন্টে" to "to your account",
        "টাকা কাটা হয়নি" to "not debited", "টাকা জমা হয়নি" to "not credited",
        "টাকা কাটা হয়েছে" to "debited", "টাকা জমা হয়েছে" to "credited",
        "পেমেন্ট ব্যর্থ" to "payment failed", "পেমেন্ট অপেক্ষমাণ" to "payment pending", "পেমেন্ট সফল হয়নি" to "payment failed", "পেমেন্ট সফল" to "payment successful",
        "ওটিপি" to "OTP", "পিন" to "PIN", "পাসওয়ার্ড" to "password",
        "તમારા ખાતામાંથી" to "from your account", "તમારા ખાતામાં" to "to your account",
        "રકમ કપાઈ નથી" to "not debited", "રકમ જમા થઈ નથી" to "not credited",
        "રકમ કપાઈ" to "debited", "રકમ જમા થઈ" to "credited",
        "ચુકવણી નિષ્ફળ" to "payment failed", "ચુકવણી બાકી" to "payment pending", "ચુકવણી સફળ નથી" to "payment failed", "ચુકવણી સફળ" to "payment successful",
        "ઓટીપી" to "OTP", "પિન" to "PIN", "પાસવર્ડ" to "password",
        "डेबिट" to "debited", "क्रेडिट" to "credited"
    ).map{(from,to)->Regex("(?<![\\p{L}\\p{M}])"+Regex.escape(from)+"(?![\\p{L}\\p{M}])",RegexOption.IGNORE_CASE) to to}
    fun normalize(body:String):String {
        val digits=body.map{c->if(Character.isDigit(c))Character.digit(c,10).takeIf{it in 0..9}?.let{'0'+it}?:c else c}.joinToString("")
        if(digits.none{it in '\u0900'..'\u09ff'||it in '\u0a80'..'\u0aff'}&&!digits.contains("aapke khate",true))return digits
        val translated=translations.fold(digits){text,(pattern,replacement)->pattern.replace(text,replacement)}
        // Unknown residual negation makes the alert ambiguous; never upgrade it
        // to a successful payment simply because one translated word matched.
        val negative=Regex("(?<![\\p{L}\\p{M}])(?:नहीं|नाही|হয়নি|নয়|নেই|નથી)(?![\\p{L}\\p{M}])")
        return if(negative.containsMatchIn(translated)) translated+"\nprocessing" else translated
    }
    private const val amount="(?:₹|INR\\b|Rs\\.?(?![A-Za-z])|रु\\.?|रुपये)\\s*[:=]?\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)(?![0-9A-Za-z]|[,.][0-9])"
    private const val availability="(?:av[al]?l?\\.?|avbl\\.?|avail\\.?|available|closing|remaining|ledger|current|updated)"
    private const val balance="(?:$availability\\s+(?:account\\s+)?(?:bal(?:ance)?\\.?))"
    private const val limit="(?:av[al]?l?\\.?|avbl\\.?|avail\\.?|available|remaining)\\s+(?:credit\\s+)?limit"
    private const val suffixAmount="([0-9][0-9,]*(?:\\.[0-9]{1,2})?)[ \\t]*(?:₹|INR\\b|Rs\\.?(?![A-Za-z])|रु\\.?|रुपये)(?![A-Za-z])"
    private val balanceField=Regex("(?i)\\b($balance|$limit|balance)\\s*(?:is|of|[:=])?\\s*(?:$amount|$suffixAmount)")
    private val balanceWasPayment=Regex("""(?i)^[ \t]*(?:(?:was|has been|had been|is being)[ \t]+)?(?:debited|credited|spent|deducted|transferred|used|charged|withdrawn|paid)\b""")
    // A balance can be the subject of a real transaction, not an incidental
    // balance observation. Never strip a value followed by a payment verb.
    private fun incidentalBalance(text:String,match:MatchResult):Boolean =
        !balanceWasPayment.containsMatchIn(text.substring(match.range.last+1))
    private val marker=Regex("(?i)₹|\\b(?:INR|Rs\\.?)\\b|रुपये|रु")
    private val dueField=Regex("(?i)\\b(?:total (?:amount )?due|amount due|total payable|outstanding amount|bill amount|amount payable|(?:your )?(?:electricity|water|gas|mobile|postpaid|broadband|credit card) bill|(?:insurance )?premium due|EMI due)\\s*(?:is|of|[:=])?\\s*$amount")
    private val billDate=Regex("(?i)\\b(?:due date|pay (?:on or )?before|pay by|payable by|due on|last date)\\s*[:=]?\\s*(\\d{4}-\\d{2}-\\d{2}|\\d{1,2}[-/]\\d{1,2}[-/]\\d{4}|\\d{1,2}[ -][A-Za-z]{3,9}[ -]\\d{4})(?![0-9A-Za-z])")
    private val billProof=Regex("(?i)\\b(?:credit card|electricity|water bill|gas bill|postpaid|broadband|bill|EMI|premium|insurance|subscription|invoice)\\b")
    private val notBill=Regex("(?i)\\b(?:offer|cashback|discount|reward|pre[ -]?approved|apply now|loan available|starting from|convert|paid|received|successful|debited|credited|failed|cancelled|canceled|not due|no dues|zero due)\\b")
    private val dueProof=Regex("(?i)\\b(?:total (?:amount )?due|amount due|total payable|amount payable|bill amount|due date|pay by|pay before|payable by|due on|EMI due|premium due)\\b")
    private val minPrefix=Regex("(?i)\\b(?:minimum|min\\.?)\\s+$")
    private val suspiciousLink=Regex("(?i)https?://[^\\s]+\\.apk(?:[?/#\\s]|$)")
    private val actionWithDate=Regex("(?i)\\b(?:spent|debited|credited|charged|deducted|paid|payment successful)\\b")
    private val extraNotice=Regex("(?i)^\\s*next (?:bill|payment) due\\s*(?:is|:)?\\s*$amount\\s*\\.?\\s*$")
    private val excludedSender=Regex("(?i)(?:-[PG])$")
    fun suspicious(body:String)=suspiciousLink.containsMatchIn(body)
    fun excludedSender(sender:String)=excludedSender.containsMatchIn(sender)||sender.takeLast(1).uppercase(Locale.ROOT) in setOf("P","G") && BankSms.recognizedBankHeader(sender.dropLast(1))
    fun paymentText(normalized:String):String {
        // Only remove exactly labelled balance/limit values, not the rest of the SMS.
        // If the balance label itself is the target of a transaction ("balance debited"),
        // the pattern cannot match and the existing ambiguity guard remains in effect.
        val clean=balanceField.replace(normalized){if(incidentalBalance(normalized,it))" " else it.value}
        val clauses=clean.split(Regex("[;\\n]|[.!?]\\s+(?=[A-Za-z])"))
        val confirms=clauses.filter{actionWithDate.containsMatchIn(it)&&SharedText.parse(it).status==Status.SETTLED&&SharedText.parse(it).amount.isNotBlank()}
        // Do not drop other notices on inference alone. Only an explicitly
        // separated next-cycle notice, alongside a single settled payment clause.
        if(confirms.size==1 && clauses.any{extraNotice.containsMatchIn(it)} &&
            clauses.filter{extraNotice.containsMatchIn(it)}.none{actionWithDate.containsMatchIn(it)})
            return clauses.filterNot{extraNotice.containsMatchIn(it)}.joinToString(". ")
        return clean
    }
    private fun minor(raw:String):Long?=SharedText.normalizedAmount(raw)?.let{runCatching{SharedText.minor(it,"INR")}.getOrNull()}
    private fun reportedMinor(raw:String):Long?=if(raw.matches(Regex("0+(?:\\.0{1,2})?")))0L else minor(raw)
    private fun dueDate(text:String,at:Long,zone:ZoneId):LocalDate? {
        val matches=billDate.findAll(text).map{it.groupValues[1]}.distinct().toList()
        if(matches.size!=1)return null
        val raw=matches.single()
        val fmt=when{
            raw.matches(Regex("\\d{4}-.*"))->"uuuu-MM-dd"
            raw.matches(Regex("\\d{1,2}[-/]\\d{1,2}[-/]\\d{4}"))->"d/M/uuuu"
            raw.replace('-',' ').split(' ').getOrNull(1)?.length==3->"d MMM uuuu"
            else->"d MMMM uuuu"
        }
        val cleaned=if(fmt=="d/M/uuuu")raw.replace('-','/')else if(fmt.startsWith("d "))raw.replace('-',' ')else raw
        val day=runCatching{LocalDate.parse(cleaned,DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(fmt).toFormatter(Locale.ENGLISH).withResolverStyle(ResolverStyle.STRICT))}.getOrNull()?:return null
        val observed=Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        return day.takeIf{!it.isBefore(observed.minusDays(31))&&!it.isAfter(observed.plusDays(400))}
    }
    fun observations(sender:String,body:String,sourceId:String,receivedAt:Long,assessment:AlertAssessment,zone:ZoneId=ZoneId.systemDefault()):SmsSignals {
        if(assessment.reason in setOf(AlertReason.UNAPPROVED,AlertReason.INVALID,AlertReason.SENSITIVE,AlertReason.SUSPICIOUS))return SmsSignals()
        if(excludedSender(sender))return SmsSignals()
        val text=BankSms.transactionBody(sender,body)
        val issuer=BankSms.senderIdentity(sender)
        if(!issuer.any(Char::isLetter)||Regex("\\d{6,}").containsMatchIn(issuer))return SmsSignals()
        val unresolved=if(assessment.reason in setOf(AlertReason.AMOUNT_UNCLEAR,AlertReason.REFERENCE_CONFLICT,AlertReason.IDENTITY_CONFLICT,AlertReason.TIME_CONFLICT)) UnreadPayment(sourceId,issuer,receivedAt) else null
        if(SharedText.hasForeignCurrency(text)||!marker.containsMatchIn(text))return SmsSignals(unresolved=unresolved)
        if(suspicious(text))return SmsSignals()
        val meta=PaymentDetails.parse(text,TimeOrigin.SMS)
        val card=meta.cardSuffix.takeIf{it.length==4}
        val bank=PaymentDetails.accountSuffix(text).removePrefix("••••").takeIf{it.length==4}
        val accounts=mutableListOf<AccountObservation>()
        // Conflicting card/account identifiers cannot be assigned by guesswork.
        val counterparty=Regex("""(?i)\b(?:to|from)\s+(?:the\s+)?(?:recipient|beneficiary|merchant|other|third[ -]party)(?:'s)?\b|\b(?:beneficiary|recipient|merchant)\s+(?:a/c|account|acct|card)\b""").containsMatchIn(text)
        val debitToBank=meta.outgoing&&Regex("""(?i)\bto\s+(?!your\b|own\b)(?:a/c|account|acct)\b""").containsMatchIn(text)
        val creditFromBank=!meta.outgoing&&Regex("""(?i)\b(?:credited|received)\b[^.;\n]{0,80}\bfrom\s+(?!your\b|own\b)(?:a/c|account|acct)\b""").containsMatchIn(text)
        val settlingForeignCard=assessment.evidence?.kind==Kind.CARD_SETTLEMENT && !Regex("""(?i)\byour\s+(?:credit\s+)?card\b""").containsMatchIn(text)
        if(!counterparty && !debitToBank && !creditFromBank && !settlingForeignCard && (card!=null&&bank==null || bank!=null&&card==null) && (assessment.reason==AlertReason.NO_ACTION || assessment.evidence?.status==Status.SETTLED)){
            val id=AccountIdentity(issuer,card?:bank!!,if(card!=null)AccountType.CARD else AccountType.BANK)
            val matches=balanceField.findAll(text).filter{incidentalBalance(text,it)}.mapNotNull{m->
                val type=if(m.groupValues[1].contains("limit",true))ReportedValue.AVAILABLE_LIMIT else ReportedValue.BALANCE
                val value=reportedMinor(m.groupValues[2].ifBlank{m.groupValues[3]})?:return@mapNotNull null
                if(type==ReportedValue.AVAILABLE_LIMIT&&id.type!=AccountType.CARD || type==ReportedValue.BALANCE&&id.type==AccountType.CARD)return@mapNotNull null
                type to value
            }.groupBy({it.first},{it.second})
            for((type,values) in matches) values.distinct().singleOrNull()?.let{accounts+=AccountObservation(id,type,it,receivedAt,sourceId)}
            if(assessment.reason==AlertReason.RECOGNIZED||accounts.isNotEmpty())accounts+=AccountObservation(id,ReportedValue.IDENTIFIED,null,receivedAt,sourceId)
        }
        val bills=mutableListOf<BillObservation>()
        if(assessment.reason==AlertReason.NOTICE||assessment.reason==AlertReason.NO_ACTION){
            val date=dueDate(text,receivedAt,zone)
            // A minimum-due value is not the bill total. A full total with a
            // separately labelled minimum is accepted only when one total is explicit.
            val values=dueField.findAll(text).filterNot{m->
                minPrefix.containsMatchIn(text.substring((m.range.first-16).coerceAtLeast(0),m.range.first))
            }.mapNotNull{minor(it.groupValues[1])}.distinct().toList()
            if(date!=null&&billProof.containsMatchIn(text)&&dueProof.containsMatchIn(text)&&!notBill.containsMatchIn(text)&&values.size==1){
                val type=when{
                    Regex("(?i)\\bcredit card\\b").containsMatchIn(text)->BillType.CARD
                    Regex("(?i)\\bEMI\\b").containsMatchIn(text)->BillType.EMI
                    Regex("(?i)\\b(?:insurance|premium)\\b").containsMatchIn(text)->BillType.INSURANCE
                    Regex("(?i)\\b(?:electricity|water|gas|broadband|postpaid)\\b").containsMatchIn(text)->BillType.UTILITY
                    else->BillType.OTHER
                }
                bills+=BillObservation(issuer,card?:bank.orEmpty(),type,values.single(),date,receivedAt,sourceId)
                if(type==BillType.CARD&&card!=null&&bank==null)accounts+=AccountObservation(AccountIdentity(issuer,card,AccountType.CARD),ReportedValue.IDENTIFIED,null,receivedAt,sourceId)
            }
        }
        return SmsSignals(accounts,bills,unresolved)
    }
}

enum class AccountType { BANK, CARD }
enum class ReportedValue { IDENTIFIED, BALANCE, AVAILABLE_LIMIT }
data class AccountIdentity(val issuer:String,val suffix:String,val type:AccountType){
    init{require(issuer.matches(Regex("[A-Z0-9-]{2,40}"))&&suffix.matches(Regex("[0-9]{4}")))}
}
data class AccountObservation(val account:AccountIdentity,val valueType:ReportedValue,val minor:Long?,val observedAt:Long,val sourceId:String){
    init{require((if(valueType==ReportedValue.IDENTIFIED)minor==null else minor!=null&&minor>=0)&&observedAt>=0&&sourceId.isNotBlank())}
}
enum class BillType(val label:String){CARD("Credit card"),EMI("EMI"),INSURANCE("Insurance"),UTILITY("Utility"),OTHER("Bill")}
enum class BillState { OPEN, PAID, DISMISSED }
data class BillObservation(val issuer:String,val suffix:String,val type:BillType,val minor:Long,val due:LocalDate,val observedAt:Long,val sourceId:String,val state:BillState=BillState.OPEN){
    init{require(issuer.matches(Regex("[A-Z0-9-]{2,40}"))&&(suffix.isEmpty()||suffix.matches(Regex("[0-9]{4}")))&&minor>0&&observedAt>=0&&sourceId.isNotBlank())}
    // Only exact masked identity, type, date and amount can group two notices.
    // Unidentified bills remain individual, rather than erroneously combining two obligations.
    val key get()=if(suffix.isEmpty()||type!=BillType.CARD)"row:$sourceId" else "$issuer:$suffix:${type.name}:$due:$minor"
}
data class UnreadPayment(val sourceId:String,val issuer:String,val observedAt:Long,val dismissed:Boolean=false){
    init{require(sourceId.isNotBlank()&&issuer.matches(Regex("[A-Z0-9-]{2,40}"))&&observedAt>=0)}
}
data class SmsSignals(val accounts:List<AccountObservation> = emptyList(),val bills:List<BillObservation> = emptyList(),val unresolved:UnreadPayment?=null)

object SmsFinancialBook {
    fun capture(s:Snapshot,signals:List<SmsSignals>,recognizedIds:Set<String>):Snapshot{
        val accounts=(s.accountObservations+signals.flatMap{it.accounts}).groupBy{it.account to it.valueType}
            .values.mapNotNull{rows->
                val newest=rows.maxOf{it.observedAt}
                val same=rows.filter{it.observedAt==newest}
                // Never choose an arbitrary balance when equal timestamps disagree.
                same.firstOrNull()?.takeIf{same.map{r->r.minor}.distinct().size==1} ?: s.accountObservations.firstOrNull{old->old.account==rows.first().account&&old.valueType==rows.first().valueType&&old.observedAt<newest}
            }.sortedByDescending{it.observedAt}.take(500)
        val bills=s.billObservations.associateBy{it.key}.toMutableMap()
        for(b in signals.flatMap{it.bills}){
            val old=bills[b.key]
            if(old==null||old.observedAt<b.observedAt)bills[b.key]=b.copy(state=old?.state?:BillState.OPEN)
        }
        val unread=s.unreadPayments.associateBy{it.sourceId}.toMutableMap()
        val alreadyHandled=buildSet{
            s.entries.forEach{entry->entry.evidence.filter{it.source in setOf(Source.SMS,Source.NOTIFICATION)}.forEach{add(it.sourceId)}}
            s.reviews.filter{it.evidence.source in setOf(Source.SMS,Source.NOTIFICATION)}.forEach{add(it.evidence.sourceId)}
            s.dismissed.filter{it.source in setOf(Source.SMS,Source.NOTIFICATION)}.forEach{add(it.sourceId)}
        }
        for(item in signals.mapNotNull{it.unresolved}) if(item.sourceId !in unread&&item.sourceId !in alreadyHandled)unread[item.sourceId]=item
        (recognizedIds+alreadyHandled).forEach{if(unread[it]?.dismissed!=true)unread.remove(it)}
        return s.copy(accountObservations=accounts,billObservations=bills.values.sortedByDescending{it.observedAt}.take(1000),
            unreadPayments=unread.values.sortedByDescending{it.observedAt}.take(500))
    }
    fun setBillState(s:Snapshot,key:String,state:BillState)=Result(s.copy(billObservations=s.billObservations.map{if(it.key==key)it.copy(state=state)else it}),Outcome.ADDED,"Reminder updated; spending totals unchanged")
    fun dismissUnread(s:Snapshot,id:String)=Result(s.copy(unreadPayments=s.unreadPayments.map{if(it.sourceId==id)it.copy(dismissed=true)else it}),Outcome.ADDED,"Unrecognized alert dismissed")
}
