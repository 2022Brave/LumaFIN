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
        require(existing.distinctBy { it.id }.size == existing.size) { "Duplicate stored trip ID" }
        val merged = existing.associateBy { it.id }.toMutableMap()
        incoming.forEach { trip ->
            val previous = merged[trip.id]
            if (previous != null) require(previous.copy(label = trip.label) == trip) { "Conflicting trip ID" }
            else merged[trip.id] = trip
        }
        return merged.values.sortedByDescending { it.startedAt }
    }
}

// The JSON wire format uses integer SI units and a strict Boolean acknowledgement.
// Android JSONObject.getLong/getInt can otherwise truncate doubles or parse strings.
internal object VehicleWireFields {
    fun integer(value: Any?): Long = when (value) {
        is Int -> value.toLong()
        is Long -> value
        else -> throw IllegalArgumentException("Expected integer vehicle field")
    }
    fun string(value: Any?): String = value as? String
        ?: throw IllegalArgumentException("Expected text vehicle field")
    fun fuelAcknowledged(accepted: Any?, trip: Any?, expected: String): Boolean =
        accepted == true && trip is String && trip == expected
}
