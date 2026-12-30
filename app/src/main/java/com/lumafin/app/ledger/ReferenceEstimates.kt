package com.lumafin.app.ledger

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

/** Supplemental math only. These types cannot create ledger evidence. */
data class ReferenceRate(val base:String,val date:LocalDate,val rate:BigDecimal){
    init {
        require(base in ReferenceEstimates.currencies)
        require(rate.signum()>0 && rate.scale() in -8..16 && rate <= BigDecimal("1000000"))
    }
    fun inr(amount:BigDecimal):Long{
        require(amount.signum()>=0 && amount<=BigDecimal("1000000000"))
        return amount.multiply(rate).movePointRight(2).setScale(0,RoundingMode.HALF_UP).longValueExact()
    }
}
data class TripEstimate(val litres:BigDecimal,val costMinor:Long,val costPerKmMinor:Long)
object ReferenceEstimates {
    val currencies=listOf("USD","EUR","GBP","AED","SGD","JPY","CAD","AUD","THB","CHF")
    fun number(raw:String):BigDecimal?=raw.takeIf{it.matches(Regex("[0-9]{1,9}(?:\\.[0-9]{1,3})?"))}?.toBigDecimalOrNull()
    fun trip(distance:BigDecimal,efficiency:BigDecimal,price:BigDecimal):TripEstimate {
        require(distance>BigDecimal.ZERO&&distance<=BigDecimal("100000")&&efficiency>BigDecimal.ZERO&&efficiency<=BigDecimal("200")&&price>BigDecimal.ZERO&&price<=BigDecimal("10000"))
        val litres=distance.divide(efficiency,10,RoundingMode.HALF_UP)
        val cost=distance.multiply(price).movePointRight(2).divide(efficiency,0,RoundingMode.HALF_UP).longValueExact()
        return TripEstimate(litres.setScale(2,RoundingMode.HALF_UP),cost,
            price.movePointRight(2).divide(efficiency,0,RoundingMode.HALF_UP).longValueExact())
    }
}
