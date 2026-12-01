package com.kotel.monitor

/**
 * "Я был у котла": after a visit the temperature must rise by [riseDelta] within [waitMinutes],
 * otherwise the boiler did not catch fire and the user is alerted.
 */
object VisitCheck {
    enum class Result { PENDING, ROSE, FAILED }

    /** Alerts that are expected right after loading the boiler and stay quiet during the grace period. */
    val QUIET_KINDS = setOf(AlertKind.LOW, AlertKind.RISING)

    /** True during [waitMinutes] after the last visit: cold start and fast heating are expected then. */
    fun inGrace(lastVisitAt: Long, now: Long, waitMinutes: Int): Boolean =
        lastVisitAt != 0L && now >= lastVisitAt && now - lastVisitAt < waitMinutes * 60_000L

    fun shouldSilence(kind: AlertKind, lastVisitAt: Long, now: Long, waitMinutes: Int): Boolean =
        kind in QUIET_KINDS && inGrace(lastVisitAt, now, waitMinutes)

    fun evaluate(
        visitTime: Long, visitTemp: Double, maxSinceVisit: Double,
        now: Long, waitMinutes: Int, riseDelta: Double,
    ): Result = when {
        maxSinceVisit - visitTemp >= riseDelta -> Result.ROSE
        now - visitTime >= waitMinutes * 60_000L -> Result.FAILED
        else -> Result.PENDING
    }
}
