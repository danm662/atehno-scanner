package com.kotel.monitor

/** Periodic chores: empty the ash pan, clean the boiler and chimney. */
data class MaintTask(
    val id: String,
    val title: String,
    val emoji: String,
    /** Due after this many burned units (0 = not used). */
    val everyUnits: Double,
    /** Due after this many days (0 = not used). */
    val everyDays: Int,
    val lastDoneAt: Long,
)

data class MaintStatus(val task: MaintTask, val unitsSince: Double, val daysSince: Double) {
    /** 0..1 (and above when overdue): the closer of the two limits. */
    val progress: Double
        get() = maxOf(
            if (task.everyUnits > 0) unitsSince / task.everyUnits else 0.0,
            if (task.everyDays > 0) daysSince / task.everyDays else 0.0,
        )
    val due get() = progress >= 1.0

    private fun n(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else String.format(java.util.Locale.US, "%.1f", v)

    fun describe(): String {
        val parts = mutableListOf<String>()
        if (task.everyUnits > 0) parts += "${n(unitsSince)} из ${n(task.everyUnits)} мешков"
        if (task.everyDays > 0) parts += "${daysSince.toInt()} из ${task.everyDays} дн."
        return parts.joinToString(" · ")
    }
}

object Maintenance {
    fun status(task: MaintTask, book: FuelBook, now: Long): MaintStatus {
        val units = book.burns.filter { it.time > task.lastDoneAt }.sumOf { it.units }
        val days = (now - task.lastDoneAt).coerceAtLeast(0) / FuelBook.DAY_MS.toDouble()
        return MaintStatus(task, units, days)
    }
}
