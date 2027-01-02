package com.lumafin.app.ledger

import java.math.BigInteger
import java.time.LocalDate
import java.time.ZoneId
import java.util.Currency

data class CategoryBudget(val category:String,val currency:String,val limitMinor:Long){
    init {
        require(category.isNotBlank() && category==category.trim() && category.length<=120 && limitMinor>0)
        require(Currency.getInstance(currency).defaultFractionDigits>=0)
    }
}
data class BudgetProgress(val budget:CategoryBudget,val spent:Long){
    val fraction get()=spent.toDouble()/budget.limitMinor
    val ringFraction get()=fraction.toFloat().coerceIn(0f,1f)
    val remainingMinor get()=(budget.limitMinor-spent).coerceAtLeast(0L)
    val overMinor get()=(spent-budget.limitMinor).coerceAtLeast(0L)
    val level:Int get()=when {
        spent>=budget.limitMinor -> 100
        BigInteger.valueOf(spent).multiply(BigInteger.valueOf(100))>=BigInteger.valueOf(budget.limitMinor).multiply(BigInteger.valueOf(80)) -> 80
        else -> 0
    }
}
/** Straight-line budget pacing is a planning comparator, not a forecast.
 * Use integer arithmetic for money; a short salary cycle is still exact. */
data class BudgetPace(val progress:BudgetProgress,val elapsedDays:Int,val cycleDays:Int,val plannedMinor:Long){
    val daysLeft get()=cycleDays-elapsedDays
    val aheadMinor get()=(progress.spent-plannedMinor).coerceAtLeast(0L)
    val remainingPerDay get()=if(daysLeft>0)progress.remainingMinor/daysLeft else null
}

object MonthlyBudgets {
    fun pace(s:Snapshot,currency:String,today:LocalDate,zone:ZoneId=ZoneId.systemDefault(),
             cycle:RecurringCycle=RecurringCycle()):List<BudgetPace>{
        val elapsed=cycle.elapsed(today).days.toInt()
        val length=cycle.containing(today).days.toInt()
        return progress(s,currency,today,zone,cycle).map{p->
            val planned=BigInteger.valueOf(p.budget.limitMinor).multiply(BigInteger.valueOf(elapsed.toLong()))
                .divide(BigInteger.valueOf(length.toLong())).longValueExact()
            BudgetPace(p,elapsed,length,planned)
        }.sortedWith(compareByDescending<BudgetPace>{it.aheadMinor}.thenBy{it.progress.budget.category})
    }

    fun save(s:Snapshot,category:String,currency:String,amount:Long?):Snapshot {
        require(category.isNotBlank() && category==category.trim() && category.length<=120)
        val budget=amount?.let{CategoryBudget(category,currency,it)}
        return s.copy(categoryBudgets=s.categoryBudgets.filterNot { it.category==category && it.currency==currency }+listOfNotNull(budget))
    }
    fun progress(s:Snapshot,currency:String,today:LocalDate,zone:ZoneId=ZoneId.systemDefault(),cycle:RecurringCycle=RecurringCycle()):List<BudgetProgress> {
        val categories=Insights.report(s,currency,null,Period.CUSTOM,today,zone,custom=cycle.elapsed(today)).categories.associate { it.label to it.minor }
        return s.categoryBudgets.filter { it.currency==currency }.map{BudgetProgress(it,categories[it.category]?:0L)}
            .sortedWith(compareByDescending<BudgetProgress>{it.level}.thenBy { it.budget.category })
    }
    /** Compare only confirmed net spending within the same month and currency.
     * Card settlements, transfers, failed/pending payments and linked adjustments
     * use the same accounting rules as the dashboard. */
    fun crossings(before:Snapshot,after:Snapshot,today:LocalDate,zone:ZoneId=ZoneId.systemDefault(),cycle:RecurringCycle=RecurringCycle()):List<BudgetProgress> =
        after.categoryBudgets.map { it.currency }.distinct().flatMap { currency ->
            val previous=progress(before,currency,today,zone,cycle).associateBy{it.budget.category}
            progress(after,currency,today,zone,cycle).filter{it.level> (previous[it.budget.category]?.level?:0)}
        }
}
