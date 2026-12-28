package com.lumafin.app.ledger

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

data class Forecast(val recorded:Long,val expected:Long,val low:Long,val high:Long,val remainingDays:Int,val historicalMonths:Int)

/** Recorded spending projection only; not an assertion of account balance nor a
 * promise. Refuse sparse history. Compare complete historical calendar months,
 * blend median daily pace with elapsed current-month pace; bounds are observed
 * pace scenarios, not statistical confidence intervals. */
object SpendingForecast {
    fun estimate(s:Snapshot,currency:String,today:LocalDate,zone:ZoneId=ZoneId.systemDefault()):Forecast?=runCatching {
        val month=YearMonth.from(today)
        val elapsed=today.dayOfMonth
        val remaining=month.lengthOfMonth()-elapsed
        if(elapsed<7 || remaining==0)return null
        val current=Insights.report(s,currency,null,Period.THIS_MONTH,today,zone)
        if(current.totals.count<4 || current.spendingDays<3 || current.totals.net<=0)return null
        fun rate(total:Long,days:Int)=BigDecimal.valueOf(total).divide(BigDecimal.valueOf(days.toLong()),12,RoundingMode.HALF_UP)
        val historical=(1L..3L).map { back ->
            val m=month.minusMonths(back)
            val r=Insights.report(s,currency,null,Period.THIS_MONTH,m.atEndOfMonth(),zone)
            // At least eight purchases spread over six distinct days and both halves.
            if(r.totals.count<8||r.spendingDays<6||r.totals.net<=0||
                r.recentDays.none{it.day.dayOfMonth<=10&&it.minor>0}||
                r.recentDays.none{it.day.dayOfMonth>=21&&it.minor>0})return null
            rate(r.totals.net,m.lengthOfMonth())
        }.sorted()
        val pace=rate(current.totals.net,elapsed)
        val weight=BigDecimal.valueOf(elapsed.toLong()).divide(BigDecimal.valueOf(month.lengthOfMonth().toLong()),12,RoundingMode.HALF_UP)
        val expectedRate=historical[1].multiply(BigDecimal.ONE-weight).add(pace.multiply(weight))
        fun projected(daily:BigDecimal)=BigDecimal.valueOf(current.totals.net).add(daily.multiply(BigDecimal.valueOf(remaining.toLong())))
            .setScale(0,RoundingMode.HALF_UP).longValueExact()
        Forecast(current.totals.net,projected(expectedRate),projected(minOf(historical.first(),pace)),projected(maxOf(historical.last(),pace)),remaining,historical.size)
    }.getOrNull()
}
