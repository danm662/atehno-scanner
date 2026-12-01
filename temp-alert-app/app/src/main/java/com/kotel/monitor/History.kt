package com.kotel.monitor

import android.content.Context
import java.io.File

/** Temperature history kept in a small CSV file (last 48 hours). */
class History(context: Context, name: String = "history.csv") {
    private val file = File(context.applicationContext.filesDir, name)

    data class Point(val time: Long, val temp: Double)

    @Synchronized
    fun add(time: Long, temp: Double) {
        file.appendText("$time,$temp\n")
        // Trim occasionally (file grows ~30 bytes per reading).
        if (file.length() > 200_000) {
            val keep = load(time - KEEP_MS)
            file.writeText(keep.joinToString("") { "${it.time},${it.temp}\n" })
        }
    }

    @Synchronized
    fun load(since: Long): List<Point> {
        if (!file.exists()) return emptyList()
        return file.readLines().mapNotNull { line ->
            val parts = line.split(',')
            val t = parts.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
            val v = parts.getOrNull(1)?.toDoubleOrNull() ?: return@mapNotNull null
            if (t >= since) Point(t, v) else null
        }
    }

    /** Average value since [since], or null without data. */
    fun average(since: Long): Double? = load(since).map { it.temp }.takeIf { it.isNotEmpty() }?.average()

    companion object {
        const val KEEP_MS = 48 * 3600_000L

        fun outdoor(context: Context) = History(context, "outdoor.csv")
    }
}
