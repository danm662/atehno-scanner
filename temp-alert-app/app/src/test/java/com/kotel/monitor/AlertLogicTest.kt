package com.kotel.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertLogicTest {
    private val cfg = AlertConfig(true, 80.0, true, 30.0, true, hysteresis = 1.0, repeatMinutes = 10)
    private val min = 60_000L

    @Test fun highRaisedOnceThenRepeatedThenCleared() {
        val l = AlertLogic()
        assertTrue(l.update(cfg, 50.0, true, 0).isEmpty())
        assertEquals(listOf(AlertEvent.Raised(AlertKind.HIGH, 80.5, false)), l.update(cfg, 80.5, true, 1 * min))
        assertTrue(l.update(cfg, 82.0, true, 5 * min).isEmpty())
        assertEquals(listOf(AlertEvent.Raised(AlertKind.HIGH, 83.0, true)), l.update(cfg, 83.0, true, 11 * min))
        // Inside hysteresis band: no clear, no reminder.
        assertTrue(l.update(cfg, 79.5, true, 30 * min).isEmpty())
        assertEquals(listOf(AlertEvent.Cleared(AlertKind.HIGH, 78.9)), l.update(cfg, 78.9, true, 31 * min))
    }

    @Test fun lowAlert() {
        val l = AlertLogic()
        assertEquals(listOf(AlertEvent.Raised(AlertKind.LOW, 29.0, false)), l.update(cfg, 29.0, true, 0))
        assertTrue(l.update(cfg, 30.5, true, min).isEmpty())
        assertEquals(listOf(AlertEvent.Cleared(AlertKind.LOW, 31.5)), l.update(cfg, 31.5, true, 2 * min))
    }

    @Test fun offlineDoesNotTouchTemperatureAlerts() {
        val l = AlertLogic()
        l.update(cfg, 85.0, true, 0)
        assertEquals(listOf(AlertEvent.Raised(AlertKind.OFFLINE, 20.0, false)), l.update(cfg, 20.0, false, min))
        assertTrue(l.isActive(AlertKind.HIGH))
        assertEquals(listOf(AlertEvent.Cleared(AlertKind.OFFLINE, 85.0)), l.update(cfg, 85.0, true, 2 * min))
    }

    @Test fun disabledAlertsNeverFire() {
        val off = cfg.copy(highEnabled = false, lowEnabled = false, offlineEnabled = false)
        val l = AlertLogic()
        assertTrue(l.update(off, 200.0, true, 0).isEmpty())
        assertTrue(l.update(off, -20.0, false, min).isEmpty())
    }

    @Test fun repeatZeroMeansOnce() {
        val l = AlertLogic()
        val once = cfg.copy(repeatMinutes = 0)
        assertEquals(1, l.update(once, 90.0, true, 0).size)
        assertTrue(l.update(once, 90.0, true, 120 * min).isEmpty())
    }

    @Test fun fastRiseAlert() {
        val c = cfg.copy(riseEnabled = true, riseDelta = 5.0, riseWindowMinutes = 10)
        val l = AlertLogic()
        assertTrue(l.update(c, 40.0, true, 0).isEmpty())
        assertTrue(l.update(c, 43.0, true, 3 * min).isEmpty())
        assertEquals(listOf(AlertEvent.Raised(AlertKind.RISING, 45.5, false)), l.update(c, 45.5, true, 6 * min))
        // 40.0 sample drops out of the 10-minute window; rise vs 43.0 is 2.5 -> clears (< delta/2 = 2.5 is false), stays
        assertTrue(l.update(c, 45.5, true, 12 * min).isEmpty())
        assertEquals(listOf(AlertEvent.Cleared(AlertKind.RISING, 45.6)), l.update(c, 45.6, true, 20 * min))
    }
}
