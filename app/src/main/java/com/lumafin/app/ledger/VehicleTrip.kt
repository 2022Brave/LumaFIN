package com.lumafin.app.ledger

/** Completed telemetry only, not a financial transaction. Values are integer SI
 * units to avoid rounding and ZIP/JSON NaN issues. Fuel is nullable if not measured. */
data class VehicleTrip(
    val id: String, val startedAt: Long, val endedAt: Long, val distanceMetres: Long,
    val fuelMillilitres: Long?, val label: String = "", val source: String = "LumaOS"
) {
    init {
        require(id.matches(Regex("[A-Za-z0-9._:-]{1,100}")))
        require(startedAt > 0 && endedAt >= startedAt && endedAt - startedAt <= 31L * 86400000L)
        require(distanceMetres in 0..100_000_000L)
        require(fuelMillilitres == null || fuelMillilitres in 0..10_000_000L)
        require(label.length <= 120 && source in listOf("LumaOS", "Manual"))
    }
    val kilometre: Double get() = distanceMetres / 1000.0
    val kilometresPerLitre: Double? get() = fuelMillilitres?.takeIf { it > 0 && distanceMetres > 0 }
        ?.let { distanceMetres.toDouble() / it }
}
object VehicleTrips {
    /** Same ID + changed telemetry is a conflict, not a second journey. */
    fun merge(existing: List<VehicleTrip>, incoming: List<VehicleTrip>): List<VehicleTrip> {
        val merged = existing.associateBy { it.id }.toMutableMap()
        incoming.forEach { trip ->
            val previous = merged[trip.id]
            if (previous != null) require(previous.copy(label = trip.label) == trip) { "Conflicting trip ID" }
            else merged[trip.id] = trip
        }
        return merged.values.sortedByDescending { it.startedAt }
    }
}
