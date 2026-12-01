package com.kotel.monitor

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** Pads the content so it is not hidden behind system bars (edge-to-edge on Android 15). */
fun applyInsets(activity: Activity, scrollId: Int, rootId: Int) {
    val root = activity.findViewById<View>(rootId)
    ViewCompat.setOnApplyWindowInsetsListener(activity.findViewById(scrollId)) { _, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
        val pad = (16 * activity.resources.displayMetrics.density).toInt()
        root.setPadding(pad + bars.left, pad + bars.top, pad + bars.right, pad + bars.bottom)
        insets
    }
}

/** Rings the alarm right now so the user can hear how it sounds. */
fun testAlarm(context: Context, s: Settings) {
    val title = "⏰ Проверка будильника"
    val text = "Так зазвучит тревога котла"
    Notifications.alarm(context, s, title, text)
    context.startActivity(
        Intent(context, AlarmActivity::class.java)
            .putExtra(AlarmActivity.EXTRA_TITLE, title)
            .putExtra(AlarmActivity.EXTRA_TEXT, text)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}

/** Rounded info card used in lists. */
fun infoCard(activity: Activity, text: CharSequence, highlight: Int? = null): com.google.android.material.card.MaterialCardView {
    val d = activity.resources.displayMetrics.density
    val card = com.google.android.material.card.MaterialCardView(activity).apply {
        layoutParams = android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = (10 * d).toInt() }
        radius = 20 * d
        setCardBackgroundColor(0xFF181C23.toInt())
        strokeColor = highlight ?: 0xFF232833.toInt()
        strokeWidth = (1 * d).toInt()
        cardElevation = 0f
        isClickable = true
    }
    card.addView(android.widget.TextView(activity).apply {
        this.text = text
        setTextColor(0xFFFFFFFF.toInt())
        textSize = 15f
        setLineSpacing(4 * d, 1f)
        val p = (14 * d).toInt()
        setPadding(p, p, p, p)
    })
    return card
}

/**
 * "Я был у котла": takes a fresh reading and starts the rise check. Blocking (network) — call off the main thread.
 * Returns a message for the user.
 */
fun startVisitNow(context: Context, s: Settings): String {
    if (!s.isConfigured()) return "Сначала заполните подключение в настройках"
    return try {
        val snap = s.client().getDevice(s.deviceId)
        val t = s.temperatureOf(snap) ?: return "Не удалось получить температуру"
        val now = System.currentTimeMillis()
        s.startVisit(now, t)
        Journal(context).addVisit(now, t)
        s.lastTemp = t.toFloat()
        s.lastUpdate = now
        s.lastOnline = snap.online
        // The user is at the boiler: silence a ringing cold/fast-rise alarm (not overheat / offline).
        val critical = s.activeAlerts.contains(AlertKind.HIGH.name) || s.activeAlerts.contains(AlertKind.OFFLINE.name)
        if (AlarmPlayer.isPlaying && !critical) {
            android.os.Handler(android.os.Looper.getMainLooper()).post { AlarmPlayer.stop(context) }
        }
        "Запомнил ${Notifications.fmt(t)}. Если за ${s.visitWaitMinutes} мин не вырастет на ${Notifications.fmt(s.visitRiseDelta)} — разбужу"
    } catch (e: Exception) {
        "Ошибка: ${e.message}"
    }
}
