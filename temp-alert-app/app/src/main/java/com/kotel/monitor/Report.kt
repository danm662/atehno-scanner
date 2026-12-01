package com.kotel.monitor

import java.util.Locale

/** Builds the morning summary text. */
object Report {
    fun build(temps: List<Double>, visits: Int, alerts: Map<AlertKind, Int>): String {
        val sb = StringBuilder()
        if (temps.isEmpty()) {
            sb.append("Нет данных о температуре за сутки")
        } else {
            sb.append(
                String.format(
                    Locale.US, "Мин %.1f° · макс %.1f° · средняя %.1f°",
                    temps.min(), temps.max(), temps.average(),
                )
            )
        }
        sb.append("\nТопили: ").append(visits).append(" ").append(plural(visits, "раз", "раза", "раз"))
        val total = alerts.values.sum()
        if (total == 0) {
            sb.append("\nТревог не было ✅")
        } else {
            sb.append("\nТревог: ").append(total).append(" (")
            sb.append(alerts.entries.joinToString(", ") { (k, n) -> "${label(k)} $n" })
            sb.append(")")
        }
        return sb.toString()
    }

    fun label(k: AlertKind) = when (k) {
        AlertKind.HIGH -> "перегрев"
        AlertKind.LOW -> "остывание"
        AlertKind.OFFLINE -> "нет связи"
        AlertKind.RISING -> "быстрый рост"
        AlertKind.NO_RISE -> "не разгорелся"
    }

    fun plural(n: Int, one: String, few: String, many: String): String {
        val n100 = n % 100
        val n10 = n % 10
        return when {
            n100 in 11..14 -> many
            n10 == 1 -> one
            n10 in 2..4 -> few
            else -> many
        }
    }
}
