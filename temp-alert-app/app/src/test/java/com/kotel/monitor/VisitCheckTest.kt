package com.kotel.monitor

import org.junit.Assert.assertEquals
import org.junit.Test

class VisitCheckTest {
    private val min = 60_000L

    @Test fun pendingThenRose() {
        assertEquals(VisitCheck.Result.PENDING, VisitCheck.evaluate(0, 35.0, 36.0, 20 * min, 60, 3.0))
        assertEquals(VisitCheck.Result.ROSE, VisitCheck.evaluate(0, 35.0, 38.0, 25 * min, 60, 3.0))
    }

    @Test fun failsAfterWaitWithoutRise() {
        assertEquals(VisitCheck.Result.FAILED, VisitCheck.evaluate(0, 35.0, 36.5, 60 * min, 60, 3.0))
    }

    @Test fun riseCountsEvenIfItDroppedLater() {
        // Max since visit reached the target; current value no longer matters.
        assertEquals(VisitCheck.Result.ROSE, VisitCheck.evaluate(0, 35.0, 39.0, 70 * min, 60, 3.0))
    }

    @Test fun graceSilencesColdStartAndFastRiseOnly() {
        val visit = 1_000_000L
        assertEquals(true, VisitCheck.shouldSilence(AlertKind.LOW, visit, visit + 30 * min, 60))
        assertEquals(true, VisitCheck.shouldSilence(AlertKind.RISING, visit, visit + 59 * min, 60))
        assertEquals(false, VisitCheck.shouldSilence(AlertKind.HIGH, visit, visit + 10 * min, 60))
        assertEquals(false, VisitCheck.shouldSilence(AlertKind.OFFLINE, visit, visit + 10 * min, 60))
        assertEquals(false, VisitCheck.shouldSilence(AlertKind.LOW, visit, visit + 61 * min, 60))
        assertEquals(false, VisitCheck.shouldSilence(AlertKind.LOW, 0, 30 * min, 60))
    }
}
