package com.kotel.monitor

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.card.MaterialCardView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** List of visits ("Я был у котла") with what happened after each one. */
class JournalActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_journal)
        applyInsets(this, R.id.scroll, R.id.root)
        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        val now = System.currentTimeMillis()
        val journal = Journal(this)
        val visits = journal.visits(now - 7 * 24 * 3600_000L).sortedBy { it.time }
        val hist = History(this).load(now - History.KEEP_MS)

        val todayStart = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val today = visits.count { it.time >= todayStart }
        val day = visits.count { it.time >= now - 24 * 3600_000L }
        val gaps = visits.zipWithNext { a, b -> b.time - a.time }.filter { it < 12 * 3600_000L }
        val alerts = journal.events(now - 24 * 3600_000L).size
        findViewById<TextView>(R.id.tvSummary).text = buildString {
            append("Сегодня: $today ${Report.plural(today, "закладка", "закладки", "закладок")}\n")
            append("За 24 часа: $day · тревог: $alerts\n")
            if (gaps.isNotEmpty()) append("Одна закладка держит в среднем: ${duration(gaps.average().toLong())}")
            else append("Нажимайте «Я был у котла» — здесь появится статистика")
        }

        val list = findViewById<LinearLayout>(R.id.list)
        list.removeAllViews()
        val dayFmt = SimpleDateFormat("d MMM, HH:mm", Locale("ru"))
        val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        for ((i, v) in visits.withIndex().reversed()) {
            val end = visits.getOrNull(i + 1)?.time ?: now
            val seg = hist.filter { it.time in v.time..end }
            val peak = seg.maxByOrNull { it.temp }
            val text = buildString {
                append(if (v.time >= todayStart) "Сегодня, ${timeFmt.format(Date(v.time))}" else dayFmt.format(Date(v.time)))
                append("\nБыло ${Notifications.fmt(v.temp)}")
                if (peak != null && peak.temp > v.temp + 0.5) {
                    append(" → пик ${Notifications.fmt(peak.temp)} через ${duration(peak.time - v.time)}")
                } else if (seg.isNotEmpty()) {
                    append(" → не разгорелся")
                }
                if (i + 1 < visits.size) append("\nДо следующей закладки: ${duration(end - v.time)}")
                else append("\nГорит уже: ${duration(now - v.time)}")
            }
            list.addView(card(text, peak == null || peak.temp > v.temp + 0.5 || seg.isEmpty()))
        }
    }

    private fun card(text: String, ok: Boolean): View {
        val d = resources.displayMetrics.density
        val card = MaterialCardView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10 * d).toInt() }
            radius = 20 * d
            setCardBackgroundColor(0xFF181C23.toInt())
            strokeColor = if (ok) 0xFF232833.toInt() else GaugeView.COLOR_HOT
            strokeWidth = (1 * d).toInt()
            cardElevation = 0f
        }
        card.addView(TextView(this).apply {
            this.text = "🪵  $text"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 15f
            setLineSpacing(4 * d, 1f)
            val p = (14 * d).toInt()
            setPadding(p, p, p, p)
        })
        return card
    }

    private fun duration(ms: Long): String {
        val m = ms / 60_000
        return if (m < 60) "$m мин" else "${m / 60} ч ${m % 60} мин"
    }
}
