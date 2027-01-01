package com.lumafin.app.ledger

import com.lumafin.app.storage.BackupValidation
import org.junit.Assert.*
import org.junit.Test

class ReviewDecisionTest {
    private fun incoming(id:String,minor:Long=50000,kind:Kind=Kind.PURCHASE,reference:String="")=
        Evidence(Source.SMS,id,kind,minor,party="Example Market",epochMillis=1798797600000L,reference=reference)
    private fun queued(e:Evidence,reason:String="Payment alert: verify",candidates:List<String> = emptyList(),separate:Boolean=false)=
        Review("review-"+e.sourceId,e,candidates,reason,separate)

    @Test fun correctionPreservesPreviousObservationWithoutAddingFinancialEvidence(){
        val original=queued(incoming("a",70000,Kind.UNKNOWN,"upi:111111111111"))
        val corrected=original.evidence.copy(kind=Kind.PURCHASE,minor=50000,reference="upi:222222222222")
        val result=Ledger.correctReview(Snapshot(reviews=listOf(original)),original,corrected,false,emptyList())
        val s=result.snapshot
        assertEquals(Outcome.ADDED,result.outcome)
        assertEquals(listOf(corrected),s.entries.single().evidence)
        assertEquals(50000L,Ledger.totals(s,"INR").net)
        val d=s.reviewHistory.single()
        assertEquals(original,d.original)
        assertEquals(corrected,d.submitted)
        assertEquals(ReviewAction.CORRECT,d.action)
        assertEquals(Outcome.ADDED,d.outcome)
        assertTrue(d.decidedAt>0)
        BackupValidation.validate(s)
        // A new transaction using the previously misread reference is not
        // matched to the corrected transaction via historical evidence.
        val next=Ledger.ingest(s,incoming("b",80000,reference=original.evidence.reference))
        assertEquals(Outcome.ADDED,next.outcome)
        assertEquals(130000L,Ledger.totals(next.snapshot,"INR").net)
        assertEquals(s.reviewHistory,next.snapshot.reviewHistory)
    }

    @Test fun staleOrUnverifiedCorrectionDoesNotCreateHistory(){
        val r=queued(incoming("a",kind=Kind.UNKNOWN),"Source ID conflict")
        val s=Snapshot(reviews=listOf(r))
        val corrected=r.evidence.copy(kind=Kind.PURCHASE)
        assertTrue(runCatching{Ledger.correctReview(s,r,corrected,false,emptyList())}.isFailure)
        assertTrue(runCatching{Ledger.correctReview(s,r.copy(reason="old"),corrected,true,emptyList())}.isFailure)
        val result=Ledger.correctReview(s,r,corrected,true,emptyList())
        assertTrue(result.snapshot.reviewHistory.single().verifiedConflict)
    }

    @Test fun unresolvedCorrectionKeepsHistoryThroughLaterResolution(){
        val r=queued(incoming("a",kind=Kind.UNKNOWN))
        val original=Snapshot(reviews=listOf(r))
        val unsupported=r.evidence.copy(kind=Kind.REFUND)
        val first=Ledger.correctReview(original,r,unsupported,false,emptyList())
        assertEquals(Outcome.REVIEW,first.outcome)
        assertEquals(0L,Ledger.totals(first.snapshot,"INR").net)
        assertEquals(r,first.snapshot.reviewHistory.single().original)
        val replacement=first.snapshot.reviews.single()
        assertNotEquals(r.id,replacement.id)
        val second=Ledger.resolveExpected(first.snapshot,replacement,dismiss=true)
        assertEquals(listOf(ReviewAction.CORRECT,ReviewAction.DISMISS),second.snapshot.reviewHistory.map{it.action})
        assertTrue(second.snapshot.reviews.isEmpty())
        assertEquals(0L,Ledger.totals(second.snapshot,"INR").net)
        BackupValidation.validate(second.snapshot)
    }

    @Test fun dismissalAndReplaysNeverAddAnotherDecision(){
        val r=queued(incoming("a"))
        val result=Ledger.resolveExpected(Snapshot(reviews=listOf(r)),r,dismiss=true)
        val s=result.snapshot
        assertEquals(ReviewAction.DISMISS,s.reviewHistory.single().action)
        assertEquals(listOf(r.evidence),s.dismissed)
        assertEquals(s,Ledger.resolve(s,r.id,dismiss=true).snapshot)
        assertEquals(s,Ledger.captureAlerts(s,listOf(r.evidence)).snapshot)
        assertEquals(0L,Ledger.totals(s,"INR").net)
    }

    @Test fun linkAndKeepSeparateDecisionsRetainOriginalAndCorrectTotals(){
        val targetEvidence=incoming("posted")
        val target=Entry("purchase",targetEvidence,listOf(targetEvidence))
        val r=queued(incoming("a"),"Possible duplicate",listOf(target.id),true)
        val s=Snapshot(entries=listOf(target),reviews=listOf(r))
        val wrong=Ledger.resolve(s,r.id,targetId="missing")
        assertEquals(s,wrong.snapshot)
        val linked=Ledger.resolveExpected(s,r,target=target).snapshot
        assertEquals(50000L,Ledger.totals(linked,"INR").net)
        assertEquals(ReviewAction.LINK,linked.reviewHistory.single().action)
        assertEquals(target.id,linked.reviewHistory.single().targetId)
        assertEquals(r,linked.reviewHistory.single().original)
        val separate=Ledger.resolveExpected(s,r,keepSeparate=true).snapshot
        assertEquals(100000L,Ledger.totals(separate,"INR").net)
        assertEquals(ReviewAction.KEEP_SEPARATE,separate.reviewHistory.single().action)
        BackupValidation.validate(linked)
        BackupValidation.validate(separate)
    }

    @Test fun quickSortRetainsUnclassifiedEvidenceAndUserCategory(){
        val r=queued(incoming("a",kind=Kind.UNKNOWN).let{it.copy(payment=it.payment.copy(outgoing=true))})
        val s=Ledger.sortReview(Snapshot(reviews=listOf(r)),r.id,"Food").snapshot
        assertEquals(ReviewAction.SORT,s.reviewHistory.single().action)
        assertEquals(Kind.UNKNOWN,s.reviewHistory.single().original.evidence.kind)
        assertEquals("Food",s.reviewHistory.single().submitted?.category)
        assertEquals(CategoryOrigin.USER,s.entries.single().canonical.categoryOrigin)
        assertEquals(50000L,Ledger.totals(s,"INR").net)
    }

    @Test fun duplicateOrStillPendingDecisionIdsAreInvalidInPortableArchives(){
        val r=queued(incoming("a"))
        val s=Ledger.resolveExpected(Snapshot(reviews=listOf(r)),r,dismiss=true).snapshot
        assertTrue(runCatching{BackupValidation.validate(s.copy(reviewHistory=s.reviewHistory+s.reviewHistory))}.isFailure)
        assertTrue(runCatching{BackupValidation.validate(s.copy(reviews=listOf(r)))}.isFailure)
        assertTrue(runCatching{s.reviewHistory.single().copy(action=ReviewAction.CORRECT)}.isFailure)
    }
}
