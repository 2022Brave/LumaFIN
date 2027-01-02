package com.lumafin.app.ledger

import org.junit.Assert.*
import org.junit.Test

class VehicleWireIntegrityTest {
    private val trip = VehicleTrip("car-1", 1700000000000, 1700000300000, 2400, 160, "Original")

    @Test fun integerFieldsRejectNumericStringsFractionsAndFloatingPointOverflow(){
        assertEquals(2400L, VehicleWireFields.integer(2400))
        assertEquals(1700000000000L, VehicleWireFields.integer(1700000000000L))
        for (bad in listOf(null, "2400", 2400.5, 2400.0, Double.POSITIVE_INFINITY,
            Double.NaN, 9.223372036854776E18, true)) {
            assertThrows(IllegalArgumentException::class.java) { VehicleWireFields.integer(bad) }
        }
        assertThrows(IllegalArgumentException::class.java) { VehicleWireFields.string(123) }
    }

    @Test fun fuelAcknowledgementRequiresExactBooleanAndTrip(){
        assertTrue(VehicleWireFields.fuelAcknowledged(true,"Road trip","Road trip"))
        assertFalse(VehicleWireFields.fuelAcknowledged("true","Road trip","Road trip"))
        assertFalse(VehicleWireFields.fuelAcknowledged(1,"Road trip","Road trip"))
        assertFalse(VehicleWireFields.fuelAcknowledged(true,"Other trip","Road trip"))
        assertFalse(VehicleWireFields.fuelAcknowledged(true,123,"123"))
        assertFalse(VehicleWireFields.fuelAcknowledged(null,null,"Road trip"))
    }

    @Test fun repeatedTelemetryPreservesLocalLabelAndDoesNotDoubleCount(){
        val local=trip.copy(label="My renamed trip")
        assertEquals(listOf(local), VehicleTrips.merge(listOf(local),listOf(trip,trip)))
        assertEquals(listOf(trip), VehicleTrips.merge(emptyList(),listOf(trip,trip)))
    }

    @Test fun conflictingIncomingTelemetryRejectsWholeBatch(){
        val later=trip.copy(id="car-2",startedAt=trip.endedAt,endedAt=trip.endedAt+1000)
        for (change in listOf(trip.copy(distanceMetres=2500),trip.copy(fuelMillilitres=null),
            trip.copy(endedAt=trip.endedAt+1000),trip.copy(source="Manual"))) {
            assertThrows(IllegalArgumentException::class.java) {
                VehicleTrips.merge(listOf(trip),listOf(later,change))
            }
            assertThrows(IllegalArgumentException::class.java) {
                VehicleTrips.merge(emptyList(),listOf(trip,change))
            }
        }
    }

    @Test fun corruptedExistingTripIDsAreNeverSilentlyDiscarded(){
        assertThrows(IllegalArgumentException::class.java) {
            VehicleTrips.merge(listOf(trip,trip.copy(distanceMetres=5000)),emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            VehicleTrips.merge(listOf(trip,trip),emptyList())
        }
    }

    @Test fun unknownFuelDoesNotBecomeZeroOrInventMileage(){
        val unknown=trip.copy(fuelMillilitres=null)
        assertNull(unknown.kilometresPerLitre)
        assertNull(VehicleTrips.merge(emptyList(),listOf(unknown)).single().fuelMillilitres)
        assertNull(trip.copy(fuelMillilitres=0).kilometresPerLitre)
        assertEquals(15.0,trip.kilometresPerLitre!!,0.00001)
    }
}
