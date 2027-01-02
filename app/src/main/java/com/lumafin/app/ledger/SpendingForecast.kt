package com.lumafin.app.ledger

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.ZoneId

data class Forecast(val recorded:Long,val expected:Long,val low:Long,val high:Long,val remainingDays:Int,val historicalMonths:Int)
data class CategoryForecast(val category:String,val forecast:Forecast,val budgetMinor:Long?)
data class ForecastBreakdown(val overall:Forecast,val categories:List<CategoryForecast>,val missingBudgetHistory:List<String>)
data class ForecastReplay(val cycles:Int,val meanAbsoluteError:Long,val withinScenarioRange:Int)
data class PacePreview(val recorded:Long,val currentPace:Long,val recentPace:Long,val remainingDays:Int,val observedDays:Int)

/** Forecasts use confirmed net spending, same-currency and selected recurring
 * cycles. Historical remaining-cycle pace addresses front-loaded recurring bills.
 * A separately labeled current-pace scenario is available for newer ledgers. */
object SpendingForecast {
    private fun daily(total:Long,days:Int)=BigDecimal.valueOf(total).divide(BigDecimal.valueOf(days.toLong()),12,RoundingMode.HALF_UP)
    private fun projected(recorded:Long,rate:BigDecimal,remaining:Int)=BigDecimal.valueOf(recorded)
        .add(rate.multiply(BigDecimal.valueOf(remaining.toLong()))).setScale(0,RoundingMode.HALF_UP).longValueExact()

    fun estimate(s:Snapshot,currency:String,today:LocalDate,zone:ZoneId=ZoneId.systemDefault(),cycle:RecurringCycle=RecurringCycle()):Forecast?=
        breakdown(s,currency,today,zone,cycle)?.overall

    /** Not a forecast or confidence interval, and not available for sparse activity. */
    fun pacePreview(s:Snapshot,currency:String,today:LocalDate,zone:ZoneId=ZoneId.systemDefault(),
                    cycle:RecurringCycle=RecurringCycle()):PacePreview?=runCatching {
        val elapsed=cycle.elapsed(today).days.toInt()
        val remaining=cycle.containing(today).days.toInt()-elapsed
        if(elapsed<7||remaining<=0)return null
        val report=Insights.report(s,currency,null,Period.CUSTOM,today,zone,custom=cycle.elapsed(today))
        val recorded=report.totals.net
        if(report.totals.count<4||report.spendingDays<3||recorded<=0)return null
        val recent=report.recentDays.takeLast(7)
        if(recent.size<7)return null
        val recentNet=recent.fold(0L){sum,day->Math.addExact(sum,day.minor)}
        PacePreview(recorded,projected(recorded,daily(recorded,elapsed),remaining),
            projected(recorded,daily(recentNet,7),remaining),remaining,elapsed)
    }.getOrNull()

    private data class History(val full:InsightReport,val remaining:InsightReport,val remainingDays:Int)

    fun breakdown(s:Snapshot,currency:String,today:LocalDate,zone:ZoneId=ZoneId.systemDefault(),cycle:RecurringCycle=RecurringCycle()):ForecastBreakdown?=runCatching {
        val range=cycle.containing(today)
        val elapsed=cycle.elapsed(today).days.toInt()
        val length=range.days.toInt()
        val remaining=length-elapsed
        if(elapsed<7 || remaining==0)return null
        val current=Insights.report(s,currency,null,Period.CUSTOM,today,zone,custom=cycle.elapsed(today))
        if(current.totals.count<4 || current.spendingDays<3 || current.totals.net<=0)return null
        var prior=range
        val historical=(1..3).map {
            prior=cycle.previous(prior)
            val r=Insights.report(s,currency,null,Period.CUSTOM,today,zone,custom=prior)
            // Require observed purchases across the previous period; cannot
            // infer missing bank data or that an empty day was a zero-spend day.
            if(r.totals.count<8||r.spendingDays<6||r.totals.net<=0||
                r.recentDays.none{it.day<=prior.start.plusDays(9)&&it.minor>0}||
                r.recentDays.none{it.day>=prior.start.plusDays(20)&&it.minor>0})return null
            // Match the same fraction of each complete cycle, including short
            // months and salary dates clamped to the last day of the month.
            val priorDays=prior.days.toInt()
            val aligned=(elapsed*priorDays/length).coerceIn(1,priorDays-1)
            val tail=DateRange(prior.start.plusDays(aligned.toLong()),prior.end)
            History(r,Insights.report(s,currency,null,Period.CUSTOM,today,zone,custom=tail),tail.days.toInt())
        }
        val weight=BigDecimal.valueOf(elapsed.toLong()).divide(BigDecimal.valueOf(length.toLong()),12,RoundingMode.HALF_UP)
        fun project(recorded:Long,past:List<Pair<Int,Long>>):Forecast{
            val rates=past.map{(days,net)->daily(net,days)}.sorted()
            val pace=daily(recorded,elapsed)
            val expectedRate=rates[1].multiply(BigDecimal.ONE-weight).add(pace.multiply(weight))
            return Forecast(recorded,projected(recorded,expectedRate,remaining),
                projected(recorded,minOf(rates.first(),pace),remaining),
                projected(recorded,maxOf(rates.last(),pace),remaining),remaining,rates.size)
        }
        val overall=project(current.totals.net,historical.map{it.remainingDays to it.remaining.totals.net})
        val budgets=s.categoryBudgets.filter{it.currency==currency}.associate{it.category to it.limitMinor}
        val currentCategories=current.categories.associate{it.label to it.minor}
        val categories=(currentCategories.keys+budgets.keys).mapNotNull{category->
            val recorded=currentCategories[category]?:0L
            // A dormant or unobserved category gets no modelled spending.
            if(recorded<=0||historical.any{h->h.full.categories.none{it.label==category&&it.minor>0}})null
            else CategoryForecast(category,project(recorded,historical.map{h->
                h.remainingDays to (h.remaining.categories.firstOrNull{it.label==category}?.minor?:0L)
            }),budgets[category])
        }.sortedWith(compareByDescending<CategoryForecast>{it.budgetMinor?.let{limit->it.forecast.expected>limit}==true}
            .thenByDescending{it.forecast.expected}.thenBy{it.category})
        ForecastBreakdown(overall,categories,budgets.keys.filter{category->categories.none{it.category==category}}.sorted())
    }.getOrNull()

    /** Retrospective replay using today's ledger and transaction-date cutoffs,
     * not historical ledger snapshots. Later dated transactions/returns cannot
     * enter the replay. Corrections made since then may still affect results.
     * At most two completed cycles, at matching elapsed fractions. */
    fun replay(s:Snapshot,currency:String,today:LocalDate,zone:ZoneId=ZoneId.systemDefault(),
               cycle:RecurringCycle=RecurringCycle()):ForecastReplay?=runCatching {
        val current=cycle.containing(today)
        val elapsed=cycle.elapsed(today).days
        if(elapsed<7||elapsed>=current.days)return null
        var target=current
        var count=0
        var covered=0
        var absoluteError=java.math.BigInteger.ZERO
        repeat(2){
            target=cycle.previous(target)
            val days=(elapsed*target.days/current.days).coerceAtMost(target.days-1)
            if(days<7)return@repeat
            val cutoff=target.start.plusDays(days-1)
            val estimate=estimate(s,currency,cutoff,zone,cycle)?:return@repeat
            val actual=Insights.report(s,currency,null,Period.CUSTOM,target.end,zone,custom=target)
            if(actual.totals.count<8||actual.spendingDays<6||
                actual.recentDays.none{it.day<=target.start.plusDays(9)&&it.minor>0}||
                actual.recentDays.none{it.day>=target.start.plusDays(20)&&it.minor>0})return@repeat
            val observed=actual.totals.net
            absoluteError=absoluteError.add(java.math.BigInteger.valueOf(estimate.expected)
                .subtract(java.math.BigInteger.valueOf(observed)).abs())
            if(observed in estimate.low..estimate.high)covered++
            count++
        }
        if(count==0)null else ForecastReplay(count,BigDecimal(absoluteError)
            .divide(BigDecimal.valueOf(count.toLong()),0,RoundingMode.HALF_UP).longValueExact(),covered)
    }.getOrNull()

    /** Available headroom per remaining calendar day; never a guarantee or a recommendation to spend. */
    fun budgetHeadroomPerDay(limit:Long,recorded:Long,remaining:Int):Long? =
        if(limit<=0||recorded<0||remaining<=0)null else (limit-recorded).coerceAtLeast(0L)/remaining
}
