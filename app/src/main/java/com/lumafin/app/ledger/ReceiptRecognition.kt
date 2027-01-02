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
        val drafts=normalized.map{SharedText.parse(PhonePeReceipt.statusText(it))}
        val claimsSettlement=drafts.any{it.status==Status.SETTLED}||normalized.any(ReceiptParser::settlementHeading)
        val claimsUnsettled=normalized.any(ReceiptParser::blocksSettlement)
        val purposes=drafts.map{it.kind}.filter{it!=Kind.UNKNOWN}.distinct()
        if(normalized.zip(drafts).any{(text,draft)->PaymentDetails.conflictingCards(text)||ReceiptDetails.conflictingMerchants(text)||
                draft.kind!=Kind.TRANSFER&&PaymentDetails.conflictingAccounts(text)})return CONFLICT
        if(claimsSettlement&&claimsUnsettled||purposes.size>1 ||
            (amounts.isNotEmpty()&&normalized.any(SharedText::hasForeignCurrency)))return CONFLICT
        val merchants=combined.map{MerchantLearning.merchantKey(ReceiptDetails.suggest(it).merchant)}.filter{it.isNotBlank()}.distinct()
        val metadata=combined.map{PaymentDetails.parse(it,TimeOrigin.UNKNOWN)}
        val apps=metadata.map{it.app}.filter{it.isNotBlank()}.distinct()
        val modes=metadata.map{it.mode}.distinct()
        if(apps.size>1||modes.any{a->modes.any{b->!PaymentDetails.compatibleModes(a,b)}})return CONFLICT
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

    // Persist bounded OCR alternatives in the existing encrypted receipt text.
    // The leading marker is sticky and prevents ALL automatic settlement.
    private const val PASS = "\n--- OCR pass (unverified) ---\n"
    private const val REVIEW_HEADER = "$CONFLICT. OCR alternatives retained for manual review."
    fun conflictText(passes:List<String>):String {
        val raw=passes.flatMap { pass ->
            if(pass.startsWith(REVIEW_HEADER)) reviewPasses(pass) else if(pass.contains(CONFLICT)) emptyList() else listOf(pass)
        }.map{it.trim()}.filter{it.isNotBlank()}.distinct()
        val result=REVIEW_HEADER+raw.joinToString(""){PASS+it}
        // Never infer agreement from a truncated subset of contradictory passes.
        return if(result.length<=12000)result else "$CONFLICT. OCR alternatives exceed review storage limit."
    }
    private fun reviewPasses(text:String):List<String> =
        if(text.startsWith(REVIEW_HEADER)) text.split(PASS).drop(1).filter{it.isNotBlank()} else emptyList()

    /** The strict selector remains unchanged; only the persisted review representation changes. */
    fun chooseForCapture(passes:List<String>,at:Long):String =
        choose(passes,at=at).let{if(it.contains(CONFLICT))conflictText(passes) else it}

    data class ReviewFields(val amount:String="",val merchant:String="",val printedAt:Long?=null,
                            val writtenAmounts:List<String> = emptyList(),val passes:Int=0,
                            val reference:String="",val payment:PaymentMetadata=PaymentMetadata())
    /** Review-only suggestions. Never feed these into ReceiptCapture.evidence or dedup.
     * Nonblank evidence must agree; unreadable passes do not erase independent suggestions. Explicit conflicts remain blank. */
    fun reviewFields(text:String,at:Long):ReviewFields {
        val passes=reviewPasses(text)
        if(passes.isEmpty())return ReviewFields()
        fun <T:Any> agreement(values:List<T?>):T?=values.filterNotNull().distinct().singleOrNull()
        val amounts=passes.map{ReceiptParser.parse(it).amount.takeIf(String::isNotBlank)}
        val merchants=passes.map{ReceiptDetails.suggest(it).merchant.takeIf(String::isNotBlank)}
        val times=passes.map{ReceiptTimes.assess(it,at).let{t->if(t.conflict)null else t.epochMillis}}
        val written=passes.flatMap{ReceiptWords.declarations(SmsIntelligence.normalize(it))}.filterNotNull().distinct()
            .map{java.math.BigDecimal.valueOf(it,2).stripTrailingZeros().toPlainString()}
        val amountConflict=passes.any{ReceiptParser.hasAmbiguousSignedAmount(it)||ReceiptParser.malformedPaymentAmount(it)||
            ReceiptParser.competingLabelledAmounts(it)||ReceiptParser.writtenAmountConflict(it)||SharedText.hasForeignCurrency(it)}
        val merchantConflict=passes.any(ReceiptDetails::conflictingMerchants)
        val timeConflict=passes.any{ReceiptTimes.assess(it,at).conflict}
        val metadata=passes.map{PaymentDetails.parse(it,TimeOrigin.UNKNOWN)}
        val reference=if(passes.any{PaymentReference.candidates(it).size>1})"" else
            agreement(passes.map{PaymentReference.extract(it).takeIf(String::isNotBlank)}).orEmpty()
        val app=agreement(passes.flatMap(PaymentDetails::explicitApps)).orEmpty()
        val modes=passes.flatMap(PaymentDetails::explicitModes).distinct()
        // A generic card observation may coexist with a more specific mode.
        // Other combinations stay blank rather than guessing the funding rail.
        val mode=modes.filter{it!=PaymentMode.CARD||modes.size==1}.singleOrNull()
            ?.takeIf{candidate->modes.all{PaymentDetails.compatibleModes(candidate,it)}}?:PaymentMode.UNKNOWN
        val cardIdentityConflict=passes.any(PaymentDetails::conflictingCardIdentity)
        val cardSuffixConflict=passes.any(PaymentDetails::conflictingCards)
        val printed=if(timeConflict)null else agreement(times)
        val payment=PaymentMetadata(app=app,mode=mode,
            card=if(cardIdentityConflict)"" else agreement(metadata.map{it.card.takeIf(String::isNotBlank)}).orEmpty(),
            cardSuffix=if(cardSuffixConflict)"" else agreement(metadata.map{it.cardSuffix.takeIf(String::isNotBlank)}).orEmpty(),
            timeOrigin=if(printed!=null)TimeOrigin.PAYMENT else TimeOrigin.UNKNOWN)
        return ReviewFields(if(amountConflict)"" else agreement(amounts).orEmpty(),
            if(merchantConflict)"" else agreement(merchants).orEmpty(),printed,written,passes.size,reference,payment)
    }

    /** A document is not a collection of payment legs. Never create a single
     * automatic payment by joining multiple independently financial pages or
     * by letting a share caption supply missing proof of amount/settlement. */
    fun document(pages:List<String>,caption:String="",at:Long=System.currentTimeMillis()):String{
        val note=caption.trim().take(2000)
        fun conflict(reason:String)="$CONFLICT. $reason"
        if(pages.any{it.length>12000}||caption.length>2000)return conflict("Document text exceeds the recognition limit.")
        val bounded=pages
        if(bounded.any{it.contains(CONFLICT)}) {
            // Only a single-image review may preserve independent alternatives.
            // Never pool competing payment evidence across PDF pages or captions.
            return if(bounded.size==1 && bounded.single().startsWith(REVIEW_HEADER)) bounded.single()
                else conflict("OCR passes disagree about payment details.")
        }
        val text=bounded.filter{it.isNotBlank()}.joinToString("\n")
        val withCaption=listOf(text,note).filter{it.isNotBlank()}.distinct().joinToString("\n")
        // Don't discard a later conflict via truncation; incomplete documents
        // stay in review with their encrypted original available.
        if(text.length>12000||withCaption.length>12000)return conflict("Document text exceeds the recognition limit.")
        val financial=bounded.filter{page->
            ReceiptParser.parse(page).amount.isNotBlank()||PaymentReference.extract(page).isNotBlank()||
                ReceiptParser.settlementHeading(page)||ReceiptParser.blocksSettlement(page)
        }
        if(financial.size>1)return conflict("Several pages contain payment evidence; verify individually.")
        if(bounded.size>1&&bounded.any{it.isBlank()}&&ReceiptParser.explicitSuccess(withCaption))
            return conflict("At least one document page was unreadable; verify the original.")
        if(choose(listOf(text,withCaption),at=at).contains(CONFLICT))
            return if(bounded.size==1)conflictText(listOf(text,withCaption)) else conflict("Document and caption contain conflicting payment details.")
        if(ReceiptParser.explicitSuccess(withCaption)&&
            (!ReceiptParser.explicitSuccess(text)||ReceiptParser.parse(text).amount.isBlank()))
            return conflictText(listOf(text))
        if(bounded.size>1&&ReceiptParser.explicitSuccess(withCaption)&&
            financial.none{ReceiptParser.explicitSuccess(it)&&ReceiptParser.parse(it).amount.isNotBlank()})
            return conflict("Payment amount and success were not found together on one page.")
        if(bounded.size>1&&ReceiptParser.explicitSuccess(withCaption)){
            val paymentPage=financial.singleOrNull()?:return conflict("A complete payment page is required.")
            // Supporting/nonfinancial pages cannot manufacture a new payment
            // identity, even if the main page contains a valid amount/status.
            if(ReceiptDetails.suggest(paymentPage)!=ReceiptDetails.suggest(text)||
                PaymentDetails.parse(paymentPage,TimeOrigin.UNKNOWN)!=PaymentDetails.parse(text,TimeOrigin.UNKNOWN)||
                ReceiptTimes.assess(paymentPage,at)!=ReceiptTimes.assess(text,at)||
                PaymentReference.extract(paymentPage)!=PaymentReference.extract(text)||
                PaymentDetails.accountSuffix(paymentPage)!=PaymentDetails.accountSuffix(text)||
                SharedText.parse(SmsIntelligence.normalize(paymentPage)).kind!=SharedText.parse(SmsIntelligence.normalize(text)).kind)
                return conflict("Another document page changes payment identity; verify the original.")
        }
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


