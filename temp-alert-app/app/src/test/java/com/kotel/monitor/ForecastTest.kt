package com.kotel.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForecastTest {
    private val min = 60_000L

    @Test fun rateOfSteadyCooling() {
        val times = (0..10).map { it * 2 * min }
        val temps = times.map { 70.0 - 0.5 * (it / min) } // -0.5 °C per minute
        assertEquals(-0.5, Forecast.rate(times, temps, times.last())!!, 1e-9)
        assertEquals(40.0, Forecast.minutesTo(60.0, 40.0, -0.5)!!, 1e-9)
        assertNull(Forecast.minutesTo(30.0, 40.0, -0.5))
        assertNull(Forecast.minutesTo(60.0, 40.0, 0.2))
    }

    @Test fun rateNeedsEnoughData() {
        assertNull(Forecast.rate(listOf(0L, min), listOf(1.0, 2.0), min))
        assertNull(Forecast.rate(listOf(0L, min, 2 * min), listOf(1.0, 2.0, 3.0), 2 * min)) // span < 5 min
    }

    @Test fun refuelNotifiesOncePerBurn() {
        val l = RefuelLogic()
        assertFalse(l.update(70.0, 0.4, 45.0, 30))       // heating
        assertFalse(l.update(65.0, -0.2, 45.0, 30))      // eta 100 min
        assertTrue(l.update(50.0, -0.2, 45.0, 30))       // eta 25 min
        assertFalse(l.update(46.0, -0.2, 45.0, 30))      // already told
        assertFalse(l.update(49.5, 0.5, 45.0, 30))       // rising again, re-armed (+3.5)
        assertTrue(l.update(44.0, -0.1, 45.0, 30))       // below target while cooling
    }
}
