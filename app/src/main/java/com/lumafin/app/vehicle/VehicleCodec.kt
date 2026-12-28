package com.lumafin.app.vehicle

import com.lumafin.app.ledger.VehicleTrip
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
    fun parseEnvelope(text: String, expectedFuelTrip: String? = null): List<VehicleTrip> {
        require(text.length <= 262144)
        val root = JSONObject(text)
        require(root.getString("protocol") == "lumafin.vehicle" && root.getInt("version") == 1)
        if (expectedFuelTrip != null) require(root.optBoolean("fuelAccepted", false) && root.optString("fuelTrip") == expectedFuelTrip)
        val trips = root.getJSONArray("trips")
        require(trips.length() <= 500)
        return (0 until trips.length()).map { decode(trips.getJSONObject(it)).also { t -> require(t.source == "LumaOS") } }
    }
}
