package com.lumafin.app.ledger

/** Only a unique, explicitly labelled 12-digit UPI reference. Never infer
 * an ID from a phone, card number, amount, OTP or arbitrary receipt digits. */
object PaymentReference {
    // Accept common explicit UPI labels, including a single OCR line break.
    // Do not extract a prefix of a longer/composite identifier.
    private val label = Regex("""(?i)\b(?:UPI[ \t]+(?:(?:transaction|txn)[ \t]+(?:id|number|no\.?|ref(?:erence)?\.?(?:[ \t]+(?:id|number|no\.?))?)|ref(?:erence)?\.?(?:[ \t]+(?:id|number|no\.?))?|RRN|UTR)|RRN|UTR)\.?[ \t]*[:#=]?[ \t]*(?:\r?\n[ \t]*)?([0-9]{12})(?![0-9A-Za-z]|[.,/\-][0-9])""")
    private val upi = Regex("""(?i)\bUPI\b""")
    internal fun candidates(text:String):List<String> {
        val normalized=SmsIntelligence.normalize(text)
        return if(!upi.containsMatchIn(normalized))emptyList() else label.findAll(normalized).map{it.groupValues[1]}.distinct().toList()
    }
    fun extract(text: String): String {
        val ids = candidates(text)
        return ids.singleOrNull()?.let { "upi:$it" }.orEmpty()
    }
    fun isUpi(value:String) = value.matches(Regex("""upi:\d{12}""", RegexOption.IGNORE_CASE))
}
