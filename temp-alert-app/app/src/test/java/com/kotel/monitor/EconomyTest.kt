package com.kotel.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EconomyTest {
    private val h = 3600_000L
    private val day = 24 * h

    @Test fun weatherCorrectionMakesComparisonFair() {
        val b = FuelBook()
        b.purchases += Purchase(1, FuelType.BRIQUETTE, "", 10.0, "мешок", 25.0, 160.0)
        b.purchases += Purchase(2, FuelType.WOOD, "", 10.0, "мешок", 20.0, 100.0)
        var t = 0L
        b.addBurn(t, 1, 1.0) { null }
        // Briquettes burned in a frost (-10 °C): 4 h per bag = 40 lei/h raw, but 1.5x heat demand.
        repeat(2) { t += 4 * h; b.addBurn(t, 1, 1.0, avgOutdoorSince = { -10.0 }) { 60.0 } }
        // Wood burned in a thaw (+10 °C): 3 h per bag = 33 lei/h raw, but 0.5x heat demand.
        repeat(2) { t += 3 * h; b.addBurn(t, 2, 1.0, avgOutdoorSince = { 10.0 }) { 60.0 } }
        val stats = b.statsByType()
        // Raw lei/hour would say wood is cheaper; adjusted to 0 °C briquettes win.
        assertEquals(40.0, stats.first { it.type == FuelType.BRIQUETTE }.leiPerHour!!, 1e-9)
        assertEquals(160.0 / 6, stats.first { it.type == FuelType.BRIQUETTE }.leiPerNormHour!!, 1e-9)
        assertEquals(100.0 / 1.5, stats.first { it.type == FuelType.WOOD }.leiPerNormHour!!, 1e-9)
        assertEquals(FuelType.BRIQUETTE, b.best()!!.type)
    }

    @Test fun suppliersCheapestPerKg() {
        val b = FuelBook()
        b.purchases += Purchase(1, FuelType.BRIQUETTE, "", 5.0, "мешок", 25.0, 163.0, "Агро")
        b.purchases += Purchase(2, FuelType.BRIQUETTE, "", 5.0, "мешок", 25.0, 150.0, "Лес+")
        b.purchases += Purchase(3, FuelType.COAL, "", 2.0, "мешок", 50.0, 300.0, "Агро")
        assertEquals("Лес+", b.cheapestSupplier(FuelType.BRIQUETTE)!!.supplier)
        assertEquals(6.0, b.cheapestSupplier(FuelType.BRIQUETTE)!!.leiPerKg!!, 1e-9)
        assertNull(b.cheapestSupplier(FuelType.COAL)) // only one supplier
        assertEquals(3, b.suppliers().size)
    }

    @Test fun seasonBudget() {
        val b = FuelBook()
        b.purchases += Purchase(10 * day, FuelType.BRIQUETTE, "", 10.0, "мешок", 25.0, 100.0)
        b.addBurn(20 * day, 10 * day, 1.0) { null }
        b.addBurn(20 * day + 12 * h, 10 * day, 1.0) { null }
        b.addBurn(21 * day, 10 * day, 1.0) { null }
        // Spent 1000; burned 300 lei in the last day -> 300/day; 7 left in stock = 700 lei.
        val st = b.budget(21 * day, 5000.0, 0, 31 * day)
        assertEquals(1000.0, st.spent, 1e-9)
        assertEquals(700.0, st.stockValue, 1e-9)
        assertEquals(300.0, st.leiPerDay!!, 1e-9)
        assertEquals(10, st.daysToEnd)
        assertEquals(1000.0 + 3000.0 - 700.0, st.projectedTotal!!, 1e-9)
        assertTrue(st.enough!!)
        assertFalse(b.budget(21 * day, 3000.0, 0, 31 * day).enough!!)
    }

    @Test fun maintenanceDueByBagsOrDays() {
        val b = FuelBook()
        b.purchases += Purchase(1, FuelType.COAL, "", 20.0, "мешок", 25.0, 100.0)
        repeat(5) { b.addBurn((it + 1) * h, 1, 1.0) { null } }
        val ash = MaintTask("ash", "Зола", "", 5.0, 0, 0)
        assertTrue(Maintenance.status(ash, b, 6 * h).due)
        assertFalse(Maintenance.status(ash.copy(lastDoneAt = 3 * h), b, 6 * h).due) // 2 bags since
        val clean = MaintTask("clean", "Чистка", "", 30.0, 14, 0)
        assertFalse(Maintenance.status(clean, b, 10 * day).due)
        assertTrue(Maintenance.status(clean, b, 15 * day).due)
    }

    @Test fun seasonBoundsAroundJanuary() {
        val cal = java.util.Calendar.getInstance().apply { clear(); set(2027, java.util.Calendar.JANUARY, 15) }
        val (start, end) = FuelBook.seasonBounds(cal.timeInMillis)
        val s = java.util.Calendar.getInstance().apply { timeInMillis = start }
        val e = java.util.Calendar.getInstance().apply { timeInMillis = end }
        assertEquals(2026, s.get(java.util.Calendar.YEAR)); assertEquals(java.util.Calendar.SEPTEMBER, s.get(java.util.Calendar.MONTH))
        assertEquals(2027, e.get(java.util.Calendar.YEAR)); assertEquals(java.util.Calendar.MAY, e.get(java.util.Calendar.MONTH))
    }
}
