package com.kotel.monitor

import kotlin.math.min

/** Cooling forecast: how fast the boiler cools and when it reaches a temperature. */
object Forecast {
    /**
     * Slope in °C per minute (least squares) over the last [windowMin] minutes.
     * Null when there is too little data (fewer than 3 points or under 5 minutes of span).
     */
    fun rate(times: List<Long>, temps: List<Double>, now: Long, windowMin: Int = 20): Double? {
        val from = now - windowMin * 60_000L
        val idx = times.indices.filter { times[it] >= from }
        if (idx.size < 3) return null
        val span = times[idx.last()] - times[idx.first()]
        if (span < 5 * 60_000L) return null
        val xs = idx.map { (times[it] - times[idx.first()]) / 60_000.0 }
        val ys = idx.map { temps[it] }
        val mx = xs.average()
        val my = ys.average()
        var num = 0.0
        var den = 0.0
        for (i in xs.indices) {
            num += (xs[i] - mx) * (ys[i] - my)
            den += (xs[i] - mx) * (xs[i] - mx)
        }
        return if (den == 0.0) null else num / den
    }

    /** Minutes until [target] at the current cooling [rate], or null if not cooling towards it. */
    fun minutesTo(current: Double, target: Double, rate: Double?): Double? =
        if (rate != null && rate < 0 && current > target) (current - target) / -rate else null
}

/**
 * Decides when to say "пора подбросить дрова": once per burn, when the boiler is cooling and will reach
 * [target] within [leadMinutes] (or is already below it). Re-arms after the temperature rises again.
 */
class RefuelLogic {
    private var notified = false
    private var minSince = Double.MAX_VALUE

    fun reset() {
        notified = false
        minSince = Double.MAX_VALUE
    }

    fun update(temp: Double, rate: Double?, target: Double, leadMinutes: Int): Boolean {
        if (notified) {
            minSince = min(minSince, temp)
            if (temp - minSince >= REARM_RISE) reset()
            return false
        }
        if (rate == null || rate > -MIN_COOLING) return false
        val eta = Forecast.minutesTo(temp, target, rate)
        if (temp <= target || (eta != null && eta <= leadMinutes)) {
            notified = true
            minSince = temp
            return true
        }
        return false
    }

    companion object {
        /** Cooling slower than this (°C/min) is treated as stable. */
        const val MIN_COOLING = 0.03
        const val REARM_RISE = 3.0
    }
}
