package com.lumafin.app.ledger

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Currency
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

enum class Kind(val label: String, val expense: Boolean = false) {
    PURCHASE("Purchase", true), CASH_PURCHASE("Cash purchase", true),
    TOLL("Toll deduction", true), FEE("Interest / fee", true),
    CARD_SETTLEMENT("Credit card bill payment"), TRANSFER("Own-account transfer"),
    CASH_WITHDRAWAL("ATM / cash withdrawal"), CASH_DEPOSIT("Cash deposit"),
    WALLET_TOPUP("Wallet / FASTag recharge"), LOAN_DISBURSEMENT("Loan disbursement"),
    PRINCIPAL("Loan / EMI principal"), REFUNDABLE_DEPOSIT("Refundable deposit"),
    DEPOSIT_RETURN("Deposit returned"), INCOME("Income"),
    REFUND("Merchant refund"), REIMBURSEMENT("Reimbursement"),
    UNKNOWN("Unclassified");
    val adjustment get() = this == REFUND || this == REIMBURSEMENT
}
enum class Status { PENDING, SETTLED, FAILED }
enum class Source { MANUAL, SHARED_TEXT, SMS, RECEIPT, STATEMENT, NOTIFICATION }
data class Evidence(
    val source: Source,
    // Source-native stable ID when available; unique import ID otherwise.
    val sourceId: String,
    val kind: Kind,
    val minor: Long,
    val currency: String = "INR",
    val party: String = "",
    val account: String = "",
    val epochMillis: Long,
    val status: Status = Status.SETTLED,
    // Namespace-qualified payment ID: user-verified, connector-verified or strictly labelled UPI evidence.
    val reference: String = "",
    val originalId: String? = null,
    val trip: String = "",
    val category: String = "Other",
    // Optional, user-verified volume purchased on a fuel receipt; never OBD consumption.
    val fuelPurchasedMillilitres: Long? = null,
    val payment: PaymentMetadata = PaymentMetadata(),
    val categoryOrigin: CategoryOrigin = CategoryOrigin.UNSPECIFIED
) {
    val key get() = "${source.name}:$sourceId"
    init {
        require(sourceId.isNotBlank() && minor > 0)
        require(Currency.getInstance(currency).defaultFractionDigits >= 0)
        require(reference.isBlank() || (reference.contains(':') && reference.substringBefore(':').isNotBlank() && reference.substringAfter(':').isNotBlank()))
        require(epochMillis >= 0)
        require(fuelPurchasedMillilitres == null ||
            (kind.expense && category.equals("Fuel", true) && fuelPurchasedMillilitres in 1L..10_000_000L))
    }
}
data class Entry(val id: String, val canonical: Evidence, val evidence: List<Evidence>, val revisions: List<EditRevision> = emptyList())
data class EditRevision(val before: Evidence, val after: Evidence, val editedAt: Long, val undo: Boolean = false)
data class Review(val id: String, val evidence: Evidence, val candidates: List<String>, val reason: String, val canKeepSeparate: Boolean)
enum class ReviewAction { CORRECT, SORT, LINK, KEEP_SEPARATE, DISMISS }
/** Historical observations are intentionally not live evidence: a corrected
 * reference must not become a matching alias for another transaction. */
data class ReviewDecision(
    val original:Review, val action:ReviewAction, val submitted:Evidence?,
    val targetId:String?, val verifiedConflict:Boolean, val outcome:Outcome,
    val decidedAt:Long
) {
    init {
        require(original.id.isNotBlank()&&decidedAt>=0)
        require((action in setOf(ReviewAction.CORRECT,ReviewAction.SORT))==(submitted!=null))
        require(submitted==null||submitted.key==original.evidence.key)
        require((action==ReviewAction.LINK)==(targetId!=null)&&targetId?.isNotBlank()!=false)
        require(!verifiedConflict||action==ReviewAction.CORRECT)
    }
}
data class ReviewGroup(val key:String,val reference:String?,val items:List<Review>,val recorded:List<Entry>)
data class Snapshot(val entries: List<Entry> = emptyList(), val reviews: List<Review> = emptyList(), val dismissed: List<Evidence> = emptyList(), val budgets: List<TripBudget> = emptyList(), val vehicleTrips: List<VehicleTrip> = emptyList(), val receipts: List<ReceiptCapture> = emptyList(), val carTrips: List<RecordedCarTrip> = emptyList(), val activeTrip: ActiveTrip? = null, val categoryBudgets: List<CategoryBudget> = emptyList(), val merchantPreferences: List<MerchantPreference> = emptyList(), val accountObservations: List<AccountObservation> = emptyList(), val billObservations: List<BillObservation> = emptyList(), val unreadPayments: List<UnreadPayment> = emptyList(), val reviewHistory:List<ReviewDecision> = emptyList())
enum class Outcome { ADDED, ATTACHED, DUPLICATE, REVIEW, DISMISSED }
data class Result(val snapshot: Snapshot, val outcome: Outcome, val message: String)
data class AdjustmentPurchase(val entry:Entry,val remainingMinor:Long)
data class Totals(val gross: Long, val adjustments: Long, val income: Long, val movement: Long, val count: Int) {
    val net: Long get() = gross - adjustments
}
private fun key(s: String) = s.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
// Minute-resolution bank alerts and second-resolution receipts can legitimately
// differ by seconds. A larger discrepancy between independently printed
// SETTLED times needs review; capture/notification times are not payment times.
private fun printedTimeConflict(a:Evidence,b:Evidence):Boolean =
    a.status==Status.SETTLED&&b.status==Status.SETTLED&&a.payment.timeOrigin==TimeOrigin.PAYMENT&&
        b.payment.timeOrigin==TimeOrigin.PAYMENT&&abs(a.epochMillis-b.epochMillis)>60_000L
private fun compatible(a: Evidence, b: Evidence): Boolean {
    if (a.kind != b.kind || a.minor != b.minor || a.currency != b.currency || a.originalId != b.originalId) return false
    // Never collapse two distinct explicit UPI references, even after an
    // amount/time-based review suggestion. Correct the source details first.
    if(PaymentReference.isUpi(a.reference)&&PaymentReference.isUpi(b.reference)&&
        !a.reference.equals(b.reference,true))return false
    if(PaymentReference.isUpi(a.reference)&&a.reference.equals(b.reference,true)&&
        (abs(a.epochMillis-b.epochMillis)>7*86_400_000L||printedTimeConflict(a,b)))return false
    if (a.fuelPurchasedMillilitres != null && b.fuelPurchasedMillilitres != null &&
        a.fuelPurchasedMillilitres != b.fuelPurchasedMillilitres) return false
    // Opposite legs of an explicitly classified transfer may display different accounts.
    if(a.kind==Kind.CARD_SETTLEMENT && a.payment.cardSuffix.isNotBlank() && b.payment.cardSuffix.isNotBlank() && !a.payment.cardSuffix.endsWith(b.payment.cardSuffix) && !b.payment.cardSuffix.endsWith(a.payment.cardSuffix)) return false
    if (a.kind.expense || a.kind.adjustment || a.kind == Kind.INCOME) {
        if (a.payment.cardSuffix.isNotBlank() && b.payment.cardSuffix.isNotBlank() &&
            !a.payment.cardSuffix.endsWith(b.payment.cardSuffix) && !b.payment.cardSuffix.endsWith(a.payment.cardSuffix)) return false
        if (a.account.isNotBlank() && b.account.isNotBlank() && key(a.account) != key(b.account)) return false
        if (a.party.isNotBlank() && b.party.isNotBlank() && key(a.party) != key(b.party)) {
            // An app/bank header is not a merchant; relax this only for the same explicit UPI reference.
            val matchedUpi = PaymentReference.isUpi(a.reference) && key(a.reference) == key(b.reference) && abs(a.epochMillis - b.epochMillis) <= 7 * 86_400_000L
            val genericAutomatic = (a.source != Source.MANUAL && MerchantLearning.generic(a.party)) ||
                (b.source != Source.MANUAL && MerchantLearning.generic(b.party))
            if (!matchedUpi || !genericAutomatic) return false
        }
    }
    return true
}
object Ledger {
    private fun id() = UUID.randomUUID().toString()
    private fun review(s: Snapshot, e: Evidence, candidates: List<String>, why: String, separate: Boolean): Result =
        Result(s.copy(reviews = s.reviews + Review(id(), e, candidates, why, separate)), Outcome.REVIEW, why)

    /** SMS is untrusted evidence. A previously observed provider row may have been
     * corrected or dismissed; do not reopen it on each inbox scan. */
    fun queueSms(s: Snapshot, e: Evidence): Result {
        return queueSmsBatch(s, listOf(e))
    }

    fun queueSmsBatch(s: Snapshot, rows: List<Evidence>): Result {
        require(rows.all { it.source == Source.SMS })
        return queueAlerts(s, rows)
    }

    fun queueAlerts(s: Snapshot, rows: List<Evidence>): Result {
        val seen = HashSet<String>()
        s.entries.forEach { entry -> entry.evidence.forEach { seen.add(it.key) } }
        s.reviews.forEach { seen.add(it.evidence.key) }
        s.dismissed.forEach { seen.add(it.key) }
        val added = rows.mapNotNull { e ->
            require(e.source == Source.SMS || e.source == Source.NOTIFICATION)
            if (!seen.add(e.key)) null else Review(id(), e, emptyList(),
                "Payment alert: verify type, amount, date, merchant and reference before posting", false)
        }
        return if (added.isEmpty()) Result(s, Outcome.DUPLICATE, "Already reviewed or imported")
        else Result(s.copy(reviews = s.reviews + added), Outcome.REVIEW, "${added.size} alert(s) awaiting review")
    }

    // An unknown debit can support a purchase or settlement ONLY with a shared labelled UPI reference.
    // An issuer confirmation without that reference is a review suggestion, not an automatic merge.
    private fun referenceOwners(s:Snapshot,e:Evidence):List<Entry> =
        if(e.reference.isBlank())emptyList() else s.entries.filter{entry->
            key(entry.canonical.reference)==key(e.reference)||entry.evidence.any{key(it.reference)==key(e.reference)}
        }

    // Automatic evidence may not use contradictory, same-reference alerts to
    // create a new entry. Pending -> settled is normal; failed -> settled is
    // not proof of success. A previously recorded entry is never silently edited.
    private const val referenceConflictReason="Conflicting payment alerts share a reference; verify with bank before recording"
    private fun sameReference(a:Evidence,b:Evidence):Boolean =
        PaymentReference.isUpi(a.reference) && key(a.reference)==key(b.reference) && a.key!=b.key

    private fun contradictory(a:Evidence,b:Evidence):Boolean {
        if(!sameReference(a,b))return false
        if(a.minor!=b.minor || a.currency!=b.currency || printedTimeConflict(a,b) ||
            (a.kind!=Kind.UNKNOWN && b.kind!=Kind.UNKNOWN && a.kind!=b.kind) ||
            (a.status==Status.FAILED && b.status==Status.SETTLED) ||
            (b.status==Status.FAILED && a.status==Status.SETTLED))return true
        // A shared reference is evidence, not permission to choose one of two
        // incompatible merchants/accounts/card suffixes. Preserve explicitly
        // classified own-account transfer legs with different accounts.
        if(a.kind!=Kind.UNKNOWN && a.kind==b.kind)return !compatible(a,b)
        // Two outgoing but not-yet-classified alerts can still disagree on
        // identity. Do not let a later classified alert with missing fields
        // hide that disagreement. Use purchase compatibility only as a veto,
        // not as a classification or proof of settlement.
        if(a.kind==Kind.UNKNOWN && b.kind==Kind.UNKNOWN && a.payment.outgoing && b.payment.outgoing)
            return !compatible(a.copy(kind=Kind.PURCHASE),b.copy(kind=Kind.PURCHASE))
        val known=listOf(a,b).singleOrNull{it.kind!=Kind.UNKNOWN}
        val unknown=listOf(a,b).firstOrNull{it.kind==Kind.UNKNOWN}
        return known!=null && unknown!=null && unknown.payment.outgoing &&
            (known.kind.expense||known.kind==Kind.CARD_SETTLEMENT) &&
            !compatible(known,unknown.copy(kind=known.kind))
    }

    /** A typed pending observation can support a subsequently settled event
     * only with a unique strong reference and compatible evidence. Pending
     * evidence never replaces the settled timestamp, party or category. */
    private fun reconcilePending(s:Snapshot):Snapshot {
        var next=s
        for(r in s.reviews.filter{it.evidence.status==Status.PENDING &&
            (it.reason.startsWith("Payment alert:")||it.reason.startsWith("Receipt stored"))}){
            val e=next.reviews.firstOrNull{it.id==r.id}?.evidence?:continue
            if(!PaymentReference.isUpi(e.reference))continue
            val conflict=automaticReferenceConflict(next,e)
            if(conflict!=null){next=conflict.snapshot;continue}
            val owners=referenceOwners(next,e)
            if(owners.isEmpty())continue
            val target=owners.singleOrNull()
            val a=target?.canonical
            if(target!=null && a!=null && a.status==Status.SETTLED &&
                e.kind!=Kind.UNKNOWN && !e.kind.adjustment && compatible(a,e) &&
                !contradictory(a,e) && target.evidence.none{contradictory(it,e)} &&
                next.reviews.none{it.id!=r.id && contradictory(it.evidence,e)}){
                if(target.evidence.none{it.key==e.key}){
                    next=next.copy(entries=next.entries.map{if(it.id==target.id)it.copy(evidence=it.evidence+e)else it},
                        reviews=next.reviews.filterNot{it.id==r.id})
                }
            }else if(a?.status==Status.SETTLED || owners.size>1){
                next=next.copy(reviews=next.reviews.map{if(it.id==r.id)it.copy(
                    candidates=owners.map{owner->owner.id},reason="Pending alert shares a recorded reference; verify its purpose and details",canKeepSeparate=false)else it})
            }
        }
        return next
    }

    /** Choose a real original purchase: exclude self, other currencies and
     * exhausted balances. An edited adjustment gets its own allocation back. */
    fun adjustmentPurchases(s:Snapshot,currency:String,minor:Long?=null,editingId:String?=null):List<AdjustmentPurchase> {
        val used=mutableMapOf<String,Long>()
        for(entry in s.entries){
            val e=entry.canonical
            if(entry.id!=editingId && e.kind.adjustment && e.status==Status.SETTLED && e.currency==currency && e.originalId!=null)
                used[e.originalId]=Math.addExact(used[e.originalId]?:0L,e.minor)
        }
        return s.entries.asSequence().filter{it.id!=editingId && it.canonical.kind.expense &&
            it.canonical.status==Status.SETTLED && it.canonical.currency==currency}.map{
            AdjustmentPurchase(it,it.canonical.minor-(used[it.id]?:0L))
        }.filter{it.remainingMinor>0L && (minor==null||minor<=it.remainingMinor)}
            .sortedByDescending{it.entry.canonical.epochMillis}.toList()
    }
    private fun automaticReferenceConflict(s:Snapshot,e:Evidence,peers:List<Evidence> = emptyList()):Result? {
        if(!PaymentReference.isUpi(e.reference))return null
        val owners=referenceOwners(s,e)
        val related=s.reviews.filter{key(it.evidence.reference)==key(e.reference)}
        // Quarantine the whole unresolved reference, not only contradictory
        // pairs involving the newest evidence. A third alert with omitted
        // merchant/card/account could otherwise be compatible with BOTH
        // conflicting sides and become the arbitrary winner in a batch.
        val group=(related.map{it.evidence}+peers+e).distinct()
        val groupConflict=related.any{it.reason==referenceConflictReason} ||
            group.indices.any{i->(i+1 until group.size).any{j->contradictory(group[i],group[j])}} ||
            owners.any{entry->group.any{incoming->contradictory(entry.canonical,incoming) ||
                entry.evidence.any{contradictory(it,incoming)}}}
        if(!groupConflict)return null
        // Preserve previously confirmed entries and original evidence. The
        // quarantine is sticky while any flagged review remains unresolved;
        // deliberate correction/dismissal, not another sparse alert, clears it.
        val candidates=owners.map{it.id}
        val marked=s.copy(reviews=s.reviews.map{r->
            if(r in related || r.evidence.key==e.key)r.copy(reason=referenceConflictReason,canKeepSeparate=false,candidates=candidates)else r
        })
        return if(s.reviews.any{it.evidence.key==e.key})
            Result(marked,if(marked==s)Outcome.DUPLICATE else Outcome.REVIEW,referenceConflictReason)
        else review(marked,e,candidates,referenceConflictReason,false)
    }

    private fun matchingPurchase(s:Snapshot,e:Evidence):Entry? {
        if(e.kind!=Kind.UNKNOWN || e.status!=Status.SETTLED || !e.payment.outgoing || !PaymentReference.isUpi(e.reference)) return null
        // Refuse to choose the apparently compatible owner from corrupt/legacy
        // data where more than one entry shares the same reference.
        return referenceOwners(s,e).singleOrNull()?.takeIf { entry ->
            val a=entry.canonical
            (a.kind.expense || a.kind==Kind.CARD_SETTLEMENT) && a.status==Status.SETTLED &&
                abs(a.epochMillis-e.epochMillis)<=7*86_400_000L &&
                compatible(a,e.copy(kind=a.kind))
        }
    }
    private fun settlementCandidates(s:Snapshot,e:Evidence):List<String> {
        if(e.status!=Status.SETTLED || !(e.kind==Kind.CARD_SETTLEMENT || e.kind==Kind.UNKNOWN && e.payment.outgoing)) return emptyList()
        return s.entries.filter { entry ->
            val a=entry.canonical
            a.kind==Kind.CARD_SETTLEMENT && a.status==Status.SETTLED &&
                a.minor==e.minor && a.currency==e.currency && abs(a.epochMillis-e.epochMillis)<=3*86_400_000L &&
                (a.payment.cardSuffix.isBlank() || e.payment.cardSuffix.isBlank() || a.payment.cardSuffix.endsWith(e.payment.cardSuffix) || e.payment.cardSuffix.endsWith(a.payment.cardSuffix))
        }.map { it.id }
    }
    private const val receiptMatchReason="Possible receipt match; compare the saved original with the recorded purchase"
    fun isReceiptLinkSuggestion(r:Review):Boolean = r.reason==receiptMatchReason
    /** Weak receipt similarities are suggestions only. Require an actual
     * saved receipt, explicit outgoing success, exact merchant/amount/currency,
     * no conflicting payment mode/identity and a bounded date window. Never
     * infer a purchase purely from a UPI recipient or capture timestamp. */
    private fun receiptCandidates(s:Snapshot,e:Evidence):List<String>{
        if(e.source !in setOf(Source.RECEIPT,Source.SHARED_TEXT)||e.kind!=Kind.UNKNOWN||
            e.status!=Status.SETTLED||!e.payment.outgoing||e.reference.isNotBlank()||
            !MerchantLearning.learnable(e.party)||
            s.receipts.none{it.source==e.source&&it.fingerprint==e.sourceId&&!it.ignoredForReview}||
            s.entries.any{it.evidence.any{old->old.key==e.key}}||s.dismissed.any{it.key==e.key}||
            s.reviews.count{it.evidence.key==e.key}>1||s.reviews.any{it.evidence.key==e.key&&it.evidence!=e})return emptyList()
        val candidates=s.entries.filter{entry->
            val a=entry.canonical
            val difference=e.epochMillis-a.epochMillis
            val closeInTime=if(e.payment.timeOrigin==TimeOrigin.PAYMENT){
                // Bank alerts may be delivered after payment; distinguish
                // explicitly printed timestamps from notification delivery.
                abs(difference)<=(if(a.payment.timeOrigin==TimeOrigin.PAYMENT)60_000L else 900_000L)
            }else difference in 0..7*86_400_000L // capture date is NOT payment time
            a.kind==Kind.PURCHASE&&a.status==Status.SETTLED&&
                MerchantLearning.learnable(a.party)&&key(a.party)==key(e.party)&&closeInTime&&
                PaymentDetails.compatibleModes(a.payment.mode,e.payment.mode)&&
                (a.payment.app.isBlank()||e.payment.app.isBlank()||a.payment.app.equals(e.payment.app,true))&&
                compatible(a,e.copy(kind=Kind.PURCHASE))
        }.sortedByDescending{it.canonical.epochMillis}
        // Avoid arbitrarily hiding candidates in a long ambiguous list.
        return if(candidates.size<=8)candidates.map{it.id}else emptyList()
    }

    private fun reconcileOutgoing(s:Snapshot):Snapshot {
        var next=s
        for(r in s.reviews.filter { it.evidence.kind==Kind.UNKNOWN && it.reason!=referenceConflictReason && (it.candidates.isEmpty() || it.reason.startsWith("Possible card settlement") || isReceiptLinkSuggestion(it)) }) {
            if(next.reviews.none{it.id==r.id})continue
            val conflict=automaticReferenceConflict(next,r.evidence)
            if(conflict!=null){next=conflict.snapshot;continue}
            val target=matchingPurchase(next,r.evidence)
            if(target!=null) {
                val base=next.copy(reviews=next.reviews.filterNot{it.id==r.id})
                val linked=attach(base,target,r.evidence.copy(kind=target.canonical.kind))
                if(linked.outcome==Outcome.ATTACHED) next=linked.snapshot
            } else {
                val owners=referenceOwners(next,r.evidence)
                if(PaymentReference.isUpi(r.evidence.reference)&&r.evidence.payment.outgoing&&
                    r.evidence.status==Status.SETTLED&&owners.isNotEmpty()){
                    next=next.copy(reviews=next.reviews.map{
                        if(it.id==r.id)it.copy(candidates=owners.map{owner->owner.id},reason="Reference matches but payment details conflict",canKeepSeparate=false)else it
                    })
                    continue
                }
                val receiptMatches=if(r.reason.startsWith("Receipt stored")||r.reason.startsWith("Possible card settlement")||isReceiptLinkSuggestion(r))receiptCandidates(next,r.evidence)else emptyList()
                if(receiptMatches.isNotEmpty()){
                    next=next.copy(reviews=next.reviews.map{
                        if(it.id==r.id)it.copy(candidates=receiptMatches,reason=receiptMatchReason,canKeepSeparate=false)else it
                    })
                }else {
                    val candidates=settlementCandidates(next,r.evidence)
                    if(candidates.isNotEmpty())next=next.copy(reviews=next.reviews.map {
                        if(it.id==r.id)it.copy(candidates=candidates,reason="Possible card settlement; verify whether this is the same payment",canKeepSeparate=false)else it
                    })else if(isReceiptLinkSuggestion(r))next=next.copy(reviews=next.reviews.map{
                        if(it.id==r.id)it.copy(candidates=emptyList(),reason="Receipt stored; verify payment purpose and status",canKeepSeparate=false)else it
                    })
                }
            }
        }
        return reconcilePending(next)
    }
    fun readyToSort(r:Review):Boolean =
        r.evidence.kind==Kind.UNKNOWN && r.evidence.status==Status.SETTLED && r.evidence.payment.outgoing &&
        r.candidates.isEmpty() && !r.canKeepSeparate &&
        (r.reason.startsWith("Receipt stored") || r.reason.startsWith("Payment alert:"))
    fun sortReview(s:Snapshot,reviewId:String,category:String,rememberMerchant:Boolean=false):Result {
        val r=s.reviews.find{it.id==reviewId} ?: return Result(s,Outcome.DUPLICATE,"Already sorted")
        require(readyToSort(r) && (category in quickCategories || MerchantLearning.suggest(s,r.evidence)?.category==category))
        val original=r.evidence
        val e=ActiveTrips.tag(s,original.copy(kind=Kind.PURCHASE,category=category,categoryOrigin=CategoryOrigin.USER),
            original.source in setOf(Source.SMS,Source.NOTIFICATION) || original.payment.timeOrigin==TimeOrigin.PAYMENT)
        val next=ingest(s.copy(reviews=s.reviews.filterNot{it.id==reviewId}),e)
        val reconciled=reconcileOutgoing(next.snapshot)
        val resolved=reconciled.entries.any{entry->entry.evidence.any{it.key==original.key}}
        val remembered=if(rememberMerchant&&resolved&&MerchantLearning.learnable(original.party)&&category in quickCategories)
            MerchantLearning.setPreference(reconciled,original.party,original.currency,category).snapshot else reconciled
        return recordReviewDecision(s,r,next.copy(snapshot=remembered),ReviewAction.SORT,submitted=e)
    }
    val quickCategories=listOf("Chai","Coffee","Parking","Food","Fuel","Transport","Shopping","Personal","Miscellaneous","Groceries","Health","Tolls","Stay","Subscriptions","Fees")
    fun sortEntry(s:Snapshot,entryId:String,category:String,rememberMerchant:Boolean=false):Result {
        val entry=s.entries.find{it.id==entryId} ?: return Result(s,Outcome.DUPLICATE,"Already sorted")
        require(entry.canonical.kind.expense && entry.canonical.status==Status.SETTLED && entry.canonical.category=="Other" && (category in quickCategories || MerchantLearning.suggest(s,entry.canonical)?.category==category) && category!="Other")
        val result=edit(s,entryId,entry.canonical,entry.canonical.copy(category=category,categoryOrigin=CategoryOrigin.USER))
        return if(rememberMerchant&&MerchantLearning.learnable(entry.canonical.party)&&category in quickCategories)
            result.copy(snapshot=MerchantLearning.setPreference(result.snapshot,entry.canonical.party,entry.canonical.currency,category).snapshot) else result
    }

    fun needsSorting(e:Evidence)=e.kind.expense&&e.status==Status.SETTLED&&e.category=="Other"&&e.categoryOrigin!=CategoryOrigin.USER
    fun autoCategoryCount(s:Snapshot)=MerchantLearning.bulkUncategorized(s).size
    fun categorizeExisting(s:Snapshot):Result {
        val updates=MerchantLearning.bulkUncategorized(s)
        val entries=s.entries.map{entry->updates[entry.id]?.let{entry.copy(canonical=it)}?:entry}
        val count=updates.size
        return Result(s.copy(entries=entries),if(count>0)Outcome.ADDED else Outcome.DUPLICATE,"$count purchases categorized; financial totals unchanged")
    }

    /** Legacy OCR hazards are displayed for manual review, never rewritten.
     * A subsequent explicit amount correction agreeing with the written amount clears the flag. */
    fun suspectReceiptEntries(s:Snapshot):List<Entry> {
        val captures=s.receipts.associateBy{"${it.source.name}:${it.fingerprint}"}
        return s.entries.filter{entry->
            entry.canonical.currency=="INR"&&entry.evidence.any{event->
                val capture=captures[event.key]?:return@any false
                val words=ReceiptWords.declarations(SmsIntelligence.normalize(capture.text)).distinct()
                val stated=words.singleOrNull()
                stated!=null&&stated!=entry.canonical.minor
            }
        }
    }

    fun unresolvedReceipts(s:Snapshot):List<ReceiptCapture> {
        val handled=(s.entries.flatMap{it.evidence}+s.reviews.map{it.evidence}+s.dismissed).map{it.key}.toHashSet()
        return s.receipts.filter{!it.ignoredForReview&&"${it.source.name}:${it.fingerprint}" !in handled}
    }
    fun setReceiptIgnored(s:Snapshot,fingerprint:String,ignored:Boolean):Result {
        val receipt=s.receipts.firstOrNull{it.fingerprint==fingerprint}?:return Result(s,Outcome.DUPLICATE,"Receipt unavailable")
        val handled=s.entries.any{entry->entry.evidence.any{it.source==receipt.source&&it.sourceId==fingerprint}}||
            s.reviews.any{it.evidence.source==receipt.source&&it.evidence.sourceId==fingerprint}||
            s.dismissed.any{it.source==receipt.source&&it.sourceId==fingerprint}
        if(handled)return Result(s,Outcome.DUPLICATE,"Receipt already linked or reviewed")
        return Result(s.copy(receipts=s.receipts.map{if(it.fingerprint==fingerprint)it.copy(ignoredForReview=ignored)else it}),Outcome.ADDED,
            if(ignored)"Receipt kept; removed from review and reminders" else "Receipt returned to review")
    }
    /** An OCR retry can enrich an unresolved review, never erase a conflict or post
     * a transaction from review-only alternatives. Keep the existing original/time. */
    fun retainReceiptRetry(s:Snapshot,capture:ReceiptCapture):Result {
        val old=unresolvedReceipts(s).firstOrNull{it.fingerprint==capture.fingerprint&&it.source==capture.source}
            ?:return Result(s,Outcome.DUPLICATE,"Receipt already linked or reviewed")
        if(!old.text.contains(ReceiptRecognition.CONFLICT)&&!capture.text.contains(ReceiptRecognition.CONFLICT))
            return captureReceipt(s,capture)
        // Existing detailed evidence is authoritative until a deliberate correction.
        val previous=ReceiptRecognition.reviewFields(old.text,old.capturedAt)
        // Only enrich a previously unreadable amount, never replace detailed
        // conflicting alternatives or an already established amount.
        if(previous.passes>0&&(previous.amount.isNotBlank()||previous.writtenAmounts.isNotEmpty()))
            return Result(s,Outcome.REVIEW,"Existing conflicting OCR evidence retained")
        val text=ReceiptRecognition.conflictText(listOf(old.text,capture.text))
        if(ReceiptRecognition.reviewFields(text,old.capturedAt).passes==0)
            return Result(s,Outcome.REVIEW,"Original retained; verify manually")
        val updated=old.copy(text=text)
        return Result(s.copy(receipts=s.receipts.map{if(it==old)updated else it}),Outcome.REVIEW,"OCR alternatives saved; verify original")
    }

    /** Capture first; uncertain amounts remain in the receipt log instead of inventing zero-rupee entries. */
    fun captureReceipt(s: Snapshot, capture: ReceiptCapture): Result {
        val old=s.receipts.firstOrNull{it.fingerprint==capture.fingerprint}
        if(old!=null){
            if(old.ignoredForReview)return Result(s,Outcome.DUPLICATE,"Receipt is saved outside review; restore it first")
            val alreadyResolved=s.entries.any{entry->entry.evidence.any{it.key=="${old.source.name}:${old.fingerprint}"}} ||
                s.dismissed.any{it.source==old.source&&it.sourceId==old.fingerprint} ||
                s.reviews.any{it.evidence.source==old.source&&it.evidence.sourceId==old.fingerprint}
            if(alreadyResolved || capture.evidence()==null)
                return Result(s, Outcome.DUPLICATE, "Receipt already saved")
            // A previous multi-pass/document conflict is not cleared by
            // a later OCR attempt. Only a deliberate manual correction can
            // resolve contradictory original evidence.
            if(old.text.contains(ReceiptRecognition.CONFLICT))
                return Result(s,Outcome.REVIEW,"Receipt evidence conflict; verify the original manually")
            // Re-import of the exact encrypted image with newly readable text.
            val freshTime=capture.paymentAt ?: ReceiptTimes.paymentTime(capture.text,old.capturedAt)
            if(old.paymentAt!=null&&freshTime!=null&&old.paymentAt!=freshTime)
                return Result(s,Outcome.REVIEW,"Receipt timestamp conflict; verify the original manually")
            val refreshed=old.copy(text=capture.text,paymentAt=old.paymentAt ?: freshTime)
            return captureReceipt(s.copy(receipts=s.receipts.filterNot{it.fingerprint==old.fingerprint}),refreshed)
        }
        val saved = s.copy(receipts = s.receipts + capture)
        if(s.entries.any { it.evidence.any { ev -> ev.source==capture.source && ev.sourceId==capture.fingerprint } } ||
            s.reviews.any { it.evidence.source==capture.source && it.evidence.sourceId==capture.fingerprint } ||
            s.dismissed.any { it.source==capture.source && it.sourceId==capture.fingerprint })
            return Result(saved,Outcome.ATTACHED,"Original receipt saved with existing log")
        val event = capture.evidence() ?: return Result(saved, Outcome.REVIEW, "Receipt saved; amount unreadable")
        automaticReferenceConflict(saved,event)?.let{return it}
        matchingPurchase(saved,event)?.let { return attach(saved,it,event.copy(kind=it.canonical.kind)) }
        if (event.kind == Kind.UNKNOWN || event.status != Status.SETTLED || event.kind.adjustment)
            return review(saved, event, emptyList(), "Receipt stored; verify payment purpose and status", false).let{it.copy(snapshot=reconcileOutgoing(it.snapshot))}
        val posted=ingest(saved, ActiveTrips.tag(saved, MerchantLearning.applyIncoming(saved,event), capture.paymentAt != null))
        return posted.copy(snapshot=reconcileOutgoing(posted.snapshot))
    }

    private fun consistentRescan(old:Evidence,fresh:Evidence):Boolean =
        (old.reference.isBlank()||old.reference.equals(fresh.reference,true)) &&
        (old.account.isBlank()||fresh.account.isBlank()||old.account==fresh.account) &&
        (old.payment.cardSuffix.isBlank()||fresh.payment.cardSuffix.isBlank()||
            old.payment.cardSuffix.endsWith(fresh.payment.cardSuffix)||fresh.payment.cardSuffix.endsWith(old.payment.cardSuffix)) &&
        (MerchantLearning.generic(old.party)||MerchantLearning.generic(fresh.party)||key(old.party)==key(fresh.party)) &&
        (old.payment.timeOrigin!=TimeOrigin.PAYMENT||fresh.payment.timeOrigin!=TimeOrigin.PAYMENT||old.epochMillis==fresh.epochMillis)

    /** Auto-post only unambiguous classified payment alerts; existing review semantics remain for the rest. */
    fun captureAlerts(s: Snapshot, rows: List<Evidence>): Result {
        var next = s
        var changed = 0
        // Group exact references once so a batch is not order-dependent when
        // contradictory alerts are delivered in the same inbox scan.
        val handledKeys=s.dismissed.map{it.key}.toHashSet()
        s.entries.forEach{entry->entry.evidence.forEach{handledKeys.add(it.key)}}
        val byReference=rows.filter{PaymentReference.isUpi(it.reference)&&it.key !in handledKeys}.groupBy{key(it.reference)}
        for(e in rows) {
            require(e.source == Source.SMS || e.source == Source.NOTIFICATION)
            if(next.entries.any { it.evidence.any { old -> old.key == e.key } } || next.dismissed.any { it.key == e.key }) continue
            val conflict=automaticReferenceConflict(next,e,byReference[key(e.reference)].orEmpty())
            if(conflict!=null){
                if(conflict.snapshot!=next){next=conflict.snapshot;changed++}
                continue
            }
            val savedReview=next.reviews.firstOrNull{it.evidence.key==e.key}
            if(savedReview!=null){
                val old=savedReview.evidence
                // Existing unedited alerts can gain metadata during an inbox rescan;
                // never alter already resolved or conflicting items.
                if(savedReview.reason.startsWith("Payment alert:") && savedReview.candidates.isEmpty() &&
                    old.kind==Kind.UNKNOWN && e.kind!=Kind.UNKNOWN && !e.kind.adjustment && old.minor==e.minor && old.currency==e.currency && old.status==Status.SETTLED && e.status==Status.SETTLED &&
                    consistentRescan(old,e)){
                    val base=next.copy(reviews=next.reviews.filterNot{it.id==savedReview.id})
                    val refined=ActiveTrips.tag(base,MerchantLearning.applyIncoming(base,e.copy(
                        payment=old.payment.merge(e.payment),
                        epochMillis=if(old.payment.timeOrigin==TimeOrigin.PAYMENT)old.epochMillis else e.epochMillis,
                        account=e.account.ifBlank{old.account},
                        party=if(MerchantLearning.generic(e.party))old.party else e.party
                    )),true)
                    next=reconcileOutgoing(ingest(base,refined).snapshot);changed++;continue
                }
                if(savedReview.reason.startsWith("Payment alert:") && savedReview.candidates.isEmpty() &&
                    old.kind==e.kind && old.minor==e.minor && old.currency==e.currency && old.status==e.status &&
                    consistentRescan(old,e)){
                    val enriched=old.copy(payment=old.payment.merge(e.payment),account=old.account.ifBlank{e.account},
                        epochMillis=if(e.payment.timeOrigin==TimeOrigin.PAYMENT)e.epochMillis else old.epochMillis,
                        reference=old.reference.ifBlank{e.reference},
                        party=if(MerchantLearning.generic(old.party))e.party else old.party)
                    if(enriched!=old){
                        next=reconcileOutgoing(next.copy(reviews=next.reviews.map{if(it.id==savedReview.id)it.copy(evidence=enriched)else it}))
                        changed++
                    }
                }
                continue
            }
            val match=matchingPurchase(next,e)
            val result = if(match!=null) attach(next,match,e.copy(kind=match.canonical.kind))
                else if(e.kind != Kind.UNKNOWN && !e.kind.adjustment && e.status == Status.SETTLED)
                ingest(next,ActiveTrips.tag(next,MerchantLearning.applyIncoming(next,e),true)) else queueAlerts(next,listOf(e))
            if(result.snapshot != next) { next = reconcileOutgoing(result.snapshot); changed++ }
        }
        return Result(next, if(changed == 0) Outcome.DUPLICATE else Outcome.ADDED, "$changed payment alert(s) captured")
    }

    /** Edit the canonical record in place; preserve its stable ID and all original evidence. */
    fun edit(s: Snapshot, entryId: String, expected: Evidence, updated: Evidence, undo: Boolean = false, now: Long = System.currentTimeMillis()): Result {
        val entry = s.entries.find { it.id == entryId } ?: error("Transaction no longer available")
        require(entry.canonical == expected) { "Transaction changed; reopen before editing" }
        require(updated.kind != Kind.UNKNOWN && updated.party.isNotBlank()) { "Choose a type and merchant" }
        require(updated.reference.isBlank() || s.entries.none { it.id != entryId &&
            (it.canonical.reference.equals(updated.reference,true) || it.evidence.any { ev -> ev.reference.equals(updated.reference,true) }) }) { "Payment reference already belongs to another transaction" }
        val linked = s.entries.filter { it.canonical.kind.adjustment && it.canonical.originalId == entryId }
        if(linked.isNotEmpty()) {
            require(updated.kind.expense && updated.status == Status.SETTLED && linked.all { it.canonical.currency == updated.currency }) { "This purchase has linked adjustments" }
            require(linked.filter { it.canonical.status == Status.SETTLED }.sumOf { it.canonical.minor } <= updated.minor) { "Amount cannot be below linked refunds" }
        }
        if(updated.kind.adjustment) {
            val original = s.entries.find { it.id == updated.originalId && it.id != entryId } ?: error("Choose original purchase")
            require(original.canonical.kind.expense && original.canonical.status == Status.SETTLED && original.canonical.currency == updated.currency)
            val used = s.entries.filter { it.id != entryId && it.canonical.kind.adjustment && it.canonical.originalId == original.id && it.canonical.status == Status.SETTLED }.sumOf { it.canonical.minor }
            require(updated.status != Status.SETTLED || updated.minor <= original.canonical.minor - used) { "Adjustment exceeds original purchase" }
        }
        val correction = updated.copy(source = Source.MANUAL, sourceId = id(), categoryOrigin =
            if(!undo && (updated.category!=expected.category || updated.categoryOrigin==CategoryOrigin.USER)) CategoryOrigin.USER else updated.categoryOrigin)
        return Result(reconcilePending(s.copy(entries = s.entries.map { if(it.id == entryId) it.copy(canonical = correction, evidence = it.evidence + correction, revisions = it.revisions + EditRevision(entry.canonical, correction, now, undo)) else it })), Outcome.ADDED, "Transaction updated")
    }

    /** Undo only the most recent intact manual edit; all normal refund/reference checks still apply. */
    fun undoEdit(s: Snapshot, entryId: String): Result {
        val entry = s.entries.find { it.id == entryId } ?: error("Transaction unavailable")
        val last = entry.revisions.lastOrNull() ?: error("No saved edit to undo")
        require(!last.undo && last.after == entry.canonical) { "Cannot undo after further changes" }
        return edit(s, entryId, entry.canonical, last.before, undo = true)
    }

    fun ingest(s: Snapshot, e: Evidence, confirmedSeparate: Boolean = false): Result {
        val result=ingestCore(s,e,confirmedSeparate)
        return if(result.outcome in setOf(Outcome.ADDED,Outcome.ATTACHED))result.copy(snapshot=reconcilePending(result.snapshot))else result
    }

    private fun ingestCore(s: Snapshot, e: Evidence, confirmedSeparate: Boolean): Result {
        val old = s.entries.flatMap { it.evidence } + s.reviews.map { it.evidence } + s.dismissed
        if (old.any { it == e }) return Result(s, Outcome.DUPLICATE, "Already recorded")
        if (e.source == Source.RECEIPT && old.any { it.key == e.key })
            return Result(s, Outcome.DUPLICATE, "This exact receipt has already been imported")
        if (old.any { it.key == e.key }) return review(s, e, emptyList(), "Source ID has conflicting data; verify the source", false)
        if (e.kind == Kind.UNKNOWN) return review(s, e, emptyList(), "Unclassified transaction; select its actual purpose", false)
        val strong = referenceOwners(s,e)
        if (strong.isNotEmpty()) {
            val entry = strong.singleOrNull()
            if (entry == null || !compatible(entry.canonical, e))
                return review(s, e, strong.map { it.id }, "Reference matches but payment details conflict", false)
            return attach(s, entry, e)
        }
        if (e.kind.adjustment) {
            val original = s.entries.find { it.id == e.originalId }
            if (original == null || !original.canonical.kind.expense ||
                original.canonical.status != Status.SETTLED || original.canonical.currency != e.currency)
                return review(s, e, emptyList(), "Choose a settled original purchase in the same currency", false)
            if (e.status == Status.SETTLED && remaining(s, original) < e.minor)
                return review(s, e, listOf(original.id), "Refund / reimbursement exceeds remaining original expense", false)
        }
        if (!confirmedSeparate) {
            if(e.kind==Kind.CARD_SETTLEMENT) {
                val candidates=settlementCandidates(s,e)
                if(candidates.isNotEmpty()) return review(s,e,candidates,"Possible card settlement; verify whether this is the same payment",true)
            }
            val possible = s.entries.filter { entry ->
                val a = entry.canonical
                val sameParty = compatible(a, e) && a.party.isNotBlank() && e.party.isNotBlank() && key(a.party) == key(e.party)
                // OCR/receipt party spelling may differ from SMS. Same-day same-kind and
                // amount is ambiguous: ask rather than silently count twice.
                val reviewSources = setOf(Source.RECEIPT, Source.NOTIFICATION, Source.SMS, Source.SHARED_TEXT)
                val receiptMatch = (e.source in reviewSources || a.source in reviewSources || entry.evidence.any { it.source in reviewSources }) &&
                    a.kind == e.kind && a.minor == e.minor && a.currency == e.currency && a.originalId == e.originalId
                (sameParty || receiptMatch) &&
                    // Matching different verified references proves they are distinct.
                    !(a.reference.isNotBlank() && e.reference.isNotBlank() && key(a.reference) != key(e.reference)) &&
                    abs(a.epochMillis - e.epochMillis) <= 24L * 60 * 60 * 1000 &&
                    (a.source != e.source || e.source in reviewSources || abs(a.epochMillis - e.epochMillis) <= 120_000L)
            }
            if (possible.isNotEmpty()) return review(s, e, possible.map { it.id }, "Possible duplicate; link only if this is the same payment", true)
        }
        val entry = Entry(id(), e, listOf(e))
        return Result(s.copy(entries = s.entries + entry), Outcome.ADDED, "Recorded as ${e.kind.label}")
    }

    fun confirmPending(s: Snapshot, entryId: String): Result {
        val entry = s.entries.find { it.id == entryId } ?: return Result(s, Outcome.DUPLICATE, "Transaction unavailable")
        val a = entry.canonical
        if (a.status != Status.PENDING || a.kind == Kind.UNKNOWN) return Result(s, Outcome.DUPLICATE, "Not a pending transaction")
        val confirmation = a.copy(source = Source.MANUAL, sourceId = id(), status = Status.SETTLED)
        // Use the same attachment and refund safeguards as reconciliation.
        return attach(s, entry, confirmation).let{it.copy(snapshot=reconcilePending(it.snapshot))}
    }

    private fun remaining(s: Snapshot, original: Entry): Long {
        val used = s.entries.filter { it.canonical.kind.adjustment && it.canonical.originalId == original.id && it.canonical.status == Status.SETTLED }
            .fold(0L) { sum, item -> Math.addExact(sum, item.canonical.minor) }
        return original.canonical.minor - used
    }

    private fun attach(s: Snapshot, entry: Entry, e: Evidence): Result {
        val a = entry.canonical
        if (!compatible(a, e)) return review(s, e, listOf(entry.id), "Conflicting details", false)
        if ((a.status == Status.SETTLED && e.status == Status.FAILED) ||
            (a.status == Status.FAILED && e.status == Status.SETTLED))
            return review(s, e, listOf(entry.id), "Conflicting settled / failed states; verify with bank", false)
        if(a.status==Status.SETTLED && e.status==Status.PENDING){
            val updated=entry.copy(evidence=entry.evidence+e)
            return Result(s.copy(entries=s.entries.map{if(it.id==entry.id)updated else it}),Outcome.ATTACHED,"Pending evidence linked; confirmed transaction unchanged")
        }
        val status = when {
            a.status == Status.SETTLED || e.status == Status.SETTLED -> Status.SETTLED
            a.status == Status.FAILED || e.status == Status.FAILED -> Status.FAILED
            else -> Status.PENDING
        }
        if (a.kind.adjustment && a.status != Status.SETTLED && status == Status.SETTLED) {
            val original = s.entries.find { it.id == e.originalId }
            if (original == null || remaining(s, original) < e.minor)
                return review(s, e, listOf(entry.id), "Adjustment would exceed original expense", false)
        }
        val takeCategory = a.categoryOrigin!=CategoryOrigin.USER && entry.revisions.isEmpty() &&
            (a.category=="Other" || e.categoryOrigin==CategoryOrigin.USER)
        val mergedCategory = if(takeCategory) e.category else a.category
        val mergedVolume = a.fuelPurchasedMillilitres ?: e.fuelPurchasedMillilitres
        if (mergedVolume != null && !mergedCategory.equals("Fuel", true))
            return review(s, e, listOf(entry.id), "Fuel volume conflicts with the recorded category", false)
        val usePaymentTime = entry.revisions.isEmpty() && e.status==Status.SETTLED && (a.status==Status.PENDING || a.payment.timeOrigin != TimeOrigin.PAYMENT) && e.payment.timeOrigin == TimeOrigin.PAYMENT
        val mergedPayment = a.payment.merge(e.payment).let {
            if (usePaymentTime) it else it.copy(timeOrigin=a.payment.timeOrigin)
        }
        val merged = a.copy(
            epochMillis = if(usePaymentTime) e.epochMillis else a.epochMillis,
            payment = mergedPayment,
            status = status,
            party = if (a.source != Source.MANUAL && MerchantLearning.generic(a.party) && !MerchantLearning.generic(e.party)) e.party else a.party.ifBlank { e.party },
            account = a.account.ifBlank { e.account },
            reference = a.reference.ifBlank { e.reference },
            trip = if(entry.revisions.isNotEmpty()) a.trip else a.trip.ifBlank { e.trip },
            category = mergedCategory,
            categoryOrigin = if(takeCategory) e.categoryOrigin else a.categoryOrigin,
            fuelPurchasedMillilitres = mergedVolume
        )
        // A previously uncategorized automatic purchase may acquire its
        // actual merchant or settled status from compatible supporting evidence.
        // Use the merged identity only for a category hint; never learn from
        // a pending confirmation, manual edit, or already categorized record.
        val automaticSources = setOf(Source.SMS,Source.NOTIFICATION,Source.RECEIPT,Source.SHARED_TEXT)
        val categorized = if(a.category=="Other" && a.categoryOrigin!=CategoryOrigin.USER &&
            entry.revisions.isEmpty() && a.source in automaticSources && e.source in automaticSources &&
            e.status==Status.SETTLED && merged.status==Status.SETTLED && merged.kind==Kind.PURCHASE &&
            (a.status!=Status.SETTLED || a.party!=merged.party) &&
            merged.categoryOrigin!=CategoryOrigin.USER && merged.fuelPurchasedMillilitres==null)
            MerchantLearning.applyIncoming(s,merged) else merged
        val updated = entry.copy(canonical = categorized, evidence = entry.evidence + e)
        return Result(s.copy(entries = s.entries.map { if (it.id == entry.id) updated else it }), Outcome.ATTACHED, "Linked as supporting evidence; counted once")
    }

    /** Group exact reference conflicts, never fuzzy similar amounts or merchant names. */
    fun reviewGroups(s:Snapshot,rows:List<Review>):List<ReviewGroup> =
        rows.groupBy{r->if(PaymentReference.isUpi(r.evidence.reference))"reference:"+key(r.evidence.reference) else "review:"+r.id}
            .map{(groupKey,items)->
                val reference=items.first().evidence.reference.takeIf{PaymentReference.isUpi(it)}
                val recorded=if(reference==null)emptyList() else referenceOwners(s,items.first().evidence)
                ReviewGroup(groupKey,reference,items,recorded)
            }

    fun requiresConflictVerification(r:Review):Boolean =
        !r.canKeepSeparate && (r.reason.contains("conflict",true)||r.reason.startsWith("Pending alert shares a recorded reference"))

    /** An editor is an optimistic transaction. An inbox rescan may enrich or
     * quarantine a review while the user is editing it. Never replace that
     * newer evidence using a stale form or a stale one-tap decision. */
    private fun requireCurrentReview(s:Snapshot,expected:Review) {
        require(s.reviews.singleOrNull{it.id==expected.id}==expected){"Review changed; reopen it before continuing."}
    }

    fun relatedReviews(s:Snapshot,r:Review):List<Review> =
        if(!PaymentReference.isUpi(r.evidence.reference))emptyList()
        else s.reviews.filter{it.id!=r.id&&key(it.evidence.reference)==key(r.evidence.reference)}.sortedBy{it.id}

    fun correctReview(s:Snapshot,expected:Review,updated:Evidence,verifiedConflict:Boolean,expectedRelated:List<Review>):Result {
        requireCurrentReview(s,expected)
        require(relatedReviews(s,expected)==expectedRelated){"Related payment evidence changed; reopen the review."}
        require(updated.key==expected.evidence.key){"The original source identity must be retained."}
        require(updated.kind!=Kind.UNKNOWN&&updated.party.isNotBlank()){"Choose the actual payment type and merchant."}
        require(!requiresConflictVerification(expected)||verifiedConflict){"Verify the conflicting evidence against the bank before recording."}
        val result=ingest(s.copy(reviews=s.reviews.filterNot{it.id==expected.id}),updated)
        return recordReviewDecision(s,expected,result,ReviewAction.CORRECT,submitted=updated,verifiedConflict=verifiedConflict)
    }

    /** Record a completed decision or a corrected observation sent back to
     * review, not a rejected/no-op attempt. Retain the exact previous review
     * including candidate IDs and reason. The audit never participates in
     * financial matching, aggregation or source ownership. */
    private fun recordReviewDecision(before:Snapshot,original:Review,result:Result,action:ReviewAction,
                                     submitted:Evidence?=null,targetId:String?=null,verifiedConflict:Boolean=false):Result {
        if(result.snapshot==before||result.snapshot.reviews.any{it.id==original.id})return result
        require(result.snapshot.reviewHistory==before.reviewHistory){"Review history changed unexpectedly"}
        require(before.reviewHistory.none{it.original.id==original.id}){"Review decision already recorded"}
        val decision=ReviewDecision(original,action,submitted,targetId,verifiedConflict,result.outcome,System.currentTimeMillis())
        return result.copy(snapshot=result.snapshot.copy(reviewHistory=before.reviewHistory+decision))
    }

    fun resolveExpected(s:Snapshot,expected:Review,target:Entry?=null,keepSeparate:Boolean=false,dismiss:Boolean=false):Result {
        requireCurrentReview(s,expected)
        if(target!=null)require(s.entries.singleOrNull{it.id==target.id}==target){"Recorded transaction changed; review it again."}
        return resolve(s,expected.id,target?.id,keepSeparate,dismiss)
    }

    fun resolve(s: Snapshot, reviewId: String, targetId: String? = null, keepSeparate: Boolean = false, dismiss: Boolean = false): Result {
        val r = s.reviews.find { it.id == reviewId } ?: return Result(s, Outcome.DUPLICATE, "Review already resolved")
        val base = s.copy(reviews = s.reviews.filterNot { it.id == reviewId })
        require(listOf(dismiss,keepSeparate,targetId!=null).count{it}<=1){"Choose one review action"}
        if (dismiss) return recordReviewDecision(s,r,Result(base.copy(dismissed = base.dismissed + r.evidence), Outcome.DISMISSED, "Dismissed; excluded from totals"),ReviewAction.DISMISS)
        if(!r.canKeepSeparate && r.reason.startsWith("Possible card settlement") && r.evidence.kind==Kind.UNKNOWN && targetId!=null && !keepSeparate) {
            val target=base.entries.find{it.id==targetId && it.id in settlementCandidates(base,r.evidence) && it.id in r.candidates}
                ?: return Result(s,Outcome.REVIEW,"Select a matching card settlement")
            val result=attach(base,target,r.evidence.copy(kind=Kind.CARD_SETTLEMENT)).let{it.copy(snapshot=reconcileOutgoing(it.snapshot))}
            return recordReviewDecision(s,r,result,ReviewAction.LINK,targetId=target.id)
        }
        if(isReceiptLinkSuggestion(r)&&!r.canKeepSeparate&&targetId!=null&&!keepSeparate){
            if(base.reviews.any{it.evidence.key==r.evidence.key})return Result(s,Outcome.REVIEW,"Another observation uses this source; verify it first")
            val target=base.entries.singleOrNull{it.id==targetId&&it.id in r.candidates&&it.id in receiptCandidates(base,r.evidence)}
                ?:return Result(s,Outcome.REVIEW,"Receipt match is no longer available; compare the payment again")
            // User linked a supporting observation, not a new expenditure.
            // Keep the canonical amount/date/category/reference exactly as
            // recorded; retain the unclassified receipt with its native key.
            val linked=target.copy(evidence=target.evidence+r.evidence)
            val result=Result(base.copy(entries=base.entries.map{if(it.id==target.id)linked else it}),Outcome.ATTACHED,"Receipt linked; recorded payment unchanged")
            return recordReviewDecision(s,r,result,ReviewAction.LINK,targetId=target.id)
        }
        if (!r.canKeepSeparate) return Result(s, Outcome.REVIEW, "Correct the transaction details before recording")
        if (keepSeparate) return recordReviewDecision(s,r,ingest(base,r.evidence,confirmedSeparate=true),ReviewAction.KEEP_SEPARATE)
        val target = base.entries.find { it.id == targetId && it.id in r.candidates } ?: return Result(s, Outcome.REVIEW, "Select a matching purchase")
        val result=attach(base,target,r.evidence).let{it.copy(snapshot=reconcileOutgoing(it.snapshot))}
        return recordReviewDecision(s,r,result,ReviewAction.LINK,targetId=target.id)
    }

    /** Read-only reporting projection. Future-dated records stay in the ledger
     * but cannot change observed spending or linked adjustments before that day. */
    fun observedThrough(s:Snapshot,day:LocalDate,zone:ZoneId=ZoneId.systemDefault()):Snapshot {
        val entries=s.entries.filter{Instant.ofEpochMilli(it.canonical.epochMillis).atZone(zone).toLocalDate()<=day}
        return if(entries.size==s.entries.size)s else s.copy(entries=entries)
    }

    // Adjustments reduce the original expense's category, trip and date. Income/movement
    // remain separate. Different currencies are never combined.
    fun totals(s: Snapshot, currency: String, trip: String? = null, from: LocalDate? = null,
               through: LocalDate? = null, zone: ZoneId = ZoneId.systemDefault()): Totals {
        fun inScope(e: Evidence): Boolean {
            if (e.currency != currency || e.status != Status.SETTLED || (trip != null && e.trip != trip)) return false
            val date = Instant.ofEpochMilli(e.epochMillis).atZone(zone).toLocalDate()
            return (from == null || !date.isBefore(from)) && (through == null || !date.isAfter(through))
        }
        val scoped = s.entries.filter { inScope(it.canonical) }
        val purchases = scoped.filter { it.canonical.kind.expense }
        val ids = purchases.map { it.id }.toSet()
        fun sum(list: List<Entry>) = list.fold(0L) { total, entry -> Math.addExact(total, entry.canonical.minor) }
        val adjustments = s.entries.filter { it.canonical.kind.adjustment && it.canonical.status == Status.SETTLED && it.canonical.originalId in ids && it.canonical.currency == currency }
        return Totals(sum(purchases), sum(adjustments),
            sum(scoped.filter { it.canonical.kind == Kind.INCOME }),
            sum(scoped.filter { !it.canonical.kind.expense && !it.canonical.kind.adjustment && it.canonical.kind != Kind.INCOME && it.canonical.kind != Kind.UNKNOWN }),
            purchases.size)
    }
    fun categories(s: Snapshot, currency: String, trip: String? = null): Map<String, Long> {
        val scoped = s.entries.filter { it.canonical.kind.expense && it.canonical.status == Status.SETTLED && it.canonical.currency == currency && (trip == null || it.canonical.trip == trip) }
        return scoped.groupBy { it.canonical.category }.mapValues { (_, entries) ->
            entries.fold(0L) { sum, entry -> Math.addExact(sum, remaining(s, entry)) }
        }.filterValues { it > 0 }.toList().sortedByDescending { it.second }.toMap()
    }
}
