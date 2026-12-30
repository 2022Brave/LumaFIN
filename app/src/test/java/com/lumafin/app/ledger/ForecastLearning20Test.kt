package com.lumafin.app.ledger

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class ForecastLearning20Test {
    private val zone=ZoneId.of("UTC")
    private val today=LocalDate.of(2026,12,20)
    private fun evidence(id:String,date:LocalDate,minor:Long=10000,party:String="Example Cafe",
                         category:String="Food",kind:Kind=Kind.PURCHASE,source:Source=Source.SMS,
                         origin:CategoryOrigin=CategoryOrigin.UNSPECIFIED,currency:String="INR")=
        Evidence(source,id,kind,minor,currency,party=party,epochMillis=date.atStartOfDay(zone).toInstant().toEpochMilli(),
            category=category,categoryOrigin=origin)
    private fun entry(e:Evidence)=Entry(e.sourceId,e,listOf(e))

    @Test fun previewIsSeparateFromHistoryModelAndIgnoresRepayments(){
        val purchases=listOf(1,4,7,10).map{d->entry(evidence("p$d",today.withDayOfMonth(d)))}
        val bill=entry(evidence("bill",today,500000,kind=Kind.CARD_SETTLEMENT))
        val s=Snapshot(entries=purchases+bill)
        assertNull(SpendingForecast.estimate(s,"INR",today,zone))
        val preview=SpendingForecast.pacePreview(s,"INR",today,zone)!!
        assertEquals(40000L,preview.recorded)
        assertEquals(62000L,preview.currentPace)
        assertEquals(40000L,preview.recentPace)
        assertEquals(11,preview.remainingDays)
        assertNull(SpendingForecast.pacePreview(s,"USD",today,zone))
        assertNull(SpendingForecast.pacePreview(s,"INR",today.withDayOfMonth(6),zone))
        assertEquals(500L,SpendingForecast.budgetHeadroomPerDay(45000,40000,10)!!)
        assertEquals(0L,SpendingForecast.budgetHeadroomPerDay(39000,40000,10)!!)
    }
    @Test fun frontLoadedPriorCyclesUseEquivalentRemainingPeriod(){
        val list=mutableListOf<Entry>()
        for(back in 1L..3L){
            val month=today.minusMonths(back)
            for(d in listOf(1,4,7,10,15,21,24,27)){
                list+=entry(evidence("h$back-$d",month.withDayOfMonth(d),if(d<=10)100000 else 10000))
            }
        }
        listOf(1,4,7,10).forEach{d->list+=entry(evidence("c$d",today.withDayOfMonth(d),10000))}
        val s=Snapshot(entries=list)
        val projection=SpendingForecast.breakdown(s,"INR",today,zone)!!
        assertTrue(projection.overall.expected in 40001L..80000L)
        assertTrue(projection.overall.low<=projection.overall.expected&&projection.overall.expected<=projection.overall.high)
        assertEquals(projection.overall,projection.categories.single().forecast)
    }
    @Test fun safeTypographyVariantsLearnButConflictingOrDifferentBusinessesDoNot(){
        val original=evidence("a",today.minusDays(3),party="Example–Cafe",category="Coffee",origin=CategoryOrigin.USER)
        val s=Snapshot(entries=listOf(entry(original)))
        val incoming=evidence("b",today,party="Example-Cafe",category="Other")
        assertEquals("Coffee",MerchantLearning.apply(s,incoming).category)
        assertEquals(CategoryOrigin.RULE,MerchantLearning.suggest(s,incoming.copy(party="Different Cafe branch"))?.origin)
        assertNull(MerchantLearning.suggest(s,incoming.copy(party="Paytm")))
        val conflicting=entry(original.copy(sourceId="c",party="Example-Cafe",category="Parking"))
        assertNull(MerchantLearning.suggest(s.copy(entries=s.entries+conflicting),incoming))
        val blocked=MerchantLearning.setPreference(s,"Example–Cafe","INR",null).snapshot
        assertNull(MerchantLearning.suggest(blocked,incoming))
    }
    @Test fun newReceiptPreferenceOutranksHintButManualAndFuelVolumeStayIntact(){
        val expense=evidence("a",today,party="Example Cafe",category="Food",source=Source.RECEIPT)
        val s=MerchantLearning.setPreference(Snapshot(),expense.party,"INR","Coffee").snapshot
        assertEquals("Coffee",MerchantLearning.applyIncoming(s,expense).category)
        assertEquals("Food",MerchantLearning.applyIncoming(s,expense.copy(source=Source.MANUAL)).category)
        assertEquals("Food",MerchantLearning.applyIncoming(s,expense.copy(categoryOrigin=CategoryOrigin.USER)).category)
        val fuel=expense.copy(category="Fuel",fuelPurchasedMillilitres=5000)
        assertEquals(fuel,MerchantLearning.applyIncoming(s,fuel))
        assertEquals(expense,MerchantLearning.applyIncoming(Snapshot(),expense))
    }
    @Test fun bulkLearningMatchesIndividualSuggestionsWithoutChangingTotals(){
        // A neutral merchant name isolates learned, currency-specific choices
        // from global keyword rules (e.g. "cafe" always suggests Coffee).
        val manual=evidence("a",today.minusDays(2),party="Example–Corner",category="Coffee",origin=CategoryOrigin.USER)
        val pending=evidence("b",today,party="Example-Corner",category="Other")
        val otherCurrency=pending.copy(sourceId="c",currency="USD")
        val s=Snapshot(entries=listOf(entry(manual),entry(pending),entry(otherCurrency)))
        val learned=pending.copy(category="Coffee",categoryOrigin=CategoryOrigin.LEARNED)
        assertEquals(learned,MerchantLearning.apply(s,pending))
        assertEquals(otherCurrency,MerchantLearning.apply(s,otherCurrency))
        assertEquals(mapOf("b" to learned),MerchantLearning.bulkUncategorized(s))
        val result=Ledger.categorizeExisting(s).snapshot
        assertEquals(1,Ledger.autoCategoryCount(s))
        assertEquals(Ledger.totals(s,"INR"),Ledger.totals(result,"INR"))
        assertEquals(Ledger.totals(s,"USD"),Ledger.totals(result,"USD"))
        assertEquals(otherCurrency,result.entries.last().canonical)
    }
    @Test fun currencySpecificLearningDoesNotDisableGlobalMerchantRules(){
        val corrected=evidence("a",today.minusDays(2),party="Example–Cafe",category="Chai",origin=CategoryOrigin.USER)
        val inr=evidence("b",today,party="Example-Cafe",category="Other")
        val usd=inr.copy(sourceId="c",currency="USD")
        val s=Snapshot(entries=listOf(entry(corrected),entry(inr),entry(usd)))
        val learned=inr.copy(category="Chai",categoryOrigin=CategoryOrigin.LEARNED)
        val byRule=usd.copy(category="Coffee",categoryOrigin=CategoryOrigin.RULE)
        assertEquals(learned,MerchantLearning.apply(s,inr))
        assertEquals(byRule,MerchantLearning.apply(s,usd))
        assertEquals(mapOf("b" to learned,"c" to byRule),MerchantLearning.bulkUncategorized(s))
        assertEquals(2,Ledger.autoCategoryCount(s))
        val result=Ledger.categorizeExisting(s).snapshot
        assertEquals(corrected,result.entries.first().canonical)
        assertEquals(learned,result.entries[1].canonical)
        assertEquals(byRule,result.entries[2].canonical)
        for(currency in listOf("INR","USD"))assertEquals(Ledger.totals(s,currency),Ledger.totals(result,currency))
    }
}
