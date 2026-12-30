package com.lumafin.app.ledger

import java.math.BigDecimal
import java.math.RoundingMode

/** What-if only: adjust future positive estimated spending, not recorded history. */
object ForecastScenario{
    fun adjusted(recorded:Long,expected:Long,changePercent:Int):Long?{
        if(recorded<0||expected<recorded||changePercent !in -25..25)return null
        return runCatching{
            val future=BigDecimal.valueOf(expected).subtract(BigDecimal.valueOf(recorded))
            BigDecimal.valueOf(recorded).add(future.multiply(BigDecimal.valueOf((100+changePercent).toLong())).movePointLeft(2))
                .setScale(0,RoundingMode.HALF_UP).longValueExact()
        }.getOrNull()
    }
}
