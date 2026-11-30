package com.kotel.monitor

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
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
    const val CH_INFO = "info"
    const val ID_ONGOING = 1
    private const val ID_CLOUD = 200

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
                description = "Температура вне порогов или датчик не в сети"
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
            NotificationChannel(CH_INFO, "Возврат в норму", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun fmt(t: Double?): String = if (t == null) "—" else String.format(Locale.US, "%.1f °C", t)

    fun ongoing(ctx: Context, text: String) = NotificationCompat.Builder(ctx, CH_STATUS)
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

    fun showEvent(ctx: Context, s: Settings, e: AlertEvent) {
        val id = 100 + e.kind.ordinal
        when (e) {
            is AlertEvent.Raised -> {
                val (title, text) = when (e.kind) {
                    AlertKind.HIGH -> "🔥 Котёл: перегрев ${fmt(e.temperature)}" to "Выше порога ${fmt(s.high)}"
                    AlertKind.LOW -> "❄️ Котёл: температура упала ${fmt(e.temperature)}" to "Ниже порога ${fmt(s.low)}"
                    AlertKind.OFFLINE -> "⚠️ Котёл: датчик не в сети" to "Устройство пропало из сети Tuya"
                }
                alert(ctx, id, if (e.repeat) "$title (повтор)" else title, text)
            }
            is AlertEvent.Cleared -> {
                NotificationManagerCompat.from(ctx).cancel(id)
                val text = when (e.kind) {
                    AlertKind.HIGH, AlertKind.LOW -> "Температура в норме: ${fmt(e.temperature)}"
                    AlertKind.OFFLINE -> "Датчик снова в сети"
                }
                info(ctx, id + 50, "✅ Котёл", text)
            }
        }
    }

    fun cloudFailure(ctx: Context, error: String) =
        alert(ctx, ID_CLOUD, "⚠️ Нет связи с облаком Tuya", error)

    fun cloudRestored(ctx: Context) {
        NotificationManagerCompat.from(ctx).cancel(ID_CLOUD)
        info(ctx, ID_CLOUD + 50, "✅ Связь с облаком восстановлена", "Мониторинг продолжается")
    }

    private fun alert(ctx: Context, id: Int, title: String, text: String) {
        notify(
            ctx, id,
            NotificationCompat.Builder(ctx, CH_ALERT)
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

    private fun notify(ctx: Context, id: Int, n: android.app.Notification) {
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (_: SecurityException) {
            // Notification permission not granted.
        }
    }
}
