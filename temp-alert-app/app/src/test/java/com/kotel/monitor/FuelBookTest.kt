package com.kotel.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FuelBookTest {
    private val h = 3600_000L

    private fun book(): FuelBook {
        val b = FuelBook()
        b.purchases += Purchase(1, FuelType.BRIQUETTE, "", 5.0, "мешок", 25.0, 163.0)
        b.purchases += Purchase(2, FuelType.WOOD, "акация", 10.0, "мешок", 20.0, 80.0)
        return b
    }

    @Test fun stockAndDurations() {
        val b = book()
        b.addBurn(0, 1, 1.0) { 60.0 }                 // first mark: no duration
        val second = b.addBurn(6 * h, 1, 1.0) { 60.0 }
        assertEquals(360L, second.minutes)
        assertEquals(3.0, b.remaining(b.purchase(1)!!), 1e-9)
        assertEquals(1L, b.current()!!.id)
        b.addBurn(40 * h, 1, 1.0) { 50.0 }            // 34 h gap -> boiler was off, no duration
        assertNull(b.burns.last().minutes)
    }

    @Test fun cheapestFuelPerHour() {
        val b = book()
        var t = 0L
        b.addBurn(t, 1, 1.0) { null }
        // Briquettes: 163 lei per bag, 6 h per bag -> 27.2 lei/h
        repeat(2) { t += 6 * h; b.addBurn(t, 1, 1.0) { 60.0 } }
        // Wood: 80 lei per bag, 2.5 h per bag -> 32 lei/h
        repeat(2) { t += (2.5 * h).toLong(); b.addBurn(t, 2, 1.0) { 55.0 } }

        val stats = b.statsByType()
        assertEquals(FuelType.BRIQUETTE, stats.first().type)
        assertEquals(163.0 / 6, stats.first().leiPerHour!!, 1e-9)
        assertEquals(32.0, stats[1].leiPerHour!!, 1e-9)
        assertEquals(6.52, stats.first().leiPerKg!!, 1e-9)
        assertEquals(FuelType.BRIQUETTE, b.best()!!.type)
    }

    @Test fun daysLeftAndJsonRoundTrip() {
        val b = book()
        b.addBurn(0, 1, 1.0) { null }
        b.addBurn(12 * h, 1, 1.0) { 60.0 }
        // 2 bags in 24 h (span from first burn to now) -> 2 per day; stock 3 + 10 = 13 -> 6.5 days
        assertEquals(6.5, b.daysLeft(24 * h)!!, 1e-9)

        val copy = FuelBook.fromJson(b.toJson())
        assertEquals(b.purchases, copy.purchases)
        assertEquals(b.burns, copy.burns)
        assertEquals(0, FuelBook.fromJson("garbage").purchases.size)
    }
}
