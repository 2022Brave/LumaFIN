package com.lumafin.app.ledger

/** Select complete OCR pass, never mix competing financial fields. */
object ReceiptRecognition {
    const val CONFLICT="OCR evidence conflict; view original receipt"
    private fun grade(text:String,at:Long):Int{
        val parsed=ReceiptParser.parse(text)
        val metadata=PaymentDetails.parse(text,TimeOrigin.UNKNOWN)
        return (if(parsed.amount.isNotBlank())16 else 0)+
            (if(ReceiptParser.explicitSuccess(text))6 else 0)+
            (if(PaymentReference.extract(text).isNotBlank())5 else 0)+
            (if(ReceiptDetails.suggest(text).merchant.isNotBlank())3 else 0)+
            (if(ReceiptTimes.paymentTime(text,at)!=null)2 else 0)+
            (if(metadata.cardSuffix.isNotBlank())1 else 0)+(if(metadata.app.isNotBlank())1 else 0)
    }
    fun choose(passes:List<String>,caption:String="",at:Long=System.currentTimeMillis()):String{
        val note=caption.trim().take(2000)
        if(passes.any{it.length>12000}||caption.length>2000)return CONFLICT
        val combined=passes.ifEmpty{listOf("")}.map{p->listOf(p,note).filter{it.isNotBlank()}.distinct().joinToString("\n")}
        if(combined.any{it.length>12000})return CONFLICT
        if(combined.any{it.contains(CONFLICT)||it.contains("OCR amount conflict")||ReceiptParser.hasAmbiguousSignedAmount(it)||ReceiptParser.malformedPaymentAmount(it)||ReceiptParser.competingLabelledAmounts(it)||ReceiptParser.writtenAmountConflict(it)||PaymentReference.candidates(it).size>1})return CONFLICT
        val amounts=combined.map{ReceiptParser.parse(it).amount}.filter{it.isNotBlank()}.distinct()
        val refs=combined.map{PaymentReference.extract(it)}.filter{it.isNotBlank()}.distinct()
        val normalized=combined.map(SmsIntelligence::normalize)
        val drafts=normalized.map(SharedText::parse)
        val claimsSettlement=drafts.any{it.status==Status.SETTLED}||normalized.any(ReceiptParser::settlementHeading)
        val claimsUnsettled=normalized.any(SharedText::blocksSettlement)
        val purposes=drafts.map{it.kind}.filter{it!=Kind.UNKNOWN}.distinct()
        if(claimsSettlement&&claimsUnsettled||purposes.size>1 ||
            (amounts.isNotEmpty()&&normalized.any(SharedText::hasForeignCurrency)))return CONFLICT
        val merchants=combined.map{MerchantLearning.merchantKey(ReceiptDetails.suggest(it).merchant)}.filter{it.isNotBlank()}.distinct()
        val metadata=combined.map{PaymentDetails.parse(it,TimeOrigin.UNKNOWN)}
        val timeEvidence=combined.map{ReceiptTimes.assess(it,at)}
        if(timeEvidence.any{it.conflict})return CONFLICT
        val times=timeEvidence.mapNotNull{it.epochMillis}.distinct()
        val cards=metadata.map{it.cardSuffix}.filter{it.isNotBlank()}.distinct()
        val accounts=combined.map{PaymentDetails.accountSuffix(it)}.filter{it.isNotBlank()}.distinct()
        val cardConflict=cards.any{a->cards.any{b->!a.endsWith(b)&&!b.endsWith(a)}}
        val accountConflict=accounts.any{a->accounts.any{b->!a.endsWith(b.removePrefix("••••"))&&!b.endsWith(a.removePrefix("••••"))}}
        if(amounts.size>1||refs.size>1||merchants.size>1||times.size>1||cardConflict||accountConflict)return CONFLICT
        return combined.maxByOrNull{grade(it,at)}?:note
    }

    /** A document is not a collection of payment legs. Never create a single
     * automatic payment by joining multiple independently financial pages or
     * by letting a share caption supply missing proof of amount/settlement. */
    fun document(pages:List<String>,caption:String="",at:Long=System.currentTimeMillis()):String{
        val note=caption.trim().take(2000)
        fun conflict(reason:String)="$CONFLICT. $reason"
        if(pages.any{it.length>12000}||caption.length>2000)return conflict("Document text exceeds the recognition limit.")
        val bounded=pages
        if(bounded.any{it.contains(CONFLICT)})return conflict("OCR passes disagree about payment details.")
        val text=bounded.filter{it.isNotBlank()}.joinToString("\n")
        val withCaption=listOf(text,note).filter{it.isNotBlank()}.distinct().joinToString("\n")
        // Don't discard a later conflict via truncation; incomplete documents
        // stay in review with their encrypted original available.
        if(text.length>12000||withCaption.length>12000)return conflict("Document text exceeds the recognition limit.")
        val financial=bounded.filter{page->
            ReceiptParser.parse(page).amount.isNotBlank()||PaymentReference.extract(page).isNotBlank()||
                ReceiptParser.settlementHeading(page)||SharedText.blocksSettlement(page)
        }
        if(financial.size>1)return conflict("Several pages contain payment evidence; verify individually.")
        if(bounded.size>1&&bounded.any{it.isBlank()}&&ReceiptParser.explicitSuccess(withCaption))
            return conflict("At least one document page was unreadable; verify the original.")
        if(choose(listOf(text,withCaption),at=at).contains(CONFLICT))
            return conflict("Document and caption contain conflicting payment details.")
        if(ReceiptParser.explicitSuccess(withCaption)&&
            (!ReceiptParser.explicitSuccess(text)||ReceiptParser.parse(text).amount.isBlank()))
            return conflict("Payment success or amount was not corroborated by the original.")
        if(bounded.size>1&&ReceiptParser.explicitSuccess(withCaption)&&
            financial.none{ReceiptParser.explicitSuccess(it)&&ReceiptParser.parse(it).amount.isNotBlank()})
            return conflict("Payment amount and success were not found together on one page.")
        if(note.isNotBlank()&&ReceiptParser.explicitSuccess(withCaption)){
            val originalMetadata=PaymentDetails.parse(text,TimeOrigin.UNKNOWN)
            val captionMetadata=PaymentDetails.parse(withCaption,TimeOrigin.UNKNOWN)
            val originalKind=SharedText.parse(SmsIntelligence.normalize(text)).kind
            val combinedKind=SharedText.parse(SmsIntelligence.normalize(withCaption)).kind
            if(PaymentReference.extract(text)!=PaymentReference.extract(withCaption)||
                ReceiptDetails.suggest(text)!=ReceiptDetails.suggest(withCaption)||
                ReceiptTimes.paymentTime(text,at)!=ReceiptTimes.paymentTime(withCaption,at)||
                originalKind!=combinedKind||originalMetadata!=captionMetadata||
                PaymentDetails.accountSuffix(text)!=PaymentDetails.accountSuffix(withCaption))
                return conflict("Caption changes financial identity or metadata; verify manually.")
        }
        // Cross-page/attached caption fields stay out of automatic settlement
        // unless a single complete original page carries its financial proof.
        return withCaption
    }

    /** Describes evidence completeness, not an invented ML Kit probability. */
    fun quality(text:String,capturedAt:Long):String=when{
        text.contains(CONFLICT)||choose(listOf(text),at=capturedAt).contains(CONFLICT)->"Conflicting payment evidence · check original"
        ReceiptParser.parse(text).amount.isBlank()->"Amount not established"
        !ReceiptParser.explicitSuccess(text)->"Amount read · payment not confirmed"
        else->"Amount and payment status read · check source"
    }
}
