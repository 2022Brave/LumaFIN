package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test

class ReviewHistoryTest {
    private fun decision(id:String,at:Long,action:ReviewAction=ReviewAction.CORRECT,outcome:Outcome=Outcome.ADDED):ReviewDecision{
        val original=Evidence(Source.SMS,"source-"+id,Kind.UNKNOWN,70000,party="Old Market",
            epochMillis=1000L,reference="upi:111111111111")
        val r=Review(id,original,emptyList(),"Verify amount",false)
        val submitted=if(action in setOf(ReviewAction.CORRECT,ReviewAction.SORT))
            original.copy(kind=Kind.PURCHASE,minor=50000,party="New Cafe",category="Food",reference="upi:222222222222") else null
        return ReviewDecision(r,action,submitted,if(action==ReviewAction.LINK)"target" else null,false,outcome,at)
    }

    @Test fun newestAppendedDecisionFirstEvenAfterClockChange(){
        val first=decision("one",2000)
        val second=decision("two",1000)
        assertEquals(listOf(second,first),ReviewHistory.visible(listOf(first,second),""))
        assertEquals(listOf(second,first),ReviewHistory.visible(listOf(first,second),"  "))
    }

    @Test fun queryFindsBothOriginalAndSubmittedMerchantAndReferences(){
        val d=decision("one",1)
        assertEquals(listOf(d),ReviewHistory.visible(listOf(d),"old MARKET"))
        assertEquals(listOf(d),ReviewHistory.visible(listOf(d),"new cafe food"))
        assertEquals(listOf(d),ReviewHistory.visible(listOf(d),"111111111111"))
        assertEquals(listOf(d),ReviewHistory.visible(listOf(d),"222222222222"))
        assertTrue(ReviewHistory.visible(listOf(d),"new petrol").isEmpty())
    }

    @Test fun querySearchesActionAndOutcomeWithoutConfusingUnpostedWithRecorded(){
        val added=decision("added",1)
        val unresolved=decision("review",2,outcome=Outcome.REVIEW)
        val dismissed=decision("dismissed",3,action=ReviewAction.DISMISS,outcome=Outcome.DISMISSED)
        val all=listOf(added,unresolved,dismissed)
        assertEquals(listOf(unresolved),ReviewHistory.visible(all,"returned to review"))
        assertEquals(listOf(dismissed),ReviewHistory.visible(all,"dismissed"))
        assertEquals(listOf(added),ReviewHistory.visible(all,"recorded at decision time"))
        assertTrue(ReviewHistory.outcomeLabel(Outcome.REVIEW).contains("not posted"))
        assertTrue(ReviewHistory.outcomeLabel(Outcome.DISMISSED).contains("not posted"))
    }

    @Test fun historyOnlyDoesNotBecomeLedgerSpendingOrSourceOwnership(){
        val d=decision("one",1)
        val s=Snapshot(reviewHistory=listOf(d))
        assertEquals(0L,Ledger.totals(s,"INR").net)
        assertEquals(1,ReviewHistory.visible(s.reviewHistory,"").size)
        val e=requireNotNull(d.submitted)
        // Historical query is read-only; a genuine live observation is
        // eligible for the normal ledger rules.
        val result=Ledger.ingest(s,e)
        assertEquals(Outcome.ADDED,result.outcome)
        assertEquals(50000L,Ledger.totals(result.snapshot,"INR").net)
        assertEquals(s.reviewHistory,result.snapshot.reviewHistory)
    }

    @Test fun absentHistoryProducesEmptyResults(){
        assertTrue(ReviewHistory.visible(emptyList(),"").isEmpty())
        assertTrue(ReviewHistory.visible(emptyList(),"something").isEmpty())
    }
}
