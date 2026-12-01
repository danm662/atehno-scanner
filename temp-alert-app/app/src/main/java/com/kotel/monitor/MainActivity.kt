package com.kotel.monitor

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** Dashboard: gauge, alerts, stats, history chart and relay control. */
class MainActivity : AppCompatActivity() {
    private lateinit var s: Settings
    private lateinit var history: History
    private val ui = Handler(Looper.getMainLooper())
    private var rangeHours = 6
    private var relayBusy = false

    private val gauge by lazy { findViewById<GaugeView>(R.id.gauge) }
    private val chart by lazy { findViewById<ChartView>(R.id.chart) }
    private val tvState by lazy { findViewById<TextView>(R.id.tvState) }
    private val tvError by lazy { findViewById<TextView>(R.id.tvError) }
    private val tvAlert by lazy { findViewById<TextView>(R.id.tvAlert) }
    private val cardAlert by lazy { findViewById<View>(R.id.cardAlert) }
    private val tvTrend by lazy { findViewById<TextView>(R.id.tvTrend) }
    private val tvMin by lazy { findViewById<TextView>(R.id.tvMin) }
    private val tvMax by lazy { findViewById<TextView>(R.id.tvMax) }
    private val tvRelay by lazy { findViewById<TextView>(R.id.tvRelay) }
    private val btnRelay by lazy { findViewById<Button>(R.id.btnRelay) }
    private val btnToggle by lazy { findViewById<Button>(R.id.btnToggle) }

    private val refresher = object : Runnable {
        override fun run() {
            render()
            ui.postDelayed(this, 3000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        s = Settings(this)
        history = History(this)
        Notifications.createChannels(this)
        applyInsets(this, R.id.scroll, R.id.root)

        findViewById<View>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        btnToggle.setOnClickListener {
            if (s.monitoring) {
                MonitorService.stop(this)
            } else {
                if (!s.isConfigured()) {
                    toast("Сначала заполните подключение в настройках")
                    startActivity(Intent(this, SettingsActivity::class.java))
                    return@setOnClickListener
                }
                askNotificationPermission()
                MonitorService.start(this)
            }
            render()
        }
        findViewById<MaterialButtonToggleGroup>(R.id.tgRange).addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            rangeHours = when (id) {
                R.id.btn1h -> 1
                R.id.btn24h -> 24
                else -> 6
            }
            renderChart()
        }
        btnRelay.setOnClickListener { confirmRelay() }
        findViewById<Button>(R.id.btnTestAlarm).setOnClickListener {
            askNotificationPermission()
            testAlarm(this, s)
        }
        askNotificationPermission()
        if (!s.isConfigured()) startActivity(Intent(this, SettingsActivity::class.java))
    }

    override fun onResume() {
        super.onResume()
        ui.post(refresher)
    }

    override fun onPause() {
        ui.removeCallbacks(refresher)
        super.onPause()
    }

    @SuppressLint("SetTextI18n")
    private fun render() {
        val t = s.lastTemp.takeUnless { it.isNaN() }?.toDouble()
        gauge.low = s.low
        gauge.high = s.high
        gauge.lowEnabled = s.lowEnabled
        gauge.highEnabled = s.highEnabled
        gauge.online = s.lastOnline || !s.monitoring
        gauge.temp = t
        gauge.subtitle = when {
            !s.monitoring -> "мониторинг выключен"
            s.lastUpdate == 0L -> "подключаюсь…"
            !s.lastOnline -> "датчик не в сети"
            t == null -> "нет данных"
            s.highEnabled && t >= s.high -> "ПЕРЕГРЕВ"
            s.lowEnabled && t <= s.low -> "ОСТЫВАЕТ"
            s.highEnabled && t >= s.high - 5 -> "близко к порогу"
            else -> "в норме"
        }

        btnToggle.text = if (s.monitoring) "Остановить мониторинг" else "Запустить мониторинг"
        val upd = s.lastUpdate
        val time = if (upd == 0L) "" else SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(upd))
        tvState.text = when {
            !s.monitoring -> "Мониторинг выключен"
            upd == 0L -> "Запуск…"
            s.lastOnline -> "🟢 В сети · $time"
            else -> "🔴 Не в сети · $time"
        }
        val err = s.lastError
        tvError.visibility = if (s.monitoring && err.isNotEmpty()) View.VISIBLE else View.GONE
        tvError.text = err

        val active = s.activeAlerts.split(',').filter { it.isNotEmpty() }
            .mapNotNull { runCatching { AlertKind.valueOf(it) }.getOrNull() }
        cardAlert.visibility = if (s.monitoring && active.isNotEmpty()) View.VISIBLE else View.GONE
        tvAlert.text = active.joinToString("\n") { Notifications.titleFor(it, t, s).first }
        if (System.currentTimeMillis() < s.muteUntil) {
            val until = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(s.muteUntil))
            tvAlert.text = tvAlert.text.toString() + "\n🔕 Будильник приглушён до $until"
            cardAlert.visibility = View.VISIBLE
        }

        val rise = s.lastRise
        tvTrend.text = when {
            rise.isNaN() -> "—"
            rise > 0.2 -> String.format(Locale.US, "↑ +%.1f°", rise)
            else -> "→ ровно"
        }
        tvTrend.setTextColor(if (!rise.isNaN() && rise >= 3) GaugeView.COLOR_WARN else 0xFFFFFFFF.toInt())

        val day = history.load(System.currentTimeMillis() - 24 * 3600_000L)
        tvMin.text = day.minOfOrNull { it.temp }?.let { String.format(Locale.US, "%.1f°", it) } ?: "—"
        tvMax.text = day.maxOfOrNull { it.temp }?.let { String.format(Locale.US, "%.1f°", it) } ?: "—"
        renderChart(day)

        tvRelay.text = when (s.lastRelay) {
            1 -> "Включено"
            0 -> "Выключено"
            else -> "Состояние неизвестно"
        }
        if (!relayBusy) {
            btnRelay.isEnabled = s.isConfigured()
            btnRelay.text = if (s.lastRelay == 1) "Выключить" else "Включить"
        }
    }

    private fun renderChart(dayData: List<History.Point>? = null) {
        val now = System.currentTimeMillis()
        val from = now - rangeHours * 3600_000L
        val data = (dayData ?: history.load(from)).filter { it.time >= from }
        chart.setData(
            data, from, now,
            if (s.lowEnabled) s.low else null,
            if (s.highEnabled) s.high else null,
        )
    }

    private fun confirmRelay() {
        val turnOn = s.lastRelay != 1
        MaterialAlertDialogBuilder(this)
            .setTitle(if (turnOn) "Включить реле котла?" else "Выключить реле котла?")
            .setMessage("Команда уйдёт на устройство «Котёл» через облако Tuya.")
            .setPositiveButton(if (turnOn) "Включить" else "Выключить") { _, _ -> sendRelay(turnOn) }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun sendRelay(on: Boolean) {
        relayBusy = true
        btnRelay.isEnabled = false
        btnRelay.text = "…"
        thread {
            val result = try {
                val c = s.client()
                val code = s.relayCode(c.getDevice(s.deviceId)) ?: "switch_1"
                c.sendCommand(s.deviceId, code, on)
                s.lastRelay = if (on) 1 else 0
                if (on) "Реле включено" else "Реле выключено"
            } catch (e: Exception) {
                "Не удалось: ${e.message}"
            }
            ui.post {
                relayBusy = false
                toast(result)
                render()
            }
        }
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()
}
