package com.lumafin.app.vehicle

import com.lumafin.app.ledger.VehicleTrip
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
    fun parseEnvelope(text: String): List<VehicleTrip> {
        require(text.length <= 262144)
        val root = JSONObject(text)
        require(root.getString("protocol") == "lumafin.vehicle" && root.getInt("version") == 1)
        val trips = root.getJSONArray("trips")
        require(trips.length() <= 500)
        return (0 until trips.length()).map { decode(trips.getJSONObject(it)).also { t -> require(t.source == "LumaOS") } }
    }
}
