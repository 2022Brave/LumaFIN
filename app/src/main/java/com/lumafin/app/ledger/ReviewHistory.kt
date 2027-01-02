package com.lumafin.app.ledger

import java.util.Locale

/** Read-only presentation. Decision order is the append order, not the wall
 * clock (the user can change device time). No ledger totals or matching here. */
object ReviewHistory {
    fun actionLabel(action:ReviewAction):String=when(action){
        ReviewAction.CORRECT->"Corrected details"
        ReviewAction.SORT->"Categorized"
        ReviewAction.LINK->"Selected link"
        ReviewAction.KEEP_SEPARATE->"Kept separate"
        ReviewAction.DISMISS->"Dismissed"
    }
    fun outcomeLabel(outcome:Outcome):String=when(outcome){
        Outcome.ADDED->"Recorded at decision time"
        Outcome.ATTACHED->"Linked to existing record"
        Outcome.DUPLICATE->"Duplicate; no new record"
        Outcome.REVIEW->"Returned to review; not posted"
        Outcome.DISMISSED->"Dismissed; not posted"
    }
    fun sourceLabel(source:Source):String=when(source){
        Source.SMS->"Bank or payment SMS"
        Source.NOTIFICATION->"Payment notification"
        Source.RECEIPT->"Receipt"
        Source.SHARED_TEXT->"Shared text"
        Source.MANUAL->"Manual"
        Source.STATEMENT->"Statement"
    }
    private fun searchable(e:Evidence):String=listOf(e.party,e.category,e.kind.label,e.status.name,
        e.currency,e.reference,e.account,e.payment.description(),sourceLabel(e.source)).joinToString(" ")
    /** Search both sides of the decision, never guess or alter their fields. */
    fun visible(history:List<ReviewDecision>,query:String):List<ReviewDecision>{
        val terms=query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter{it.isNotBlank()}
        return history.asReversed().filter{d->
            if(terms.isEmpty())true else {
                val fields=listOf(searchable(d.original.evidence),d.submitted?.let(::searchable).orEmpty(),
                    actionLabel(d.action),outcomeLabel(d.outcome),d.original.reason).joinToString(" ").lowercase(Locale.ROOT)
                terms.all{fields.contains(it)}
            }
        }
    }
}
