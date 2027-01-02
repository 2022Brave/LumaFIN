package com.lumafin.app.ledger

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.math.BigDecimal
import java.util.Locale

data class ReceiptHints(val merchant: String = "", val date: String = "", val category: String = "Other",
                        val fuelLitres: String = "")
/** High-confidence suggestions only. All fields remain visibly editable and are never posted automatically. */
object ReceiptDetails {
    private val merchantLabel = Regex("(?i)^\\s*(?:merchant|seller|vendor|store name|outlet|station name|paid to|payee|merchant name|beneficiary name|recipient name)\\s*[:=]\\s*(.{2,100})$")
    fun explicitMerchant(text:String):Boolean =
        Regex("""(?im)^\s*(?:merchant(?: name)?|seller|vendor|store name|outlet|station name)\s*[:=]\s*\S""").containsMatchIn(text)
    private val explicitMerchantValue=Regex("""(?im)\b(?:merchant(?: name)?|seller|vendor|store name|outlet|station name)[ \t]*[:=][ \t]*([^;\r\n]{2,100}?)(?=[ \t]+(?:merchant(?: name)?|seller|vendor|store name|outlet|station name)[ \t]*[:=]|[ \t]+(?:on|dated|ref(?:erence)?|UPI|VPA|avl|available)\b|[;\r\n]|$)""")
    internal fun conflictingMerchants(raw:String):Boolean {
        val values=explicitMerchantValue.findAll(SmsIntelligence.normalize(raw))
            .map{MerchantLearning.merchantKey(it.groupValues[1].trim())}
            .filter{it.isNotBlank()}.distinct().take(2).toList()
        return values.size>1
    }
    private val dateLabel = Regex("(?i)^\\s*(?:invoice date|transaction date|payment date|sale date|date)\\s*[:=]?\\s*(\\d{4}-\\d{2}-\\d{2}|\\d{1,2}[/-]\\d{1,2}[/-]\\d{4})(?:\\s.*)?$")
    private val privateValue = Regex("(?i)\\b(?:otp|pin|password|account|card number|cvv)\\b|\\d{8,}|@|https?://")
    private val categoryRules = listOf(
        "Fuel" to Regex("(?i)\\b(?:petrol|diesel|unleaded|motor spirit|fuel quantity|fuel qty|fuel dispensed)\\b"),
        "Tolls" to Regex("(?i)\\b(?:toll plaza|toll fee|toll deduction)\\b"),
        "Stay" to Regex("(?i)\\b(?:hotel room|room tariff|room booking|accommodation)\\b"),
        "Food" to Regex("(?i)\\b(?:food order|restaurant bill|restaurant payment|dine.in|food and beverage)\\b"),
        "Transport" to Regex("(?i)\\b(?:cab fare|train ticket|bus ticket|ride fare)\\b"),
        "Parking" to Regex("(?i)\\b(?:parking fee|parking charge|parking receipt|parking payment|office parking|car parking)\\b")
    )
    private val volume = Regex("(?i)^\\s*(?:fuel\\s+(?:quantity|qty|dispensed)|volume|quantity|qty)\\s*[:=]?\\s*(\\d{1,5}(?:\\.\\d{1,3})?)\\s*(?:L|LTRS?|LITRES?|LITERS?)\\s*$")
    fun suggest(raw: String, today: LocalDate = LocalDate.now()): ReceiptHints {
        val text=SmsIntelligence.normalize(raw)
        val lines = text.take(12000).lines()
        // "To:" is only a recipient suggestion on the specific receipts identified by the amount-layout rule.
        val confirmedLayout = ReceiptParser.explicitSuccess(text) && ReceiptParser.parse(text).amount.isNotBlank() || ReceiptParser.explicitTransferAmounts(text).size == 1
        val recipientLabel = Regex("(?i)^\\s*to\\s*:\\s*(.{2,100})$")
        val merchants = (lines.mapIndexedNotNull { index, line ->
            val labelled=(merchantLabel.matchEntire(line) ?: if (confirmedLayout) recipientLabel.matchEntire(line) else null)?.groupValues?.get(1)?.trim()
            val continuation=lines.getOrNull(index+1)?.trim().orEmpty()
            val nextLabel=lines.getOrNull(index+2)?.trim().orEmpty()
            val boundedContinuation=confirmedLayout&&recipientLabel.matches(line)&&
                continuation.length in 2..50&&continuation.any(Char::isLetter)&&
                continuation.none(Char::isDigit)&&!privateValue.containsMatchIn(continuation)&&
                !continuation.contains(':')&&nextLabel.startsWith("UPI ID",true)
            labelled?.let{if(boundedContinuation&&it.length+continuation.length<100)"$it $continuation" else it}
                ?: if (confirmedLayout && !(PhonePeReceipt.matches(text)&&line.trim().matches(Regex("(?i)^paid to:?$"))) && line.trim().matches(Regex("(?i)^(?:to|paid to|merchant(?: name)?|seller|vendor|store name):?$"))) lines.getOrNull(index+1)?.trim() else null
        }
            .filter { it.any(Char::isLetter) && !privateValue.containsMatchIn(it) && (!PhonePeReceipt.matches(text)||!it.contains('₹')) } +
            listOf(PhonePeReceipt.merchant(text)).filter(String::isNotBlank)).distinct()
        val inr = Regex("(?i)₹|\\b(?:INR|Rs\\.?)\\b").containsMatchIn(text)
        val dates = lines.mapNotNull { line ->
            val raw = dateLabel.matchEntire(line)?.groupValues?.get(1) ?: return@mapNotNull null
            runCatching {
                if (raw.matches(Regex("\\d{4}-.*"))) LocalDate.parse(raw)
                else if (inr) LocalDate.parse(raw.replace('-', '/'), DateTimeFormatter.ofPattern("d/M/uuuu", Locale.ROOT).withResolverStyle(ResolverStyle.STRICT))
                else return@mapNotNull null
            }.getOrNull()?.takeIf { !it.isAfter(today) && it.year >= 1990 }
        }.distinct()
        val explicit = if(confirmedLayout) lines.map { it.trim().replace(Regex("^[^A-Za-z]+"), "").replace(Regex("(?i)\\s+edit$"), "").trim() }
            .mapNotNull { raw -> listOf("Food","Fuel","Tolls","Stay","Shopping","Transport","Parking","Fees","Subscriptions","Chai","Coffee","Groceries","Health").firstOrNull{it.equals(raw,true)} }.distinct() else emptyList()
        val categories = (categoryRules.filter { (_, rule) -> rule.containsMatchIn(text) }.map { it.first } + explicit).distinct()
        // A recipient name is a suggestion, not proof of economic purpose.
        // Keep PhonePe generic recipients unknown until user confirmation/learning.
        val category = categories.singleOrNull() ?: "Other"
        val volumes = if (category == "Fuel") lines.mapNotNull { volume.matchEntire(it)?.groupValues?.get(1) }
            .mapNotNull { runCatching { BigDecimal(it).stripTrailingZeros().toPlainString() }.getOrNull() }
            .filter { runCatching { millilitres(it) }.isSuccess }.distinct() else emptyList()
        return ReceiptHints(if(conflictingMerchants(text))"" else merchants.singleOrNull().orEmpty(), dates.singleOrNull()?.toString().orEmpty(), category, volumes.singleOrNull().orEmpty())
    }
    fun millilitres(litres: String): Long = BigDecimal(litres.trim()).movePointRight(3).longValueExact().also { require(it in 1L..10_000_000L) }
}

