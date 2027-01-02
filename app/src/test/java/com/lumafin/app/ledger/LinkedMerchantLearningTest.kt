package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test

class LinkedMerchantLearningTest {
    private val ref="upi:123456789012"
    private val time=1_800_000_000_000L
    private fun purchase(id:String,party:String="Payment",source:Source=Source.SMS,
                         kind:Kind=Kind.PURCHASE,status:Status=Status.SETTLED,
                         category:String="Other",origin:CategoryOrigin=CategoryOrigin.UNSPECIFIED,
                         currency:String="INR")=
        Evidence(source,id,kind,50000,currency,party,epochMillis=time,status=status,
            reference=ref,category=category,categoryOrigin=origin,
            payment=PaymentMetadata(mode=PaymentMode.UPI,outgoing=true))

    @Test fun linkedOutgoingAlertCanLearnAfterMerchantIsIdentified(){
        val initial=purchase("bank")
        val first=Ledger.captureAlerts(Snapshot(),listOf(initial)).snapshot
        val originalId=first.entries.single().id
        val incoming=purchase("app","Example Kirana",Source.NOTIFICATION,Kind.UNKNOWN)
        val second=Ledger.captureAlerts(first,listOf(incoming)).snapshot
        val linked=second.entries.single()
        assertEquals(originalId,linked.id)
        assertEquals("Example Kirana",linked.canonical.party)
        assertEquals("Groceries",linked.canonical.category)
        assertEquals(CategoryOrigin.RULE,linked.canonical.categoryOrigin)
        assertEquals("Other",linked.evidence.last().category)
        assertEquals(initial,linked.evidence.first())
        assertEquals(50000L,Ledger.totals(second,"INR").net)
        assertEquals(second,Ledger.captureAlerts(second,listOf(incoming)).snapshot)
    }

    @Test fun explicitPreferenceOutranksNewMerchantRule(){
        val initial=purchase("bank")
        val preference=MerchantLearning.setPreference(Snapshot(),"Example Cafe","INR","Food").snapshot
        val first=Ledger.captureAlerts(preference,listOf(initial)).snapshot
        val incoming=purchase("app","Example Cafe",Source.NOTIFICATION,Kind.UNKNOWN)
        val second=Ledger.captureAlerts(first,listOf(incoming)).snapshot
        assertEquals("Food",second.entries.single().canonical.category)
        assertEquals(CategoryOrigin.PREFERENCE,second.entries.single().canonical.categoryOrigin)
        assertEquals(50000L,Ledger.totals(second,"INR").net)
    }

    @Test fun alwaysAskAndCurrencyIsolationSurviveLinking(){
        val preference=MerchantLearning.setPreference(Snapshot(),"Example Cafe","INR",null).snapshot
        val first=Ledger.captureAlerts(preference,listOf(purchase("bank"))).snapshot
        val incoming=purchase("app","Example Cafe",Source.NOTIFICATION,Kind.UNKNOWN)
        val second=Ledger.captureAlerts(first,listOf(incoming)).snapshot
        assertEquals("Other",second.entries.single().canonical.category)
        assertNull(MerchantLearning.suggest(preference,incoming))
        val foreign=MerchantLearning.suggest(preference,incoming.copy(currency="USD"))
        assertEquals("Coffee",foreign?.category)
        assertEquals(CategoryOrigin.RULE,foreign?.origin)
    }

    @Test fun pendingConfirmationCannotChangeSettledMerchantOrCategory(){
        val first=Ledger.ingest(Snapshot(),purchase("bank")).snapshot
        val incoming=purchase("pending","Example Cafe",Source.NOTIFICATION,status=Status.PENDING)
        val second=Ledger.ingest(first,incoming)
        assertEquals(Outcome.ATTACHED,second.outcome)
        assertEquals(first.entries.single().canonical,second.snapshot.entries.single().canonical)
        assertEquals(2,second.snapshot.entries.single().evidence.size)
    }

    @Test fun settledConfirmationCanClassifyPreviouslyPendingPurchase(){
        val first=Ledger.ingest(Snapshot(),purchase("bank",status=Status.PENDING)).snapshot
        val incoming=purchase("settled","Example Petrol Bunk",Source.NOTIFICATION)
        val second=Ledger.ingest(first,incoming)
        assertEquals(Outcome.ATTACHED,second.outcome)
        assertEquals(Status.SETTLED,second.snapshot.entries.single().canonical.status)
        assertEquals("Fuel",second.snapshot.entries.single().canonical.category)
        assertEquals(50000L,Ledger.totals(second.snapshot,"INR").net)
    }

    @Test fun userCorrectionsAndAlreadyCategorizedPurchaseAreNotReplaced(){
        val initial=purchase("bank","Example Cafe",category="Other",origin=CategoryOrigin.USER)
        val first=Ledger.ingest(Snapshot(),initial).snapshot
        val incoming=purchase("app","Example Cafe",Source.NOTIFICATION,category="Coffee",origin=CategoryOrigin.RULE)
        assertEquals("Other",Ledger.ingest(first,incoming).snapshot.entries.single().canonical.category)
        val existing=purchase("old","Example Cafe",category="Food",origin=CategoryOrigin.LEARNED)
        val other=Ledger.ingest(Snapshot(),existing).snapshot
        assertEquals("Food",Ledger.ingest(other,incoming).snapshot.entries.single().canonical.category)
    }

    @Test fun processorLabelsAndNormalizedPaymentHandlesCannotTeach(){
        for(party in listOf("Paytm Payments Bank","Cashfree Payments","BillDesk","Razorpay","ＣＲＥＤ",
            "Example＠upi","Customer１２３４５６")){
            assertFalse(party,MerchantLearning.learnable(party))
            assertNull(party,MerchantLearning.suggest(Snapshot(),purchase("x",party)))
        }
        assertTrue(MerchantLearning.learnable("Example Kirana"))
    }

    @Test fun localMerchantWordsNeedUnambiguousCategoryAndNeverChangePaymentPurpose(){
        val examples=mapOf("Example Kirana" to "Groceries","Example Petrol Bunk" to "Fuel",
            "Example Toll Gate" to "Tolls","Example Metro Rail" to "Transport",
            "Example Dental Clinic" to "Health","Example Mithai" to "Food")
        for((party,category) in examples) {
            assertEquals(category,MerchantLearning.suggest(Snapshot(),purchase("test",party))?.category)
        }
        assertNull(MerchantLearning.suggest(Snapshot(),purchase("test","Example Kirana Cafe")))
        val settlement=purchase("bill","Example Kirana",kind=Kind.CARD_SETTLEMENT)
        assertEquals(settlement,MerchantLearning.applyIncoming(Snapshot(),settlement))
        assertNull(MerchantLearning.suggest(Snapshot(),settlement))
    }

    @Test fun alwaysAskSuppressesAutomaticReceiptCategoryButPreservesExplicitChoice(){
        val preference=MerchantLearning.setPreference(Snapshot(),"Example Cafe","INR",null).snapshot
        val receipt=purchase("receipt","Example Cafe",Source.RECEIPT,
            category="Coffee",origin=CategoryOrigin.RULE)
        val applied=MerchantLearning.applyIncoming(preference,receipt)
        assertEquals(receipt.copy(category="Other",categoryOrigin=CategoryOrigin.UNSPECIFIED),applied)
        val userChoice=receipt.copy(category="Food",categoryOrigin=CategoryOrigin.USER)
        assertEquals(userChoice,MerchantLearning.applyIncoming(preference,userChoice))
        val foreign=receipt.copy(currency="USD")
        assertEquals(foreign,MerchantLearning.applyIncoming(preference,foreign))
    }

    @Test fun conflictingCorrectionsSuppressReceiptHintButPendingAndMovementDoNotTeach(){
        val food=purchase("manual1","Example Cafe",Source.MANUAL,category="Food",origin=CategoryOrigin.USER)
        val coffee=purchase("manual2","Example Cafe",Source.MANUAL,category="Coffee",origin=CategoryOrigin.USER)
        val history=Snapshot(entries=listOf(Entry("one",food,listOf(food)),Entry("two",coffee,listOf(coffee))))
        val receipt=purchase("receipt","Example Cafe",Source.RECEIPT,category="Coffee",origin=CategoryOrigin.RULE)
        assertEquals("Other",MerchantLearning.applyIncoming(history,receipt).category)
        assertEquals(receipt,MerchantLearning.applyIncoming(Snapshot(),receipt))
        val pending=food.copy(status=Status.PENDING)
        val settlement=coffee.copy(kind=Kind.CARD_SETTLEMENT)
        val irrelevant=Snapshot(entries=listOf(Entry("one",pending,listOf(pending)),Entry("two",settlement,listOf(settlement))))
        assertEquals(receipt,MerchantLearning.applyIncoming(irrelevant,receipt))
    }

    @Test fun manualFuelVolumeAndSettlementRemainUntouchedByPreference(){
        val preference=MerchantLearning.setPreference(Snapshot(),"Example Cafe","INR",null).snapshot
        val fuel=purchase("fuel","Example Cafe",Source.RECEIPT,category="Fuel",origin=CategoryOrigin.RULE)
            .copy(fuelPurchasedMillilitres=1000)
        assertEquals(fuel,MerchantLearning.applyIncoming(preference,fuel))
        val settlement=purchase("settlement","Example Cafe",Source.SMS,kind=Kind.CARD_SETTLEMENT,
            category="Coffee",origin=CategoryOrigin.RULE)
        assertEquals(settlement,MerchantLearning.applyIncoming(preference,settlement))
        val manual=fuel.copy(source=Source.MANUAL,fuelPurchasedMillilitres=null)
        assertEquals(manual,MerchantLearning.applyIncoming(preference,manual))
    }
}
