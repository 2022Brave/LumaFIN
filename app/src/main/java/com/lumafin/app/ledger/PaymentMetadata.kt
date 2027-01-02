package com.lumafin.app.ledger

enum class PaymentMode(val label:String) { UNKNOWN(""), UPI("UPI"), CREDIT_CARD("Credit card"), DEBIT_CARD("Debit card"), CARD("Card"), CASH("Cash"), WALLET("Wallet"), NET_BANKING("Net banking") }
enum class TimeOrigin(val label:String) { UNKNOWN("Time source unknown"), PAYMENT("Payment time printed"), SMS("SMS received"), NOTIFICATION("Notification posted"), SHARED("Receipt shared"), MANUAL("Manually entered") }
data class PaymentMetadata(
    val app:String="", val mode:PaymentMode=PaymentMode.UNKNOWN, val card:String="", val cardSuffix:String="",
    val timeOrigin:TimeOrigin=TimeOrigin.UNKNOWN, val outgoing:Boolean=false
) {
    init { require(app.length<=80 && card.length<=80 && (cardSuffix.isEmpty() || cardSuffix.matches(Regex("[0-9]{2,4}")))) }
    fun description():String = listOf(app,mode.label,card,cardSuffix.takeIf{it.isNotBlank()}?.let{"•••• $it"}.orEmpty()).filter{it.isNotBlank()}.distinct().joinToString(" · ")
    fun merge(other:PaymentMetadata):PaymentMetadata = copy(
        app=app.ifBlank{other.app}, mode=if(mode==PaymentMode.UNKNOWN)other.mode else mode,
        card=card.ifBlank{other.card},cardSuffix=if(other.cardSuffix.length>cardSuffix.length && other.cardSuffix.endsWith(cardSuffix))other.cardSuffix else cardSuffix,
        timeOrigin=if(other.timeOrigin==TimeOrigin.PAYMENT && timeOrigin!=TimeOrigin.MANUAL)TimeOrigin.PAYMENT
            else if(timeOrigin==TimeOrigin.UNKNOWN)other.timeOrigin else timeOrigin,
        outgoing=outgoing||other.outgoing)
}
object PaymentDetails {
    /** A generic card label may be refined to credit/debit; different
     * explicit payment modes are not equivalent evidence. */
    internal fun compatibleModes(a:PaymentMode,b:PaymentMode):Boolean =
        a==b||a==PaymentMode.UNKNOWN||b==PaymentMode.UNKNOWN||
            (a==PaymentMode.CARD&&b in setOf(PaymentMode.CREDIT_CARD,PaymentMode.DEBIT_CARD))||
            (b==PaymentMode.CARD&&a in setOf(PaymentMode.CREDIT_CARD,PaymentMode.DEBIT_CARD))
    val knownPaymentApps = mapOf("net.one97.paytm" to "Paytm","com.phonepe.app" to "PhonePe","com.google.android.apps.nbu.paisa.user" to "Google Pay","in.org.npci.upiapp" to "BHIM","com.cred.club" to "CRED")
    private val cardSuffix = Regex("""(?i)\bcard\s*\(?\s*(?:(?:ending(?:\s+(?:in|with))?|last\s*(?:four|4)\s*digits)\s*[:–-]?\s*[xX*•●]*\s*|(?:no\.?|number)?\s*[:–-]?\s*[xX*•●]{1,12}\s*)([0-9]{2,4})(?![0-9A-Za-z])""")
    private val cardIssuer = Regex("""(?i)\b(HDFC|ICICI|SBI|Axis|Kotak|IDFC(?: First)?|IndusInd|YES|RBL|Federal|Bank of Baroda|American Express|PNB|Punjab National Bank)\s*(?:Bank\s*)?(RuPay|Visa|Mastercard|Amex)?\s*(?:credit|debit)?\s*card\b""")
    // Account references are retained only when visibly masked or clearly labelled last digits.
    private val maskedAccount=Regex("""(?i)\b(?:a/c|acct|account)\s*\(?\s*(?:(?:ending(?:\s+(?:in|with))?|last\s*(?:four|4)\s*digits)\s*[:–-]?\s*[xX*•●]*\s*|(?:no\.?|number)?\s*[:–-]?\s*[xX*•●]{1,16}\s*)([0-9]{2,4})(?![0-9A-Za-z])""")
    private fun suffixes(pattern:Regex,text:String)=pattern.findAll(text).map{it.groupValues[1]}.distinct().toList()
    private fun consistentSuffix(values:List<String>):String? =
        values.maxByOrNull{it.length}?.takeIf{longest->values.all{longest.endsWith(it)}}
    /** Do not silently drop contradictory explicit issuer or card-kind
     * labels on a single purchase. A settlement/transfer may name two legs;
     * its caller applies the distinct account and suffix safeguards. */
    internal fun conflictingCardIdentity(text:String):Boolean {
        val issuers=cardIssuer.findAll(text).map{m->
            when(val name=m.groupValues[1].lowercase(java.util.Locale.ROOT)){
                "punjab national bank"->"pnb"
                "idfc first"->"idfc"
                else->name
            }
        }.distinct().take(2).toList()
        val credit=Regex("""(?i)\b(?:credit card|rupay credit)\b""").containsMatchIn(text)
        val debit=Regex("""(?i)\bdebit card\b""").containsMatchIn(text)
        return issuers.size>1||credit&&debit
    }
    internal fun conflictingCards(text:String):Boolean {
        val values=suffixes(cardSuffix,text)
        return values.isNotEmpty()&&consistentSuffix(values)==null
    }
    internal fun conflictingAccounts(text:String):Boolean {
        val values=suffixes(maskedAccount,text)
        return values.isNotEmpty()&&consistentSuffix(values)==null
    }
    fun accountSuffix(text:String):String=consistentSuffix(suffixes(maskedAccount,text))?.let{"••••$it"}.orEmpty()
    private val outgoing = Regex("""(?i)\b(?:debited|spent|paid|deducted|charged|(?:was|has been) used|card[^.\n]{0,24}used|money sent|sent successfully|payment successful|transaction successful|txn successful|payment completed|transaction completed|purchased)\b""")
    private val explicitOutgoingSuccess=Regex("""(?i)\byour\s+(?:UPI|wallet|card)\s+(?:payment|transaction)\b[^\n]{0,100}\b(?:to|at)\b[^\n]{0,100}\b(?:successful(?:ly)?|completed)\b""")
    private val incomingOrUncertain = Regex("""(?i)\b(?:credited|received from|payment received|money received|refund(?:ed)?|revers(?:ed|al)|self transfer|own.account|cash withdrawal|repayment|recharge|top.?up|card bill|loan|deposit|failed|pending|processing|declined|cancelled|canceled|otp|amount due|collect request|request money)\b""")
    private val appCandidates = listOf("Paytm" to Regex("""(?im)^\s*pay\s*tm\s*$|\b(?:via|using|on)\s+Paytm\b"""),
            "PhonePe" to Regex("""(?im)^\s*phone\s*pe\s*$|\b(?:via|using|on)\s+PhonePe\b|\bPhone\s*Pe[ \t]+(?:transaction|txn)[ \t]+ID\b"""),
            "Google Pay" to Regex("""(?im)^\s*(?:google pay|gpay)\s*$|\b(?:via|using|on)\s+(?:Google Pay|GPay)\b"""),
            "BHIM" to Regex("""(?im)^\s*BHIM\s*$|\b(?:via|using|on)\s+BHIM\b"""),
            "Amazon Pay" to Regex("""(?im)^\s*Amazon Pay\s*$|\b(?:via|using|on)\s+Amazon Pay\b"""),
            "CRED" to Regex("""(?im)^\s*CRED\s*$|\b(?:via|using|on)\s+CRED\b"""))
    internal fun explicitApps(text:String):List<String> =
        appCandidates.filter{it.second.containsMatchIn(text)}.map{it.first}
    private val modeCandidates=listOf(
        PaymentMode.UPI to Regex("""(?i)\bUPI\b"""),
        PaymentMode.CREDIT_CARD to Regex("""(?i)\b(?:credit card|RuPay credit)\b"""),
        PaymentMode.DEBIT_CARD to Regex("""(?i)\bdebit card\b"""),
        PaymentMode.CARD to Regex("""(?i)\b(?:visa|mastercard|rupay|card)\b"""),
        PaymentMode.CASH to Regex("""(?i)\b(?:paid in cash|cash payment|payment mode\s*:?\s*cash)\b"""),
        PaymentMode.WALLET to Regex("""(?i)\bwallet\b"""),
        PaymentMode.NET_BANKING to Regex("""(?i)\bnet.?banking\b"""))
    internal fun explicitModes(text:String):List<PaymentMode> =
        modeCandidates.filter{it.second.containsMatchIn(text)}.map{it.first}
    fun parse(text:String, origin:TimeOrigin, sourcePackage:String?=null):PaymentMetadata {
        val app=sourcePackage?.let{knownPaymentApps[it]} ?: explicitApps(text).singleOrNull().orEmpty()
        val mode=modeCandidates.firstOrNull{it.second.containsMatchIn(text)}?.first?:PaymentMode.UNKNOWN
        val card=cardIssuer.findAll(text).map{it.value.replace(Regex("\\s+")," ").trim().take(80)}.distinct().toList().singleOrNull().orEmpty()
        val suffix=consistentSuffix(suffixes(cardSuffix,text)).orEmpty()
        return PaymentMetadata(app,mode,card,suffix,origin,(outgoing.containsMatchIn(text)||explicitOutgoingSuccess.containsMatchIn(text))&&!incomingOrUncertain.containsMatchIn(text))
    }
}

