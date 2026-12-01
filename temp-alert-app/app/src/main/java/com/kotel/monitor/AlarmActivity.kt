package com.kotel.monitor

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/** Full-screen "alarm clock" shown over the lock screen. */
class AlarmActivity : AppCompatActivity() {
    private val closer = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_alarm)
        render(intent)

        ObjectAnimator.ofPropertyValuesHolder(
            findViewById<View>(R.id.pulse),
            PropertyValuesHolder.ofFloat(View.SCALE_X, 0.85f, 1.15f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.85f, 1.15f),
            PropertyValuesHolder.ofFloat(View.ALPHA, 0.9f, 0.35f),
        ).apply {
            duration = 700
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            start()
        }

        findViewById<Button>(R.id.btnStop).setOnClickListener { stopAlarm(mute = false) }
        findViewById<Button>(R.id.btnMute).setOnClickListener { stopAlarm(mute = true) }
        // Back button must not silently dismiss the alarm.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {}
        })
        ContextCompat.registerReceiver(this, closer, IntentFilter(ACTION_CLOSE), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        render(intent)
    }

    private fun render(i: Intent) {
        findViewById<TextView>(R.id.tvAlarmTitle).text = i.getStringExtra(EXTRA_TITLE) ?: "Тревога котла"
        findViewById<TextView>(R.id.tvAlarmText).text = i.getStringExtra(EXTRA_TEXT) ?: ""
    }

    private fun stopAlarm(mute: Boolean) {
        if (mute) Settings(this).muteUntil = System.currentTimeMillis() + 3600_000L
        AlarmPlayer.stop(this)
        finish()
    }

    override fun onDestroy() {
        unregisterReceiver(closer)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_TITLE = "title"
        const val EXTRA_TEXT = "text"
        const val ACTION_CLOSE = "com.kotel.monitor.ALARM_CLOSE"
    }
}
