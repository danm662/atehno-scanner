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
