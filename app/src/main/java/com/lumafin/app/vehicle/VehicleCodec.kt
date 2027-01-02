package com.lumafin.app.vehicle

import com.lumafin.app.ledger.VehicleTrip
import com.lumafin.app.ledger.VehicleTrips
import com.lumafin.app.ledger.VehicleWireFields
import com.lumafin.app.ledger.FuelExport
import org.json.JSONArray
import org.json.JSONObject

object VehicleCodec {
    fun encode(trip: VehicleTrip) = JSONObject().apply {
        put("id", trip.id); put("startedAt", trip.startedAt); put("endedAt", trip.endedAt)
        put("distanceMetres", trip.distanceMetres); put("fuelMillilitres", trip.fuelMillilitres ?: JSONObject.NULL)
        put("label", trip.label); put("source", trip.source)
    }
    fun decode(j: JSONObject) = VehicleTrip(j.getString("id"), j.getLong("startedAt"), j.getLong("endedAt"),
        j.getLong("distanceMetres"), if (j.isNull("fuelMillilitres")) null else j.getLong("fuelMillilitres"),
        j.optString("label", ""), j.optString("source", "LumaOS"))
    fun encodeFuel(export: FuelExport): ByteArray = JSONObject().apply {
        put("protocol", "lumafin.fuel"); put("version", 2); put("trip", export.trip)
        put("purchases", JSONArray().apply { export.purchases.forEach { r -> put(JSONObject().apply {
            put("id", r.id); put("timestamp", r.timestamp); put("currency", r.currency)
            put("netMinor", r.netMinor); put("purchasedMillilitres", r.purchasedMillilitres ?: JSONObject.NULL)
        }) } })
    }.toString().toByteArray(Charsets.UTF_8).also { require(it.size in 1..262144) }
    // Keep the local archive decoder compatible; require exact types on the external wire.
    private fun decodeWire(j: JSONObject) = VehicleTrip(
        VehicleWireFields.string(j.get("id")),
        VehicleWireFields.integer(j.get("startedAt")),
        VehicleWireFields.integer(j.get("endedAt")),
        VehicleWireFields.integer(j.get("distanceMetres")),
        if (j.isNull("fuelMillilitres")) null else VehicleWireFields.integer(j.get("fuelMillilitres")),
        if (j.has("label")) VehicleWireFields.string(j.get("label")) else "",
        if (j.has("source")) VehicleWireFields.string(j.get("source")) else "LumaOS"
    )
    fun parseEnvelope(text: String, expectedFuelTrip: String? = null): List<VehicleTrip> {
        require(text.length <= 262144)
        val root = JSONObject(text)
        require(VehicleWireFields.string(root.get("protocol")) == "lumafin.vehicle" &&
            VehicleWireFields.integer(root.get("version")) == 1L)
        if (expectedFuelTrip != null) require(VehicleWireFields.fuelAcknowledged(
            root.opt("fuelAccepted"), root.opt("fuelTrip"), expectedFuelTrip))
        val trips = root.getJSONArray("trips")
        require(trips.length() <= 500)
        val decoded = (0 until trips.length()).map { decodeWire(trips.getJSONObject(it)).also { t -> require(t.source == "LumaOS") } }
        // Validate identities before showing an import preview. Repeated identical
        // telemetry is idempotent; contradictory duplicates fail the whole batch.
        return VehicleTrips.merge(emptyList(), decoded)
    }
}
