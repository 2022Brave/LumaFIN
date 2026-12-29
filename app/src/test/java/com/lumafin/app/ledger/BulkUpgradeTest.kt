package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class BulkUpgradeTest {
    private val now = Instant.parse("2026-12-28T08:00:00Z").toEpochMilli()
    private val ref = "upi:123456789012"
    private fun payment(id:String, party:String="Cafe", source:Source=Source.SMS, time:Long=now, reference:String="", category:String="Other") =
        Evidence(source,id,Kind.PURCHASE,50000,party=party,epochMillis=time,reference=reference,category=category)

    @Test fun referenceExtractionRequiresExplicitUniqueUpiLabel() {
        assertEquals(ref,PaymentReference.extract("UPI payment successful. UPI Ref No: 123456789012"))
        assertEquals(ref,PaymentReference.extract("UPI payment. UTR: 123456789012"))
        assertEquals("",PaymentReference.extract("Account number 123456789012"))
        assertEquals("",PaymentReference.extract("Reference: 123456789012"))
        assertEquals("",PaymentReference.extract("UPI Ref: 1234567890123"))
        assertEquals("",PaymentReference.extract("UPI Ref: 123456789012; UPI Ref: 123456789013"))
    }
    @Test fun recordsWithSameExplicitReferenceAndGenericSourceAttach() {
        val a=payment("a","Alert from HDFCBK",reference=ref)
        val b=payment("b",source=Source.RECEIPT,reference=ref,category="Food")
        val first=Ledger.ingest(Snapshot(),a).snapshot
        val result=Ledger.ingest(first,b)
        assertEquals(Outcome.ATTACHED,result.outcome)
        assertEquals("Cafe",result.snapshot.entries.single().canonical.party)
        assertEquals(2,result.snapshot.entries.single().evidence.size)
        assertEquals(50000L,Ledger.totals(result.snapshot,"INR").net)
        val conflict=Ledger.ingest(result.snapshot,payment("c","Different shop",reference=ref))
        assertEquals(Outcome.REVIEW,conflict.outcome)
        assertEquals(50000L,Ledger.totals(conflict.snapshot,"INR").net)
        assertEquals(Outcome.REVIEW,Ledger.ingest(first,b.copy(minor=60000)).outcome)
        assertEquals(Outcome.REVIEW,Ledger.ingest(first,b.copy(status=Status.FAILED)).outcome)
    }
    @Test fun separateReferencesDoNotCollapseSameAmount() {
        val a=Ledger.ingest(Snapshot(),payment("a",reference=ref)).snapshot
        val b=Ledger.ingest(a,payment("b",reference="upi:123456789013"))
        assertEquals(Outcome.ADDED,b.outcome)
        assertEquals(100000L,Ledger.totals(b.snapshot,"INR").net)
    }
    @Test fun categoryLearningRequiresConsistentManualDecision() {
        val a=Ledger.ingest(Snapshot(),payment("a",source=Source.MANUAL,category="Food")).snapshot
        assertEquals("Food",MerchantLearning.apply(a,payment("b"," CAFE ")).category)
        assertEquals("Coffee",MerchantLearning.apply(a,payment("b","Another Cafe")).category)
        assertEquals("Other",MerchantLearning.apply(a,payment("b").copy(kind=Kind.UNKNOWN)).category)
        val conflict=Ledger.ingest(a,payment("c",source=Source.MANUAL,time=now+3*86_400_000L,category="Shopping")).snapshot
        assertEquals("Other",MerchantLearning.apply(conflict,payment("d")).category)
    }
    @Test fun activeTripOnlyTagsInWindowKnownTimeAndCurrency() {
        val budget=Insights.saveBudget(Snapshot(),"Road trip","INR",1000000)
        val active=ActiveTrips.start(budget,"Road trip","INR",now-1000,1)
        assertEquals("Road trip",ActiveTrips.tag(active,payment("a"),true).trip)
        assertEquals("",ActiveTrips.tag(active,payment("b"),false).trip)
        assertEquals("",ActiveTrips.tag(active,payment("b",time=now-2000),true).trip)
        assertEquals("",ActiveTrips.tag(active,payment("b",time=now+ActiveTrips.DAY),true).trip)
        assertEquals("",ActiveTrips.tag(active,payment("b").copy(kind=Kind.CARD_SETTLEMENT),true).trip)
        assertEquals("",ActiveTrips.tag(active,payment("b").copy(currency="USD"),true).trip)
        assertNull(Insights.saveBudget(active,"Road trip","INR",null).activeTrip)
    }
    @Test fun undoKeepsEvidenceAndStableEntryId() {
        val first=Ledger.ingest(Snapshot(),payment("a")).snapshot
        val e=first.entries.single()
        val updated=Ledger.edit(first,e.id,e.canonical,e.canonical.copy(minor=80000,category="Food")).snapshot
        val undo=Ledger.undoEdit(updated,e.id).snapshot
        assertEquals(e.id,undo.entries.single().id)
        assertEquals(50000L,Ledger.totals(undo,"INR").net)
        assertEquals(3,undo.entries.single().evidence.size)
        assertEquals(2,undo.entries.single().revisions.size)
        assertTrue(undo.entries.single().revisions.last().undo)
        assertThrows(IllegalArgumentException::class.java) { Ledger.undoEdit(undo,e.id) }
    }
    @Test fun exportedRowsOmitPrivateEvidenceAndEscapeSpreadsheetFormula() {
        val a=payment("secret-source","=BAD()",reference=ref).copy(account="secret-account")
        val s=Ledger.ingest(Snapshot(),a).snapshot
        val csv=StringBuilder().also { ReportRows.csv(s,it) }.toString()
        assertTrue(csv.contains("\"'=BAD()\""))
        assertTrue(csv.contains("500.00"))
        assertFalse(csv.contains("secret-"))
        assertFalse(csv.contains(ref))
    }
    @Test fun monthlyPatternIsNotInferredFromTwoCharges() {
        val dates=listOf("2026-10-15T08:00:00Z","2026-11-15T08:00:00Z","2026-12-15T08:00:00Z")
        val entries=dates.mapIndexed { i,date -> payment("sub$i","Example Subscription",time=Instant.parse(date).toEpochMilli(),category="Subscriptions") }
        val two=entries.take(2).fold(Snapshot()) { s,e -> Ledger.ingest(s,e).snapshot }
        val three=Ledger.ingest(two,entries.last()).snapshot
        val today=LocalDate.parse("2026-12-28"); val zone=ZoneId.of("UTC")
        assertTrue(AdvancedInsights.recurring(two,"INR",today,zone).isEmpty())
        assertEquals(1,AdvancedInsights.recurring(three,"INR",today,zone).size)
        assertEquals(50000L,AdvancedInsights.months(three,"INR",null,today,zone).last().net)
    }
}
