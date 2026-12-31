package com.lumafin.app.ledger

/** Corroboration only: a spelled amount is never sufficient to invent a numeric payment.
 * Strict English cardinal groups, Indian scales and optional explicitly labelled paise. */
internal object ReceiptWords {
    private val units = listOf("zero","one","two","three","four","five","six","seven","eight","nine",
        "ten","eleven","twelve","thirteen","fourteen","fifteen","sixteen","seventeen","eighteen","nineteen")
    private val tens = listOf("twenty","thirty","forty","fifty","sixty","seventy","eighty","ninety")
    private val scales = mapOf("crore" to 10_000_000L,"lakh" to 100_000L,"lac" to 100_000L,
        "million" to 1_000_000L,"thousand" to 1_000L)
    private fun belowHundred(parts:List<String>):Long? {
        if(parts.size==1) {
            val u=units.indexOf(parts[0]);if(u>=0)return u.toLong()
            val t=tens.indexOf(parts[0]);return if(t>=0)(20L+10L*t) else null
        }
        if(parts.size!=2)return null
        val t=tens.indexOf(parts[0]);val u=units.indexOf(parts[1])
        return if(t>=0&&u in 1..9)20L+10L*t+u else null
    }
    private fun group(parts:List<String>):Long? {
        if(parts.isEmpty())return null
        if(parts.getOrNull(1)!="hundred")return belowHundred(parts)
        val u=units.indexOf(parts.first());if(u !in 1..9)return null
        val tail=parts.drop(2).let{if(it.firstOrNull()=="and")it.drop(1)else it}
        if(tail.isEmpty())return if(parts.last()=="and")null else u*100L
        return belowHundred(tail)?.takeIf{it>0}?.plus(u*100L)
    }
    private fun cardinal(raw:String):Long? {
        val words=raw.trim().lowercase(java.util.Locale.ROOT).split(Regex("[\\s-]+")).filter{it.isNotEmpty()}
        if(words.isEmpty()||words.size>40)return null
        var total=0L;var previous=Long.MAX_VALUE;var start=0
        for((i,w) in words.withIndex()){
            val scale=scales[w]?:continue
            if(scale>=previous)return null
            val value=group(words.subList(start,i))?.takeIf{it>0}?:return null
            total+=value*scale;previous=scale;start=i+1
        }
        if(start==words.size)return total.takeIf{it>0}
        val suffix=words.drop(start).let{if(start>0&&it.firstOrNull()=="and")it.drop(1)else it}
        val remainder=group(suffix)?:return null
        if(remainder>=previous)return null
        return total+remainder
    }
    // Be conservative about unexpected spelling/OCR. Do not silently ignore a
    // malformed written amount if the receipt explicitly presents it as proof.
    private val line=Regex("(?i)^\\s*rupees\\s+(.{1,150})\\s+only[.!]?\\s*$")
    private val paise=Regex("(?i)^(.+?)\\s+and\\s+(.+?)\\s+paise$")
    fun declarations(text:String):List<Long?> = text.lineSequence().mapNotNull{line.matchEntire(it)?.groupValues?.get(1)}
        .map { body ->
            val decimal=paise.matchEntire(body)
            val rupees=cardinal(decimal?.groupValues?.get(1)?:body)
            val cents=if(decimal!=null)cardinal(decimal.groupValues[2])?.takeIf{it in 0..99} else 0L
            if(rupees==null||cents==null)null else (rupees*100+cents).takeIf{it>0}
        }.toList()
}
