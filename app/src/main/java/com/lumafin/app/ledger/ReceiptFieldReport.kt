package com.lumafin.app.ledger

/** Opt-in, fixed vocabulary diagnostic. Never export OCR strings, money,
 * references, timestamps, merchant/card/account identities, hashes or location. */
object ReceiptFieldReport {
    fun summarize(capture:ReceiptCapture,linked:Boolean,queued:Boolean):String{
        val text=capture.text
        val conflict=text.contains(ReceiptRecognition.CONFLICT)||ReceiptRecognition.choose(listOf(text),at=capture.capturedAt).contains(ReceiptRecognition.CONFLICT)
        val draft=if(conflict)null else ReceiptParser.parse(text)
        val review=if(conflict)ReceiptRecognition.reviewFields(text,capture.capturedAt) else ReceiptRecognition.ReviewFields()
        val candidate=if(conflict)null else capture.evidence()
        val payment=if(conflict)review.payment else PaymentDetails.parse(text,TimeOrigin.UNKNOWN)
        fun flag(v:Boolean)=if(v)"present" else "missing or unresolved"
        return buildString{
            appendLine("Receipt recognition diagnostics (no payment data)")
            appendLine("Input: "+when{!capture.hasAttachment->"shared text";capture.mime=="application/pdf"->"PDF";else->"image"})
            appendLine("Conflict: "+if(conflict)"yes" else "no")
            appendLine("Retained OCR alternatives: ${review.passes}")
            appendLine("Amount: "+flag(draft?.amount?.isNotBlank()==true||review.amount.isNotBlank()))
            appendLine("Merchant: "+flag((!conflict&&ReceiptDetails.suggest(text).merchant.isNotBlank())||review.merchant.isNotBlank()))
            appendLine("Printed payment time: "+flag((!conflict&&capture.paymentAt!=null)||review.printedAt!=null))
            appendLine("Payment app: "+flag(payment.app.isNotBlank()))
            appendLine("Payment mode: "+flag(payment.mode!=PaymentMode.UNKNOWN))
            appendLine("Masked card suffix: "+flag(payment.cardSuffix.isNotBlank()))
            appendLine("Explicit reference: "+flag(if(conflict)review.reference.isNotBlank() else PaymentReference.extract(text).isNotBlank()))
            appendLine("Candidate status: "+(candidate?.status?.name?:"unresolved"))
            appendLine("Ledger: "+when{linked->"linked";queued->"in review";else->"saved receipt only"})
            append("Suggestions are not proof of payment. Compare against original locally.")
        }
    }
}
