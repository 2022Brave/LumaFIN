package com.lumafin.app.ledger

/** Explicit, bounded session; no GPS collection. Historical receipts without a
 * payment timestamp are never guessed to be part of the active trip. */
data class ActiveTrip(val trip: String, val currency: String, val startedAt: Long, val endsAt: Long) {
    init { require(trip.isNotBlank() && trip.length <= 120 && startedAt >= 0 && endsAt > startedAt) }
}
object ActiveTrips {
    const val DAY = 86_400_000L
    fun start(s: Snapshot, trip: String, currency: String, now: Long, days: Int): Snapshot {
        require(days in 1..7 && s.budgets.any { it.trip == trip && it.currency == currency }) { "Choose a saved trip budget" }
        return s.copy(activeTrip = ActiveTrip(trip, currency, now, Math.addExact(now, days * DAY)))
    }
    fun stop(s: Snapshot) = s.copy(activeTrip = null)
    fun tag(s: Snapshot, e: Evidence, hasPaymentTime: Boolean): Evidence {
        val trip = s.activeTrip ?: return e
        if (!hasPaymentTime || !e.kind.expense || e.status != Status.SETTLED || e.currency != trip.currency ||
            e.trip.isNotBlank() || e.epochMillis !in trip.startedAt until trip.endsAt) return e
        return e.copy(trip = trip.trip)
    }
}
