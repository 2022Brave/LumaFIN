package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test

class ReceiptVehicleTest {
    @Test fun receiptUsesGrandTotalNotTaxes() {
        val outcome = ReceiptParser.parse("Subtotal: ₹450\nGST: ₹50\nGrand total: ₹500\nBalance: ₹900")
        assertEquals("500", outcome.amount)
        assertEquals(Status.PENDING, outcome.status)
    }
    @Test fun ambiguousAndForeignReceiptsRequireEntry() {
        assertEquals("", ReceiptParser.parse("Grand total ₹500\nTotal paid ₹550").amount)
        assertEquals("", ReceiptParser.parse("Grand total USD 500").amount)
        assertEquals("", ReceiptParser.parse("Balance ₹500\nAmount due ₹300").amount)
    }
    @Test fun explicitRupeesTransferLayoutPrefillsOnlyDraft() {
        val raw = "Payment app\nMoney Sent Successfully\n30\nRupees Thirty Only\nTo: Example Parking\nUPI Ref No: 123456789012"
        val draft = ReceiptParser.parse(raw)
        assertEquals("30", draft.amount)
        assertEquals(Status.PENDING, draft.status)
        assertEquals(Kind.UNKNOWN, draft.kind)
        assertEquals("Example Parking", ReceiptDetails.suggest(raw).merchant)
        assertEquals("", ReceiptParser.parse(raw.replace("Rupees Thirty Only", "Account suffix")).amount)
        assertEquals("", ReceiptParser.parse(raw + "\nPayment failed").amount)
        assertEquals("", ReceiptParser.parse(raw + "\nMoney Sent Successfully\n50\nRupees Fifty Only").amount)
        assertEquals("", ReceiptDetails.suggest("To: Example Parking\nBalance: 30").merchant)
    }
    @Test fun fingerprintIsStableAndExactReceiptCannotDoubleCount() {
        val id = ReceiptParser.fingerprint(byteArrayOf(1,2,3))
        assertEquals(id, ReceiptParser.fingerprint(byteArrayOf(1,2,3)))
        val e = Evidence(Source.RECEIPT, id, Kind.PURCHASE, 50000, party="Fuel", epochMillis=100)
        val initial = Ledger.ingest(Snapshot(), e).snapshot
        val repeated = Ledger.ingest(initial, e.copy(epochMillis=200))
        assertEquals(Outcome.DUPLICATE, repeated.outcome)
        assertEquals(50000L, Ledger.totals(repeated.snapshot, "INR").net)
    }
    @Test fun receiptSameAmountDifferentMerchantSpellingRequiresReview() {
        val s = Ledger.ingest(Snapshot(), Evidence(Source.MANUAL,"one",Kind.PURCHASE,50000,party="HPCL",epochMillis=100)).snapshot
        val r = Ledger.ingest(s, Evidence(Source.RECEIPT,"two",Kind.PURCHASE,50000,party="HP Petrol",epochMillis=200))
        assertEquals(Outcome.REVIEW, r.outcome)
        assertEquals(50000L, Ledger.totals(r.snapshot,"INR").net)
    }
    @Test fun cardSettlementRemainsMoneyMovementAndPendingRequiresExplicitConfirmation() {
        val purchase = Evidence(Source.MANUAL,"p",Kind.PURCHASE,50000,party="Cafe",epochMillis=100,status=Status.PENDING)
        val pending = Ledger.ingest(Snapshot(), purchase).snapshot
        assertEquals(0L, Ledger.totals(pending,"INR").net)
        val settled = Ledger.confirmPending(pending, pending.entries.single().id).snapshot
        val bill = Evidence(Source.MANUAL,"b",Kind.CARD_SETTLEMENT,50000,party="Bank",epochMillis=200)
        val final = Ledger.ingest(settled,bill).snapshot
        assertEquals(50000L, Ledger.totals(final,"INR").net)
        assertEquals(50000L, Ledger.totals(final,"INR").movement)
    }
    @Test fun vehicleIdempotencyAndEfficiency() {
        val t = VehicleTrip("car-1", 1000, 2000, 120000, 8000)
        assertEquals(15.0, t.kilometresPerLitre!!, 0.001)
        assertNull(t.copy(fuelMillilitres = null).kilometresPerLitre)
        assertEquals(listOf(t), VehicleTrips.merge(listOf(t), listOf(t)))
        assertThrows(IllegalArgumentException::class.java) { VehicleTrips.merge(listOf(t), listOf(t.copy(distanceMetres=130000))) }
        assertEquals(0L, Ledger.totals(Snapshot(vehicleTrips=listOf(t)), "INR").net)
    }
}
