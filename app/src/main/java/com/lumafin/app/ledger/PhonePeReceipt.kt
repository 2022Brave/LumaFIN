package com.lumafin.app.ledger

/** Receipt-specific field roles; an app transaction ID is not a UPI reference.
 * No amount is inferred from an unmarked number, account number or VPA. */
internal object PhonePeReceipt {
    private val identity=Regex("""(?i)\bPhone\s*Pe[ \t]+(?:transaction|txn)[ \t]+ID\b""")
    private val paid=Regex("""(?i)^paid[ \t]+to[ \t]*:?\s*$""")
    private val debit=Regex("""(?i)^debited[ \t]+from[ \t]*:?\s*$""")
    private val boundary=Regex("""(?i)^(?:banking name|payment details|transfer details|phone\s*pe (?:transaction|txn) id|upi ref|debited from|paid to|powered by|contact|share receipt)(?:\b|:)""")
    private val currency=Regex("""(?i)(?:₹|\bINR\b|\bRs\.?)\s*$""")
    private val markerAmount=Regex("""(?i)(?:₹|\bINR\b|\bRs\.?)\s*[0-9][0-9,.]*\s*$|[0-9][0-9,.]*\s*(?:₹|\bINR\b|\bRs\.?)$""")
    fun matches(text:String):Boolean {
        val lines=text.lines().map(String::trim)
        return identity.containsMatchIn(text)&&lines.any(paid::matches)&&lines.any(debit::matches)
    }
    /** Exact benign metadata only, not arbitrary negations or payment status. */
    fun statusText(text:String):String {
        if(!identity.containsMatchIn(text))return text
        return text.replace(Regex("""(?im)^[ \t]*Banking Name[ \t]*:?[ \t]*(?:\r?\n[ \t]*)?Not Received[ \t]*$"""),"Banking Name: unavailable")
    }
    private fun section(text:String,label:Regex):List<String>{
        val lines=text.lines().map(String::trim).filter(String::isNotBlank)
        val starts=lines.indices.filter{label.matches(lines[it])}
        if(starts.size!=1)return emptyList()
        return lines.drop(starts.single()+1).takeWhile{!boundary.containsMatchIn(it)}.take(6)
    }
    fun amounts(text:String):List<String>{
        if(!matches(text))return emptyList()
        return listOf(paid,debit).flatMap{label->
            val block=section(text,label).joinToString("\n")
            SharedText.receiptCurrencyCandidates(block)
        }.distinct()
    }
    fun merchant(text:String):String{
        if(!matches(text))return ""
        val first=section(text,paid).firstOrNull().orEmpty()
        val name=first.replace(markerAmount,"").trim()
        return name.takeIf{it.length in 2..100&&it.any(Char::isLetter)&&!currency.containsMatchIn(it)&&
            !Regex("""(?i)@|https?://|\d{6,}|\b(?:otp|pin|account|card number|not received|payment|transaction)\b""").containsMatchIn(it)&&
            !Regex("""[₹:=]""").containsMatchIn(it)}.orEmpty()
    }
    fun headerTimestamp(text:String):List<String>{
        if(!matches(text))return emptyList()
        val lines=text.lines().map(String::trim).filter(String::isNotBlank)
        return lines.mapIndexedNotNull{i,line->
            if(!line.equals("Transaction Successful",true))return@mapIndexedNotNull null
            lines.getOrNull(i+1)
        }
    }
}
