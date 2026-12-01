package com.kotel.monitor

import android.app.Activity
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** "Журнал" tab: visits and what happened after each one. */
class JournalPage(private val activity: Activity) {
    fun render() {
        val now = System.currentTimeMillis()
        val journal = Journal(activity)
        val visits = journal.visits(now - 7 * 24 * 3600_000L).sortedBy { it.time }
        val hist = History(activity).load(now - History.KEEP_MS)
        val todayStart = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val today = visits.count { it.time >= todayStart }
        val day = visits.count { it.time >= now - 24 * 3600_000L }
        val gaps = visits.zipWithNext { a, b -> b.time - a.time }.filter { it < 12 * 3600_000L }
        val alerts = journal.events(now - 24 * 3600_000L).size
        activity.findViewById<TextView>(R.id.journalSummary).text = buildString {
            append("Сегодня: $today ${Report.plural(today, "закладка", "закладки", "закладок")}\n")
            append("За 24 часа: $day · тревог: $alerts\n")
            if (gaps.isNotEmpty()) append("Одна закладка держит в среднем ${dur(gaps.average().toLong())}")
            else append("Нажимайте «Я был у котла» — здесь появится статистика")
        }

        val list = activity.findViewById<LinearLayout>(R.id.journalList)
        list.removeAllViews()
        val dayFmt = SimpleDateFormat("d MMM, HH:mm", Locale("ru"))
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        for ((i, v) in visits.withIndex().reversed()) {
            val end = visits.getOrNull(i + 1)?.time ?: now
            val seg = hist.filter { it.time in v.time..end }
            val peak = seg.maxByOrNull { it.temp }
            val rose = peak != null && peak.temp > v.temp + 0.5
            val text = buildString {
                append("🪵  ")
                append(if (v.time >= todayStart) "Сегодня, ${timeFmt.format(Date(v.time))}" else dayFmt.format(Date(v.time)))
                append("\nБыло ${Notifications.fmt(v.temp)}")
                if (rose) append(" → пик ${Notifications.fmt(peak!!.temp)} через ${dur(peak.time - v.time)}")
                else if (seg.size > 3) append(" → не разгорелся")
                if (i + 1 < visits.size) append("\nДо следующей закладки: ${dur(end - v.time)}")
                else append("\nГорит уже: ${dur(now - v.time)}")
            }
            list.addView(infoCard(activity, text, if (!rose && seg.size > 3) GaugeView.COLOR_HOT else null))
        }
        if (visits.isEmpty()) list.addView(infoCard(activity, "Пока пусто. Нажмите «🪵 Я был у котла» на главной, когда подбросите дрова."))
    }

    private fun dur(ms: Long): String {
        val m = ms / 60_000
        return if (m < 60) "$m мин" else "${m / 60} ч ${m % 60} мин"
    }
}
