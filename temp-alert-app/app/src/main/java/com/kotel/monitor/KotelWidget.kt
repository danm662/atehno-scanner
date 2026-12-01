package com.kotel.monitor

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** Small 2×1 widget: temperature and status. */
class KotelWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = updateAll(context)

    companion object {
        /** Refreshes both widget sizes. */
        fun updateAll(context: Context) {
            val m = AppWidgetManager.getInstance(context)
            m.getAppWidgetIds(ComponentName(context, KotelWidget::class.java))
                .forEach { m.updateAppWidget(it, small(context)) }
            m.getAppWidgetIds(ComponentName(context, KotelWidgetBig::class.java))
                .forEach { m.updateAppWidget(it, big(context)) }
        }

        private fun color(s: Settings): Int {
            val t = s.lastTemp
            return when {
                !s.monitoring || t.isNaN() || !s.lastOnline -> 0xFF7A8394.toInt()
                s.highEnabled && t >= s.high -> GaugeView.COLOR_HOT
                s.lowEnabled && t <= s.low -> GaugeView.COLOR_COLD
                s.highEnabled && t >= s.high - 5 -> GaugeView.COLOR_WARN
                else -> GaugeView.COLOR_OK
            }
        }

        private fun tempText(s: Settings) = s.lastTemp.let { if (it.isNaN()) "—" else String.format(Locale.US, "%.1f°", it) }

        private fun state(s: Settings): String {
            val time = if (s.lastUpdate == 0L) "" else SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(s.lastUpdate))
            return when {
                !s.monitoring -> "мониторинг выкл"
                !s.lastOnline -> "не в сети · $time"
                s.visitTime != 0L -> "👀 розжиг · $time"
                else -> "в сети · $time"
            }
        }

        private fun openApp(context: Context) = PendingIntent.getActivity(
            context, 10, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        private fun action(context: Context, action: String, code: Int) = PendingIntent.getBroadcast(
            context, code, Intent(context, WidgetActionReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        private fun small(context: Context): RemoteViews {
            val s = Settings(context)
            return RemoteViews(context.packageName, R.layout.widget).apply {
                setTextViewText(R.id.wTemp, tempText(s))
                setTextColor(R.id.wTemp, color(s))
                setTextViewText(R.id.wState, "Котёл · " + state(s))
                setOnClickPendingIntent(R.id.wRoot, openApp(context))
            }
        }

        private fun big(context: Context): RemoteViews {
            val s = Settings(context)
            val book = s.fuel()
            val now = System.currentTimeMillis()
            return RemoteViews(context.packageName, R.layout.widget_big).apply {
                setTextViewText(R.id.wbTemp, tempText(s))
                setTextColor(R.id.wbTemp, color(s))
                setTextViewText(R.id.wbState, state(s))
                val out = s.lastOutdoor
                setTextViewText(R.id.wbOutdoor, if (out.isNaN()) "" else String.format(Locale.US, "🌡 улица %+.0f°", out))
                val fuel = book.current()?.let { p ->
                    "${p.type.emoji} ${FuelUi.num(book.totalInStock())} шт." +
                        (book.daysLeft(now)?.let { " · " + FuelUi.days(it) } ?: "")
                } ?: "🔥 топливо не добавлено"
                setTextViewText(R.id.wbFuel, fuel)
                val due = s.maintTasks().map { Maintenance.status(it, book, now) }.firstOrNull { it.due }
                setTextViewText(R.id.wbMaint, due?.let { "${it.task.emoji} пора: ${it.task.title.lowercase()}" } ?: "")
                setOnClickPendingIntent(R.id.wbRoot, openApp(context))
                setOnClickPendingIntent(R.id.wbVisit, action(context, WidgetActionReceiver.ACTION_VISIT, 21))
                setOnClickPendingIntent(R.id.wbBurn, action(context, WidgetActionReceiver.ACTION_BURN, 22))
            }
        }
    }
}

/** Large 4×2 widget with "Я был у котла" and "Сгорел мешок" buttons. */
class KotelWidgetBig : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = KotelWidget.updateAll(context)
}

/** Handles the widget buttons without opening the app. */
class WidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val s = Settings(context)
        when (intent.action) {
            ACTION_VISIT -> {
                val pending = goAsync()
                thread {
                    try {
                        val msg = startVisitNow(context, s)
                        if (s.visitTime != 0L && !s.monitoring) {
                            try {
                                MonitorService.start(context)
                            } catch (_: Exception) {
                            }
                        }
                        Notifications.widgetResult(context, "🪵 Я был у котла", msg)
                        KotelWidget.updateAll(context)
                    } finally {
                        pending.finish()
                    }
                }
            }
            ACTION_BURN -> {
                val p = s.fuel().current()
                if (p == null) {
                    Notifications.widgetResult(context, "🔥 Топливо не добавлено", "Откройте приложение → Топливо → «Купил»")
                    return
                }
                val (burn, book) = FuelUi.recordBurn(context, s, p, 1.0)
                val text = buildString {
                    append("${p.type.emoji} ${p.title}: 1 ${p.unitName}")
                    burn.minutes?.let { append(" · горел ${FuelUi.duration(it)}") }
                    append(" · осталось ${FuelUi.units(book.remaining(p), p.unitName)}")
                }
                Notifications.widgetResult(context, "🔥 Записал: сгорел мешок", text)
            }
        }
    }

    companion object {
        const val ACTION_VISIT = "com.kotel.monitor.WIDGET_VISIT"
        const val ACTION_BURN = "com.kotel.monitor.WIDGET_BURN"
    }
}
