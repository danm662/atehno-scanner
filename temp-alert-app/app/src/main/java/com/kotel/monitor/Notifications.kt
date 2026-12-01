package com.kotel.monitor

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import java.util.Locale

object Notifications {
    const val CH_STATUS = "status"
    const val CH_ALERT = "alert_v1"
    const val CH_ALARM = "alarm_fullscreen_v1"
    const val CH_INFO = "info"
    const val ID_ONGOING = 1
    private const val ID_CLOUD = 200
    private const val ID_ALARM = 300
    private const val ID_REFUEL = 400
    private const val ID_REPORT = 500
    private const val ID_STOCK = 600
    private const val ID_MAINT = 700
    private const val ID_WIDGET = 800

    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_STATUS, "Мониторинг (постоянное)", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Текущая температура котла"
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_ALERT, "Тревога по температуре", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Температура вне порогов или датчик не в сети (режим без будильника)"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 800, 400, 800, 400, 800)
                setBypassDnd(true)
                val sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                setSound(
                    sound,
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
            }
        )
        nm.createNotificationChannel(
            // Sound is played by AlarmPlayer, so the channel itself is silent.
            NotificationChannel(CH_ALARM, "Будильник (на весь экран)", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Полноэкранная тревога, которая будит"
                setSound(null, null)
                enableVibration(false)
                setBypassDnd(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_INFO, "Возврат в норму", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun fmt(t: Double?): String = if (t == null) "—" else String.format(Locale.US, "%.1f °C", t)

    fun ongoing(ctx: Context, text: String): Notification = NotificationCompat.Builder(ctx, CH_STATUS)
        .setSmallIcon(R.drawable.ic_thermo)
        .setContentTitle("Котёл: мониторинг")
        .setContentText(text)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(openApp(ctx))
        .build()

    fun updateOngoing(ctx: Context, text: String) {
        notify(ctx, ID_ONGOING, ongoing(ctx, text))
    }

    fun titleFor(kind: AlertKind, t: Double?, s: Settings): Pair<String, String> = when (kind) {
        AlertKind.HIGH -> "🔥 Перегрев котла: ${fmt(t)}" to "Выше порога ${fmt(s.high)}"
        AlertKind.LOW -> "❄️ Котёл остывает: ${fmt(t)}" to "Ниже порога ${fmt(s.low)}"
        AlertKind.OFFLINE -> "⚠️ Датчик котла не в сети" to "Устройство пропало из сети Tuya"
        AlertKind.RISING -> "📈 Температура быстро растёт: ${fmt(t)}" to
            "Рост на ${fmt(s.riseDelta)} и больше за 10 минут"
        AlertKind.NO_RISE -> "🪵 Котёл не разгорелся: ${fmt(t)}" to
            "За ${s.visitWaitMinutes} мин после визита температура не выросла на ${fmt(s.visitRiseDelta)}"
    }

    fun showEvent(ctx: Context, s: Settings, e: AlertEvent) {
        val id = 100 + e.kind.ordinal
        when (e) {
            is AlertEvent.Raised -> {
                val (t, text) = titleFor(e.kind, e.temperature, s)
                val title = if (e.repeat) "$t (повтор)" else t
                val muted = System.currentTimeMillis() < s.muteUntil
                if (s.alarmEnabled && !muted) {
                    alarm(ctx, s, title, text)
                } else {
                    alert(ctx, id, title, if (muted) "$text · будильник приглушён" else text, silent = muted)
                }
            }
            is AlertEvent.Cleared -> {
                NotificationManagerCompat.from(ctx).cancel(id)
                val text = when (e.kind) {
                    AlertKind.HIGH, AlertKind.LOW, AlertKind.RISING, AlertKind.NO_RISE ->
                        "Температура в норме: ${fmt(e.temperature)}"
                    AlertKind.OFFLINE -> "Датчик снова в сети"
                }
                info(ctx, id + 50, "✅ Котёл", text)
            }
        }
    }

    /** Full-screen alarm: rings until the user stops it. */
    fun alarm(ctx: Context, s: Settings, title: String, text: String) {
        AlarmPlayer.start(ctx, s, "$title. $text")
        val full = Intent(ctx, AlarmActivity::class.java)
            .putExtra(AlarmActivity.EXTRA_TITLE, title)
            .putExtra(AlarmActivity.EXTRA_TEXT, text)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        val fullPi = PendingIntent.getActivity(
            ctx, 1, full, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        notify(
            ctx, ID_ALARM,
            NotificationCompat.Builder(ctx, CH_ALARM)
                .setSmallIcon(R.drawable.ic_thermo)
                .setContentTitle(title)
                .setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setFullScreenIntent(fullPi, true)
                .setContentIntent(fullPi)
                .addAction(0, "Выключить", actionPi(ctx, AlarmActionReceiver.ACTION_STOP, 2))
                .addAction(0, "Не будить 1 час", actionPi(ctx, AlarmActionReceiver.ACTION_MUTE, 3))
                .build()
        )
    }

    /** "Пора подбросить дрова" — loud notification or full alarm, depending on settings. */
    fun refuel(ctx: Context, s: Settings, temp: Double, etaMinutes: Double?) {
        val title = "🪵 Пора подбросить дрова: ${fmt(temp)}"
        val text = if (etaMinutes == null || temp <= s.refuelTemp) {
            "Котёл остыл до ${fmt(s.refuelTemp)}"
        } else {
            "Котёл остывает, до ${fmt(s.refuelTemp)} примерно ${etaMinutes.toInt()} мин"
        }
        if (s.refuelAlarm && System.currentTimeMillis() >= s.muteUntil) alarm(ctx, s, title, text)
        else alert(ctx, ID_REFUEL, title, text)
    }

    fun lowStock(ctx: Context, left: Double, unitName: String, daysLeft: Double?) {
        val title = if (left <= 0) "⚠️ Топливо закончилось" else "🛒 Топливо заканчивается: осталось ${FuelUi.units(left, unitName)}"
        val text = daysLeft?.let { "Хватит ${FuelUi.days(it)} — пора покупать" } ?: "Пора покупать"
        alert(ctx, ID_STOCK, title, text)
    }

    fun maintenance(ctx: Context, st: MaintStatus) {
        alert(ctx, ID_MAINT + st.task.id.hashCode() % 10, "${st.task.emoji} Пора: ${st.task.title.lowercase()}", st.describe())
    }

    /** Result of an action started from the widget. */
    fun widgetResult(ctx: Context, title: String, text: String) = info(ctx, ID_WIDGET, title, text)

    fun report(ctx: Context, text: String) {
        notify(
            ctx, ID_REPORT,
            NotificationCompat.Builder(ctx, CH_INFO)
                .setSmallIcon(R.drawable.ic_thermo)
                .setContentTitle("☀️ Котёл за сутки")
                .setContentText(text.substringBefore('\n'))
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true)
                .setContentIntent(openApp(ctx))
                .build()
        )
    }

    fun cancelAlarm(ctx: Context) = NotificationManagerCompat.from(ctx).cancel(ID_ALARM)

    private fun actionPi(ctx: Context, action: String, code: Int) = PendingIntent.getBroadcast(
        ctx, code, Intent(ctx, AlarmActionReceiver::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun cloudFailure(ctx: Context, error: String) =
        alert(ctx, ID_CLOUD, "⚠️ Нет связи с облаком Tuya", error)

    fun cloudRestored(ctx: Context) {
        NotificationManagerCompat.from(ctx).cancel(ID_CLOUD)
        info(ctx, ID_CLOUD + 50, "✅ Связь с облаком восстановлена", "Мониторинг продолжается")
    }

    private fun alert(ctx: Context, id: Int, title: String, text: String, silent: Boolean = false) {
        notify(
            ctx, id,
            NotificationCompat.Builder(ctx, if (silent) CH_INFO else CH_ALERT)
                .setSmallIcon(R.drawable.ic_thermo)
                .setContentTitle(title)
                .setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setAutoCancel(true)
                .setContentIntent(openApp(ctx))
                .build()
        )
    }

    private fun info(ctx: Context, id: Int, title: String, text: String) {
        notify(
            ctx, id,
            NotificationCompat.Builder(ctx, CH_INFO)
                .setSmallIcon(R.drawable.ic_thermo)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .setContentIntent(openApp(ctx))
                .build()
        )
    }

    private fun notify(ctx: Context, id: Int, n: Notification) {
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (_: SecurityException) {
            // Notification permission not granted.
        }
    }
}

/** Handles "Выключить" / "Не будить 1 час" buttons on the alarm notification. */
class AlarmActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_MUTE) Settings(context).muteUntil = System.currentTimeMillis() + 3600_000L
        AlarmPlayer.stop(context)
        context.sendBroadcast(Intent(AlarmActivity.ACTION_CLOSE).setPackage(context.packageName))
    }

    companion object {
        const val ACTION_STOP = "com.kotel.monitor.ALARM_STOP"
        const val ACTION_MUTE = "com.kotel.monitor.ALARM_MUTE"
    }
}
