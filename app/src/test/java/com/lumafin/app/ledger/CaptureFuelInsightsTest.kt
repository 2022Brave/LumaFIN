package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class CaptureFuelInsightsTest {
    private val day = LocalDate.of(2026, 12, 27)
    private val epoch = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    @Test fun receiptSuggestionsRequireLabelsAndExplicitFuelUnits() {
        val r = ReceiptDetails.suggest("Merchant: Example Fuel\nInvoice date: 27/12/2026\nPetrol\nQuantity: 12.345 L\nGrand total: ₹1000", day)
        assertEquals("Example Fuel", r.merchant)
        assertEquals("2026-12-27", r.date)
        assertEquals("Fuel", r.category)
        assertEquals("12.345", r.fuelLitres)
        assertEquals(12345L, ReceiptDetails.millilitres(r.fuelLitres))
        val ambiguous = ReceiptDetails.suggest("Merchant: A\nMerchant: Example\nMerchant: Other\nDate: 12/11/2026\nQuantity: 10 L\nBalance: 500", day)
        assertEquals("", ambiguous.merchant)
        assertEquals("", ambiguous.date)
        assertEquals("", ambiguous.fuelLitres)
        assertEquals("", ReceiptDetails.suggest("Merchant: OTP 1234\nDate: 29/02/2026\nINR 5", day).merchant)
    }
    @Test fun appNotificationOnlyApprovedPaymentWithoutSecrets() {
        val allowed = setOf("test.payment.app")
        val e = PaymentNotification.candidate("test.payment.app", "Payment successful", "Paid ₹500", "notification-key", epoch, allowed)!!
        assertEquals(Source.NOTIFICATION, e.source)
        assertEquals(50000L, e.minor)
        assertNull(PaymentNotification.candidate("test.other.app", "Paid ₹500", "", "key", epoch, allowed))
        assertNull(PaymentNotification.candidate("test.payment.app", "Paid ₹500", "OTP 1234", "key", epoch, allowed))
        val queued = Ledger.queueAlerts(Snapshot(), listOf(e, e))
        assertEquals(1, queued.snapshot.reviews.size)
        assertEquals(0L, Ledger.totals(queued.snapshot, "INR").net)
    }
    @Test fun paymentSourcesWithDifferentMerchantSpellingsMustBeReviewed() {
        val a = Evidence(Source.MANUAL, "m1", Kind.PURCHASE, 50000, party="HPCL Fuel", epochMillis=epoch)
        val b = a.copy(source=Source.NOTIFICATION, sourceId="n1", party="HP Petrol")
        val start = Ledger.ingest(Snapshot(), a).snapshot
        val dup = Ledger.ingest(start, b)
        assertEquals(Outcome.REVIEW, dup.outcome)
        assertEquals(50000L, Ledger.totals(dup.snapshot,"INR").net)
    }
    @Test fun fuelSnapshotIncludesOnlySettledNamedTripAndLinkedRefund() {
        val e = Evidence(Source.MANUAL,"fuel",Kind.PURCHASE,100000,party="Pump",epochMillis=epoch,trip="Hills",category="Fuel",fuelPurchasedMillilitres=10000)
        var s = Ledger.ingest(Snapshot(),e).snapshot
        val id = s.entries.single().id
        s = Ledger.ingest(s, e.copy(sourceId="refund",kind=Kind.REFUND,minor=10000,originalId=id,category="Other",fuelPurchasedMillilitres=null)).snapshot
        s = Ledger.ingest(s,e.copy(sourceId="unrelated",minor=5000,category="Food",fuelPurchasedMillilitres=null)).snapshot
        s = Ledger.ingest(s,e.copy(sourceId="pending",minor=2000,status=Status.PENDING)).snapshot
        s = Ledger.ingest(s,e.copy(sourceId="othertrip",minor=10000,trip="Other")).snapshot
        val exported = FuelExports.build(s,"Hills").purchases.single()
        assertEquals(90000L,exported.netMinor)
        assertEquals(10000L,exported.purchasedMillilitres!!)
        assertEquals(id,exported.id)
        assertEquals(emptyList<FuelPurchase>(),FuelExports.build(s,"Empty").purchases)
    }
    @Test fun heatmapUsesOriginalPurchaseDateAndExcludesMoneyMovement() {
        val purchase = Evidence(Source.MANUAL,"p",Kind.PURCHASE,50000,party="Cafe",epochMillis=epoch,category="Food")
        var s = Ledger.ingest(Snapshot(), purchase).snapshot
        val id = s.entries.single().id
        s = Ledger.ingest(s,purchase.copy(sourceId="r",kind=Kind.REFUND,minor=10000,originalId=id,epochMillis=epoch+86400000L)).snapshot
        s = Ledger.ingest(s,purchase.copy(sourceId="b",kind=Kind.CARD_SETTLEMENT,epochMillis=epoch+86400000L)).snapshot
        val report = Insights.report(s,"INR",null,Period.WEEK,day.plusDays(1),ZoneOffset.UTC)
        assertEquals(40000L,report.recentDays.first{it.day==day}.minor)
        assertEquals(0L,report.recentDays.last().minor)
        assertEquals(1,report.spendingDays)
        assertEquals(40000L,report.recentDays.sumOf{it.minor})
    }
}
