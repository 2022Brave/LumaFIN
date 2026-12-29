package com.lumafin.app.ledger

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.ZoneId

data class Forecast(val recorded:Long,val expected:Long,val low:Long,val high:Long,val remainingDays:Int,val historicalMonths:Int)
data class CategoryForecast(val category:String,val forecast:Forecast,val budgetMinor:Long?)
data class ForecastBreakdown(val overall:Forecast,val categories:List<CategoryForecast>,val missingBudgetHistory:List<String>)

/** Recurring category estimates use each category's own three-month recorded
 * history, not proportional slices of the overall forecast. No extrapolation
 * for sparse history; ranges are observed pace scenarios, not probabilities. */
object SpendingForecast {
    fun estimate(s:Snapshot,currency:String,today:LocalDate,zone:ZoneId=ZoneId.systemDefault(),cycle:RecurringCycle=RecurringCycle()):Forecast?=
        breakdown(s,currency,today,zone,cycle)?.overall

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
            val r=Insights.report(s,currency,null,Period.CUSTOM,prior.end,zone,custom=prior)
            // Require actual observed spending near both ends of each previous period,
            // measured relative to its start (not calendar day-of-month).
            if(r.totals.count<8||r.spendingDays<6||r.totals.net<=0||
                r.recentDays.none{it.day<=prior.start.plusDays(9)&&it.minor>0}||
                r.recentDays.none{it.day>=prior.start.plusDays(20)&&it.minor>0})return null
            prior.days.toInt() to r
        }
        val weight=BigDecimal.valueOf(elapsed.toLong()).divide(BigDecimal.valueOf(length.toLong()),12,RoundingMode.HALF_UP)
        fun rate(total:Long,days:Int)=BigDecimal.valueOf(total).divide(BigDecimal.valueOf(days.toLong()),12,RoundingMode.HALF_UP)
        fun project(recorded:Long,past:List<Pair<Int,Long>>):Forecast{
            val rates=past.map{(days,net)->rate(net,days)}.sorted()
            val pace=rate(recorded,elapsed)
            val expectedRate=rates[1].multiply(BigDecimal.ONE-weight).add(pace.multiply(weight))
            fun projected(daily:BigDecimal)=BigDecimal.valueOf(recorded).add(daily.multiply(BigDecimal.valueOf(remaining.toLong())))
                .setScale(0,RoundingMode.HALF_UP).longValueExact()
            return Forecast(recorded,projected(expectedRate),projected(minOf(rates.first(),pace)),projected(maxOf(rates.last(),pace)),remaining,rates.size)
        }
        val overall=project(current.totals.net,historical.map{(days,r)->days to r.totals.net})
        val budgets=s.categoryBudgets.filter{it.currency==currency}.associate{it.category to it.limitMinor}
        val currentCategories=current.categories.associate{it.label to it.minor}
        val history=historical.map{(days,r)->days to r.categories.associate{it.label to it.minor}}
        val categories=(currentCategories.keys+budgets.keys).mapNotNull{category->
            val past=history.map{(days,amounts)->days to (amounts[category]?:0L)}
            // Category must have recorded net spending in each prior month AND
            // in the current month. Avoid inventing spending for dormant categories.
            val recorded=currentCategories[category]?:0L
            if(recorded<=0||past.any{it.second<=0})null
            else CategoryForecast(category,project(recorded,past),budgets[category])
        }.sortedWith(compareByDescending<CategoryForecast>{it.budgetMinor?.let{limit->it.forecast.expected>limit}==true}
            .thenByDescending{it.forecast.expected}.thenBy{it.category})
        ForecastBreakdown(overall,categories,budgets.keys.filter{category->categories.none{it.category==category}}.sorted())
    }.getOrNull()
}
