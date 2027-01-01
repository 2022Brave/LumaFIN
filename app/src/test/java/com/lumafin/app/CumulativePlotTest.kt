package com.lumafin.app

import com.lumafin.app.ledger.TrendBucket
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CumulativePlotTest {
    private val start = LocalDate.of(2026, 12, 7)
    private fun bucket(from: Long, through: Long, amount: Long) =
        TrendBucket(start.plusDays(from), start.plusDays(through), amount)

    @Test fun partialBucketUsesRealDurationAndExactMinorUnits() {
        assertEquals(
            listOf(CumulativePoint(0, 0), CumulativePoint(3, 50001), CumulativePoint(6, 50001), CumulativePoint(7, 50100)),
            CumulativePlot.points(listOf(bucket(0, 2, 50001), bucket(3, 5, 0), bucket(6, 6, 99)))
        )
    }

    @Test fun zeroAndSingleDayDoNotInventSpending() {
        assertEquals(listOf(CumulativePoint(0, 0), CumulativePoint(1, 0)),
            CumulativePlot.points(listOf(bucket(0, 0, 0))))
        assertTrue(CumulativePlot.points(emptyList()).isEmpty())
    }

    @Test fun rejectsOverlappingMissingOrNegativeBucketsAndOverflow() {
        assertTrue(CumulativePlot.points(listOf(bucket(0, 1, 20), bucket(1, 2, 30))).isEmpty())
        assertTrue(CumulativePlot.points(listOf(bucket(0, 1, 20), bucket(3, 3, 30))).isEmpty())
        assertTrue(CumulativePlot.points(listOf(bucket(0, 0, -1))).isEmpty())
        assertTrue(CumulativePlot.points(listOf(bucket(0, 0, Long.MAX_VALUE), bucket(1, 1, 1))).isEmpty())
    }
}
