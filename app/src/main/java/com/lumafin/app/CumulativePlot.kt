package com.lumafin.app

import com.lumafin.app.ledger.TrendBucket
import java.time.temporal.ChronoUnit

/** Bucket-end totals, not invented intraday payment times. The horizontal
 * axis uses elapsed days (including a shorter final bucket); the vertical
 * axis is anchored at zero. Exact minor units are retained until drawing. */
internal data class CumulativePoint(val elapsedDays: Long, val minor: Long)
internal object CumulativePlot {
    fun points(buckets: List<TrendBucket>): List<CumulativePoint> {
        if (buckets.isEmpty()) return emptyList()
        val start = buckets.first().from
        val result = mutableListOf(CumulativePoint(0L, 0L))
        for (bucket in buckets) {
            if (bucket.minor < 0L || bucket.through < bucket.from) return emptyList()
            val previous = result.last()
            val begins = ChronoUnit.DAYS.between(start, bucket.from)
            val ends = ChronoUnit.DAYS.between(start, bucket.through) + 1
            if (begins != previous.elapsedDays || ends <= begins) return emptyList()
            if (Long.MAX_VALUE - previous.minor < bucket.minor) return emptyList()
            result.add(CumulativePoint(ends, previous.minor + bucket.minor))
        }
        return result
    }
}
