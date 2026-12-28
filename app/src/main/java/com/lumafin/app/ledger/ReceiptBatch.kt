package com.lumafin.app.ledger

/** Each selected document is independently checked against the canonical ledger.
 * These are counts of document outcomes, never a sum of financial amounts. */
enum class ReceiptImportOutcome { RECORDED, LINKED, DUPLICATE, REVIEW, FAILED }

data class ReceiptBatchCounts(
    val recorded:Int=0,
    val linked:Int=0,
    val duplicate:Int=0,
    val review:Int=0,
    val failed:Int=0
){
    val completed:Int get()=recorded+linked+duplicate+review+failed
    fun add(outcome:ReceiptImportOutcome):ReceiptBatchCounts=when(outcome){
        ReceiptImportOutcome.RECORDED->copy(recorded=recorded+1)
        ReceiptImportOutcome.LINKED->copy(linked=linked+1)
        ReceiptImportOutcome.DUPLICATE->copy(duplicate=duplicate+1)
        ReceiptImportOutcome.REVIEW->copy(review=review+1)
        ReceiptImportOutcome.FAILED->copy(failed=failed+1)
    }
}
