package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test

class ReviewWorkflowSafetyTest {
    private val ref="upi:123456789012"
    private fun event(id:String,minor:Long=50000,reference:String=ref,status:Status=Status.SETTLED)=
        Evidence(Source.SMS,id,Kind.PURCHASE,minor,party="Example Cafe",epochMillis=1798797600000L,
            status=status,reference=reference)

    private fun fails(block:()->Unit) {
        try { block();fail("Expected stale or unverified review to be rejected") }
        catch(_:IllegalArgumentException){}
    }

    @Test fun exactReferenceGroupsRemainSeparateFromFuzzyAndOtherReferences(){
        val a=event("a")
        val b=event("b",60000)
        val conflicting=Ledger.captureAlerts(Snapshot(),listOf(a,b)).snapshot
        val other=Review("other",event("other",reference="upi:123456789013"),emptyList(),"Verify reference",false)
        val fuzzy1=Review("fuzzy1",event("fuzzy1",reference=""),emptyList(),"Possible duplicate",true)
        val fuzzy2=fuzzy1.copy(id="fuzzy2",evidence=event("fuzzy2",reference=""))
        val snapshot=conflicting.copy(reviews=conflicting.reviews+listOf(other,fuzzy1,fuzzy2))
        val groups=Ledger.reviewGroups(snapshot,snapshot.reviews)
        assertEquals(listOf(2,1,1,1),groups.map{it.items.size})
        assertEquals(ref,groups.first().reference)
        assertTrue(groups.first().items.all(Ledger::requiresConflictVerification))
        assertNull(groups.last().reference)
        assertTrue(groups.first().recorded.isEmpty())
    }

    @Test fun recordedOwnerIsDisplayedOnceAndNeverPartOfUnresolvedCount(){
        val recorded=Ledger.captureAlerts(Snapshot(),listOf(event("paid"))).snapshot
        val s=Ledger.captureAlerts(recorded,listOf(event("a",60000),event("b",70000))).snapshot
        val group=Ledger.reviewGroups(s,s.reviews).single()
        assertEquals(2,group.items.size)
        assertEquals(recorded.entries,group.recorded)
        assertEquals(50000L,Ledger.totals(s,"INR").net)
    }

    @Test fun staleEditorAndDismissAreRejectedAfterRescanChangesReview(){
        val original=Ledger.queueAlerts(Snapshot(),listOf(event("a",status=Status.PENDING))).snapshot
        val old=original.reviews.single()
        val newer=original.copy(reviews=listOf(old.copy(evidence=old.evidence.copy(party="Updated merchant"))))
        fails{Ledger.correctReview(newer,old,old.evidence,true,emptyList())}
        fails{Ledger.resolveExpected(newer,old,dismiss=true)}
        assertTrue(newer.entries.isEmpty())
        assertEquals("Updated merchant",newer.reviews.single().evidence.party)
    }

    @Test fun unresolvedConflictNeedsExplicitVerificationAndCannotChangeSourceKey(){
        val s=Ledger.captureAlerts(Snapshot(),listOf(event("a"),event("b",60000))).snapshot
        val review=s.reviews.first()
        val related=Ledger.relatedReviews(s,review)
        fails{Ledger.correctReview(s,review,review.evidence,false,related)}
        fails{Ledger.correctReview(s,review,review.evidence.copy(sourceId="replacement"),true,related)}
        val result=Ledger.correctReview(s,review,review.evidence,true,related).snapshot
        assertEquals(review.evidence.key,result.entries.single().canonical.key)
        assertEquals(1,result.reviews.size)
        assertTrue(Ledger.requiresConflictVerification(result.reviews.single()))
        assertEquals(50000L,Ledger.totals(result,"INR").net)
    }

    @Test fun addedSiblingInvalidatesAnOpenConflictEditorEvenWhenSelectedReviewIsUnchanged(){
        val s=Ledger.captureAlerts(Snapshot(),listOf(event("a"),event("b",60000))).snapshot
        val review=s.reviews.first()
        val related=Ledger.relatedReviews(s,review)
        val next=Ledger.captureAlerts(s,listOf(event("new",70000))).snapshot
        assertEquals(review,next.reviews.single{it.id==review.id})
        fails{Ledger.correctReview(next,review,review.evidence,true,related)}
        assertEquals(3,next.reviews.size)
        assertTrue(next.entries.isEmpty())
    }

    @Test fun changedLinkTargetCannotBeUsedByAnOldReviewButton(){
        val existing=Ledger.ingest(Snapshot(),event("paid",reference="")).snapshot
        val incoming=event("other",reference="")
        val s=Ledger.ingest(existing,incoming).snapshot
        val review=s.reviews.single()
        val target=s.entries.single()
        val changed=Ledger.edit(s,target.id,target.canonical,target.canonical.copy(category="Food")).snapshot
        fails{Ledger.resolveExpected(changed,review,target=target)}
        val linked=Ledger.resolveExpected(s,review,target=target).snapshot
        assertEquals(1,linked.entries.size)
        assertTrue(linked.reviews.isEmpty())
        assertEquals(50000L,Ledger.totals(linked,"INR").net)
    }
}
