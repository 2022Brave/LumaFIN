package com.lumafin.app.ledger

import java.util.Currency

data class FuelPurchase(val id: String, val timestamp: Long, val currency: String, val netMinor: Long, val purchasedMillilitres: Long?) {
    init {
        require(id.matches(Regex("[A-Za-z0-9._:-]{1,100}")) && timestamp >= 0 && netMinor >= 0)
        require(Currency.getInstance(currency).defaultFractionDigits in 0..3)
        require(purchasedMillilitres == null || purchasedMillilitres in 1L..10_000_000L)
    }
}
data class FuelExport(val trip: String, val purchases: List<FuelPurchase>) {
    init {
        require(trip.isNotBlank() && trip == trip.trim() && trip.length <= 120)
        require(purchases.size <= 500 && purchases.map { it.id }.distinct().size == purchases.size)
    }
}
/** Only named-trip, settled fuel purchases; never account info, receipts, references,
 * merchant names, other categories, pending alerts or unlinked refunds. */
object FuelExports {
    fun build(snapshot: Snapshot, trip: String): FuelExport {
        val adjustments = mutableMapOf<String, Long>()
        snapshot.entries.forEach { entry ->
            val a = entry.canonical
            if (a.kind.adjustment && a.status == Status.SETTLED && a.originalId != null)
                adjustments[a.originalId] = Math.addExact(adjustments[a.originalId] ?: 0L, a.minor)
        }
        return FuelExport(trip, snapshot.entries.filter { entry ->
            val e = entry.canonical
            e.kind.expense && e.status == Status.SETTLED && e.trip == trip && e.category.equals("Fuel", true)
        }.map { entry ->
            val e = entry.canonical
            FuelPurchase(entry.id, e.epochMillis, e.currency, e.minor - (adjustments[entry.id] ?: 0L),
                e.fuelPurchasedMillilitres)
        }.sortedByDescending { it.timestamp })
    }
}
