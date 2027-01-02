package com.lumafin.app.ledger

import java.security.MessageDigest

/** Receipt text is evidence, not a bank-confirmed settlement. Prefer explicitly
 * labelled totals, never subtotal, change, balance, tax or amount due. */
object ReceiptParser {
    private val amountPattern = Regex("(?:₹|INR|Rs\\.?|रु\\.?|रुपये)?\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)\\s*(?:₹|INR|Rs\\.?|रु\\.?|रुपये)?\\s*$", RegexOption.IGNORE_CASE)
    private val paid = Regex("(?i)^\\s*(?:total paid|amount paid|paid amount|payment amount|transaction amount|grand total)\\s*[:=]?\\s*")
    private val total = Regex("(?i)^\\s*(?:net total|invoice total|bill total|total amount|total)\\s*[:=]?\\s*")
    private val currencyOnly=Regex("(?i)^(?:₹|INR|Rs\\.?|रु\\.?|रुपये)$")
    private val currencyStart=Regex("(?i)^(?:₹|INR|Rs\\.?|रु\\.?|रुपये)\\s*")
    private val currencyEnd=Regex("(?i)\\s*(?:₹|INR|Rs\\.?|रु\\.?|रुपये)$")
    // OCR may split an explicit amount label, currency marker and amount
    // across two or three adjacent lines. Do not search farther than that
    // or skip unrelated labels/identifiers to manufacture an amount.
    private fun labelledValue(lines:List<String>,index:Int,label:Regex):String? {
        val match=label.find(lines[index])?:return null
        val inline=lines[index].substring(match.range.last+1).trim()
        val first=inline.ifBlank{lines.getOrNull(index+1).orEmpty().trim()}
        val nextIndex=index+if(inline.isBlank())2 else 1
        return if(currencyOnly.matches(first))first+" "+lines.getOrNull(nextIndex).orEmpty().trim() else first
    }
    private fun amounts(text: String, label: Regex): List<String> {
        val lines=text.lines()
        return lines.indices.mapNotNull{index->
            val value=labelledValue(lines,index,label)?:return@mapNotNull null
            val found=amountPattern.matchEntire(SharedText.asciiDigits(value.trim()))?:return@mapNotNull null
            SharedText.normalizedAmount(found.groupValues[1])
        }.distinct()
    }
    private val successAmountLabel=Regex("""(?i)^\s*(?:amount(?: sent| debited| transferred)?|sent amount)\s*[:=]?\s*""")
    private val successHeadingLabel=Regex("""(?i)^\s*(?:payment successful(?:ly)?|paid successfully|transaction successful(?:ly)?|payment completed|transaction completed|payment done successfully)\s*[:=]?\s*""")
    private val signedValue=Regex("""^\s*(?:[-−–—+]|\()\s*(?:(?:₹|INR|Rs\.?|रु\.?|रुपये)\s*)?[0-9]""",RegexOption.IGNORE_CASE)
    internal fun hasAmbiguousSignedAmount(raw:String):Boolean{
        val text=SmsIntelligence.normalize(raw)
        if(SharedText.hasAmbiguousSign(text))return true
        val lines=text.lines()
        return lines.indices.any{i->
            listOf(paid,total,successAmountLabel,successHeadingLabel).any check@{label->
                val value=labelledValue(lines,i,label)?:return@check false
                signedValue.containsMatchIn(value)||signedValue.containsMatchIn(value.replaceFirst(currencyStart,""))||
                    SharedText.hasAmbiguousSign(value)
            }
        }
    }
    internal fun malformedPaymentAmount(raw:String):Boolean{
        val text=SmsIntelligence.normalize(raw)
        if(SharedText.malformedCurrencyAmount(text))return true
        val lines=text.lines()
        return lines.indices.any{i->
            listOf(paid,total,successAmountLabel,successHeadingLabel).any check@{label->
                val value=labelledValue(lines,i,label)?:return@check false
                val numeric=value.replaceFirst(currencyStart,"").replace(currencyEnd,"").trim()
                // Reject malformed grouping, zero and excess precision even
                // if a different label offers a plausible positive amount.
                numeric.matches(Regex("[0-9][0-9,.]*"))&&SharedText.normalizedAmount(numeric)==null
            }
        }
    }
    private val incidentalAmount=Regex("""(?i)\b(?:balance|limit|due|statement|subtotal|cashback|offer|refund|tax|discount)\b""")
    private data class AmountEvidence(val candidates:List<String>,val corroborated:Boolean)
    private fun labelledAmounts(text:String,success:Boolean):AmountEvidence{
        val actual=amounts(text,paid)+explicitTransferAmounts(text)+PhonePeReceipt.amounts(text)
        val totals=amounts(text,total)
        val labelled=if(success)amounts(text,successAmountLabel)else emptyList()
        // An inline success amount is evidence, not grounds for ignoring a
        // different explicitly labelled payment amount on the same receipt.
        val inline=if(success)successWithAmount.findAll(text).mapNotNull{match->
            SharedText.parse(match.value).amount.takeIf{it.isNotBlank()}
        }.toList()else emptyList()
        return AmountEvidence((actual+labelled+inline).distinct().ifEmpty{totals},
            actual.isNotEmpty()||totals.isNotEmpty()||labelled.isNotEmpty())
    }
    internal fun writtenAmountConflict(raw:String):Boolean{
        val text=SmsIntelligence.normalize(raw)
        val words=ReceiptWords.declarations(text)
        if(words.isEmpty())return false
        if(words.any{it==null}||words.distinct().size!=1)return true
        val lines=text.lines().map{it.trim()}.filter{it.isNotBlank()}
        val adjacent=lines.mapIndexedNotNull{i,line->
            if(!line.startsWith("Rupees ",true)||!line.trimEnd('.','!').endsWith(" only",true))return@mapIndexedNotNull null
            val numeric=lines.getOrNull(i-1)?.replace(Regex("[✅✔✓]"),"")?.trim().orEmpty()
            amountPattern.matchEntire(SharedText.asciiDigits(numeric))?.groupValues?.get(1)?.let(SharedText::normalizedAmount)
        }
        val numeric=(labelledAmounts(text,explicitSuccess(text)).candidates+adjacent+
            SharedText.parse(text).amount.takeIf{it.isNotBlank()}.orEmpty()).filter{it.isNotBlank()}.distinct()
        return numeric.any{runCatching{SharedText.minor(it,"INR")}.getOrNull()!=words.first()}
    }
    internal fun competingLabelledAmounts(raw:String):Boolean{
        val text=SmsIntelligence.normalize(raw)
        return labelledAmounts(text,explicitSuccess(text)).candidates.size>1 ||
            (PhonePeReceipt.matches(text)&&SharedText.receiptCurrencyCandidates(text).size>1)
    }
    fun parse(raw: String): Draft {
        val text=SmsIntelligence.normalize(raw)
        val general = SharedText.parse(PhonePeReceipt.statusText(text))
        val success=explicitSuccess(text)
        val fields=labelledAmounts(text,success)
        val incidental=incidentalAmount.containsMatchIn(text)
        val candidates=fields.candidates.ifEmpty{
            if(success&&!incidental)listOfNotNull(general.amount.takeIf{it.isNotBlank()})else emptyList()
        }
        // Without labelled corroboration keep the previous conservative
        // single-amount/no-promotion rule for success-screen amounts.
        val ambiguousInline=!fields.corroborated&&(incidental||general.amount.isBlank())
        val amount=if(SharedText.hasForeignCurrency(text)||hasAmbiguousSignedAmount(text)||malformedPaymentAmount(text)||writtenAmountConflict(text)||competingLabelledAmounts(text)||ambiguousInline)""else candidates.singleOrNull().orEmpty()
        return Draft(amount,"INR",general.kind,Status.PENDING)
    }
    private val successLine=Regex("""(?im)^\s*(?:paid successfully|payment successful(?:ly)?|money sent successfully|sent successfully|payment completed|transaction successful(?:ly)?|transaction completed|payment done successfully|transaction completed successfully|money sent\s*[✅✔✓])(?:[ \t]+[✅✔✓])?(?:[ \t]+share(?:[ \t]+help)?)?[ \t]*$""")
    // A complete INR amount and explicit success on the same line. Never infer
    // payment from generic "paid", an invoice total, or status-bar numbers.
    private val successWithAmount=Regex("""(?im)^[ \t]*(?:(?:payment successful(?:ly)?|paid successfully|transaction successful(?:ly)?|payment completed|transaction completed|payment done successfully)[ \t]*[:–-]?[ \t]*(?:₹|INR|Rs\.?)\s*[0-9][0-9,]*(?:\.[0-9]{1,2})?|(?:₹|INR|Rs\.?)\s*[0-9][0-9,]*(?:\.[0-9]{1,2})?[ \t]+paid successfully)[ \t]*[✅✔✓]?[ \t]*$""")
    internal fun settlementHeading(raw:String):Boolean {
        val text=SmsIntelligence.normalize(raw)
        return successLine.containsMatchIn(text)||successWithAmount.containsMatchIn(text)
    }
    internal fun blocksSettlement(text:String)=SharedText.blocksSettlement(PhonePeReceipt.statusText(text))
    fun explicitSuccess(raw: String): Boolean {
        val text=SmsIntelligence.normalize(raw)
        return settlementHeading(text) && !blocksSettlement(text)
    }
    fun successfulMerchant(text: String): Boolean = explicitSuccess(text) &&
        !Regex("(?i)\\b(?:money transfer|own.account|self transfer|credit card bill|repayment|recharge|cash withdrawal|refund|payment received|received from|credited to|collect request)\\b").containsMatchIn(SmsIntelligence.normalize(text))
    // Some UPI receipts put a standalone number between a success heading and
    // a line that explicitly spells the amount in rupees. Do not guess from an
    // arbitrary number, transaction ID, account suffix, or an unrelated app.
    internal fun explicitTransferAmounts(raw: String): List<String> {
        val text=SmsIntelligence.normalize(raw)
        val lines = text.take(12000).lines().map { it.trim() }.filter { it.isNotBlank() }
        val heading = Regex("(?i)^(?:money sent successfully|payment successful(?:ly)?|paid successfully|sent successfully|transaction successful(?:ly)?|payment done successfully|transaction completed successfully)$")
        val rupees = Regex("(?i)^rupees\\s+[a-z][a-z\\s-]{1,90}\\s+only[.!]?$")
        if (Regex("(?i)\\b(?:failed|unsuccessful|declined|reversed|pending|processing|cancelled|canceled|not (?:paid|successful|completed)|amount due|otp)\\b").containsMatchIn(text)) return emptyList()
        return lines.mapIndexedNotNull { index, line ->
            if (!heading.matches(line)) return@mapIndexedNotNull null
            val next = index + if (lines.getOrNull(index + 1)?.equals("Amount", true) == true) 2 else 1
            val numberLine = lines.getOrNull(next)?.replace(Regex("[✅✔✓]"),"")?.trim() ?: return@mapIndexedNotNull null
            // Some narrow Paytm OCR layouts put the INR glyph on its own line.
            // This is not a repair of a misread digit: require explicit currency
            // and exact numerical agreement with the adjacent written amount.
            val wrapped=numberLine.matches(Regex("(?i)₹|INR|Rs\\.?"))
            val numeric=if(wrapped)numberLine+" "+lines.getOrNull(next+1).orEmpty() else numberLine
            val writtenIndex=next+if(wrapped)2 else 1
            if (!rupees.matches(lines.getOrNull(writtenIndex).orEmpty())) return@mapIndexedNotNull null
            val amount = amountPattern.matchEntire(SharedText.asciiDigits(numeric))?.groupValues?.get(1) ?: return@mapIndexedNotNull null
            val normalized=SharedText.normalizedAmount(amount) ?: return@mapIndexedNotNull null
            val written=ReceiptWords.declarations(lines[writtenIndex]).singleOrNull()
            normalized.takeIf{written!=null&&runCatching{SharedText.minor(it,"INR")}.getOrNull()==written}
        }.distinct()
    }
    fun fingerprint(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

