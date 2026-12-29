package com.lumafin.app.ledger

/** Only a unique, explicitly labelled 12-digit UPI reference. Never infer
 * an ID from a phone, card number, amount, OTP or arbitrary receipt digits. */
object PaymentReference {
    private val label = Regex("""(?i)\b(?:UPI\s+(?:transaction\s+(?:id|number|no)|ref(?:erence)?(?:\s+(?:id|number|no))?|RRN)|(?:RRN|UTR))\s*\.?\s*[:#=]?\s*(\d{12})(?![\dA-Za-z])""")
    private val upi = Regex("""(?i)\bUPI\b""")
    internal fun candidates(text:String):List<String> = if(!upi.containsMatchIn(text))emptyList() else label.findAll(text).map{it.groupValues[1]}.distinct().toList()
    fun extract(text: String): String {
        val ids = candidates(text)
        return ids.singleOrNull()?.let { "upi:$it" }.orEmpty()
    }
    fun isUpi(value:String) = value.matches(Regex("""upi:\d{12}""", RegexOption.IGNORE_CASE))
}
