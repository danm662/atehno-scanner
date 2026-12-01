package com.kotel.monitor

/**
 * "Я был у котла": after a visit the temperature must rise by [riseDelta] within [waitMinutes],
 * otherwise the boiler did not catch fire and the user is alerted.
 */
object VisitCheck {
    enum class Result { PENDING, ROSE, FAILED }

    fun evaluate(
        visitTime: Long, visitTemp: Double, maxSinceVisit: Double,
        now: Long, waitMinutes: Int, riseDelta: Double,
    ): Result = when {
        maxSinceVisit - visitTemp >= riseDelta -> Result.ROSE
        now - visitTime >= waitMinutes * 60_000L -> Result.FAILED
        else -> Result.PENDING
    }
}
