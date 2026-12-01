package com.kotel.monitor

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Home screen widget with the current boiler temperature. */
class KotelWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { manager.updateAppWidget(it, views(context)) }
    }

    companion object {
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, KotelWidget::class.java))
            if (ids.isNotEmpty()) ids.forEach { manager.updateAppWidget(it, views(context)) }
        }

        private fun views(context: Context): RemoteViews {
            val s = Settings(context)
            val v = RemoteViews(context.packageName, R.layout.widget)
            val t = s.lastTemp
            v.setTextViewText(R.id.wTemp, if (t.isNaN()) "—" else String.format(Locale.US, "%.1f°", t))
            val color = when {
                !s.monitoring || t.isNaN() || !s.lastOnline -> 0xFF7A8394.toInt()
                s.highEnabled && t >= s.high -> GaugeView.COLOR_HOT
                s.lowEnabled && t <= s.low -> GaugeView.COLOR_COLD
                else -> GaugeView.COLOR_OK
            }
            v.setTextColor(R.id.wTemp, color)
            val time = if (s.lastUpdate == 0L) "" else
                SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(s.lastUpdate))
            v.setTextViewText(
                R.id.wState,
                when {
                    !s.monitoring -> "Котёл · выкл"
                    !s.lastOnline -> "Котёл · не в сети"
                    else -> "Котёл · $time"
                }
            )
            v.setOnClickPendingIntent(
                R.id.wRoot,
                PendingIntent.getActivity(
                    context, 10, Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
            )
            return v
        }
    }
}
