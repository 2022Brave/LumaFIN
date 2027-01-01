package com.lumafin.app.ledger

/** Select complete OCR pass, never mix competing financial fields. */
object ReceiptRecognition {
    const val CONFLICT="OCR evidence conflict; view original receipt"
    private fun grade(text:String):Int{
        val parsed=ReceiptParser.parse(text)
        val metadata=PaymentDetails.parse(text,TimeOrigin.UNKNOWN)
        return (if(parsed.amount.isNotBlank())16 else 0)+
            (if(ReceiptParser.explicitSuccess(text))6 else 0)+
            (if(PaymentReference.extract(text).isNotBlank())5 else 0)+
            (if(ReceiptDetails.suggest(text).merchant.isNotBlank())3 else 0)+
            (if(ReceiptTimes.paymentTime(text,System.currentTimeMillis())!=null)2 else 0)+
            (if(metadata.cardSuffix.isNotBlank())1 else 0)+(if(metadata.app.isNotBlank())1 else 0)
    }
    fun choose(passes:List<String>,caption:String=""):String{
        val note=caption.trim().take(2000)
        val combined=passes.ifEmpty{listOf("")}.map{p->listOf(p.take(12000),note).filter{it.isNotBlank()}.distinct().joinToString("\n").take(12000)}
        if(combined.any{it.contains(CONFLICT)||it.contains("OCR amount conflict")||ReceiptParser.hasAmbiguousSignedAmount(it)||ReceiptParser.malformedPaymentAmount(it)||ReceiptParser.competingLabelledAmounts(it)||ReceiptParser.writtenAmountConflict(it)||PaymentReference.candidates(it).size>1})return CONFLICT
        val amounts=combined.map{ReceiptParser.parse(it).amount}.filter{it.isNotBlank()}.distinct()
        val refs=combined.map{PaymentReference.extract(it)}.filter{it.isNotBlank()}.distinct()
        val statuses=combined.map{SharedText.parse(SmsIntelligence.normalize(it)).status}.toSet()
        val merchants=combined.map{MerchantLearning.merchantKey(ReceiptDetails.suggest(it).merchant)}.filter{it.isNotBlank()}.distinct()
        val metadata=combined.map{PaymentDetails.parse(it,TimeOrigin.UNKNOWN)}
        val now=System.currentTimeMillis()
        val times=combined.mapNotNull{ReceiptTimes.paymentTime(it,now)}.distinct()
        val cards=metadata.map{it.cardSuffix}.filter{it.isNotBlank()}.distinct()
        val accounts=combined.map{PaymentDetails.accountSuffix(it)}.filter{it.isNotBlank()}.distinct()
        val cardConflict=cards.any{a->cards.any{b->!a.endsWith(b)&&!b.endsWith(a)}}
        val accountConflict=accounts.any{a->accounts.any{b->!a.endsWith(b.removePrefix("••••"))&&!b.endsWith(a.removePrefix("••••"))}}
        if(amounts.size>1||refs.size>1||merchants.size>1||times.size>1||cardConflict||accountConflict||
            Status.SETTLED in statuses&&Status.FAILED in statuses)return CONFLICT
        return combined.maxByOrNull{grade(it)}?:note
    }
}
