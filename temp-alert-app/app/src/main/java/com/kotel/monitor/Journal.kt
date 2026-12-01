package com.kotel.monitor

import android.content.Context
import java.io.File

/** Log of boiler visits ("Я был у котла") and raised alerts. */
class Journal(context: Context) {
    private val dir = context.applicationContext.filesDir
    private val visitsFile = File(dir, "visits.csv")
    private val eventsFile = File(dir, "events.csv")

    data class Visit(val time: Long, val temp: Double)
    data class Event(val time: Long, val kind: AlertKind)

    @Synchronized
    fun addVisit(time: Long, temp: Double) = append(visitsFile, "$time,$temp")

    @Synchronized
    fun addEvent(time: Long, kind: AlertKind) = append(eventsFile, "$time,${kind.name}")

    @Synchronized
    fun visits(since: Long): List<Visit> = read(visitsFile).mapNotNull { p ->
        val t = p.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
        val v = p.getOrNull(1)?.toDoubleOrNull() ?: return@mapNotNull null
        if (t >= since) Visit(t, v) else null
    }

    @Synchronized
    fun events(since: Long): List<Event> = read(eventsFile).mapNotNull { p ->
        val t = p.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
        val k = p.getOrNull(1)?.let { runCatching { AlertKind.valueOf(it) }.getOrNull() } ?: return@mapNotNull null
        if (t >= since) Event(t, k) else null
    }

    private fun append(f: File, line: String) {
        f.appendText(line + "\n")
        if (f.length() > 100_000) {
            // Keep the newest half.
            val lines = f.readLines()
            f.writeText(lines.takeLast(lines.size / 2).joinToString("\n", postfix = "\n"))
        }
    }

    private fun read(f: File): List<List<String>> =
        if (!f.exists()) emptyList() else f.readLines().filter { it.isNotBlank() }.map { it.split(',') }
}
