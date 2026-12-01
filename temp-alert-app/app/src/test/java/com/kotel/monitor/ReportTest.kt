package com.kotel.monitor

import org.junit.Assert.assertEquals
import org.junit.Test

class ReportTest {
    @Test fun quietNight() {
        assertEquals(
            "Мин 32.0° · макс 68.0° · средняя 50.0°\nТопили: 3 раза\nТревог не было ✅",
            Report.build(listOf(32.0, 50.0, 68.0), 3, emptyMap()),
        )
    }

    @Test fun withAlerts() {
        assertEquals(
            "Нет данных о температуре за сутки\nТопили: 1 раз\nТревог: 2 (перегрев 2)",
            Report.build(emptyList(), 1, mapOf(AlertKind.HIGH to 2)),
        )
    }

    @Test fun plurals() {
        assertEquals("раз", Report.plural(5, "раз", "раза", "раз"))
        assertEquals("раза", Report.plural(22, "раз", "раза", "раз"))
        assertEquals("раз", Report.plural(12, "раз", "раза", "раз"))
    }
}
