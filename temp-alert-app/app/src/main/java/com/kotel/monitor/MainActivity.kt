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
import android.widget.ProgressBar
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
    private lateinit var journal: Journal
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
    private val tvVisit by lazy { findViewById<TextView>(R.id.tvVisit) }
    private val pbVisit by lazy { findViewById<ProgressBar>(R.id.pbVisit) }
    private val btnVisit by lazy { findViewById<Button>(R.id.btnVisit) }
    private val btnVisitCancel by lazy { findViewById<Button>(R.id.btnVisitCancel) }
    private var visitBusy = false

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
        journal = Journal(this)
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
        btnVisit.setOnClickListener { startVisit() }
        findViewById<View>(R.id.btnBurn).setOnClickListener { FuelUi.burn(this, s) { render() } }
        findViewById<View>(R.id.btnFuel).setOnClickListener {
            startActivity(Intent(this, FuelActivity::class.java))
        }
        findViewById<View>(R.id.btnJournal).setOnClickListener {
            startActivity(Intent(this, JournalActivity::class.java))
        }
        btnVisitCancel.setOnClickListener {
            s.cancelVisit()
            render()
        }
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
        renderForecast(day, t)
        tvMin.text = day.minOfOrNull { it.temp }?.let { String.format(Locale.US, "%.1f°", it) } ?: "—"
        tvMax.text = day.maxOfOrNull { it.temp }?.let { String.format(Locale.US, "%.1f°", it) } ?: "—"
        renderChart(day)

        renderVisit()
        findViewById<TextView>(R.id.tvFuel).text = FuelUi.summary(s)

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
            journal.visits(from).map { it.time },
        )
    }

    /** "Остывает 0.3°/мин · до 45° ≈ 40 мин" under the gauge. */
    @SuppressLint("SetTextI18n")
    private fun renderForecast(day: List<History.Point>, t: Double?) {
        val tvForecast = findViewById<TextView>(R.id.tvForecast)
        val now = System.currentTimeMillis()
        val pts = day.filter { it.time >= now - 25 * 60_000L }
        val rate = Forecast.rate(pts.map { it.time }, pts.map { it.temp }, now)
        if (!s.monitoring || t == null || rate == null) {
            tvForecast.visibility = View.GONE
            return
        }
        tvForecast.visibility = View.VISIBLE
        val eta = Forecast.minutesTo(t, s.refuelTemp, rate)
        tvForecast.text = when {
            rate > RefuelLogic.MIN_COOLING -> String.format(Locale.US, "🔥 Греется +%.1f°/10 мин", rate * 10)
            rate >= -RefuelLogic.MIN_COOLING -> "Температура стабильна"
            eta != null -> {
                val at = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(now + (eta * 60_000).toLong()))
                String.format(Locale.US, "📉 Остывает %.1f°/10 мин · до %.0f° ≈ %s (в %s)",
                    -rate * 10, s.refuelTemp, minutesText(eta), at)
            }
            else -> String.format(Locale.US, "📉 Остывает %.1f°/10 мин · пора подбросить дрова", -rate * 10)
        }
    }

    private fun minutesText(m: Double): String {
        val total = m.toInt()
        return if (total < 60) "$total мин" else "${total / 60} ч ${total % 60} мин"
    }

    @SuppressLint("SetTextI18n")
    private fun renderVisit() {
        val start = s.visitTime
        val now = System.currentTimeMillis()
        val hm = SimpleDateFormat("HH:mm", Locale.getDefault())
        if (start != 0L) {
            val base = s.visitTemp.toDouble()
            val cur = s.lastTemp.takeUnless { it.isNaN() }?.toDouble()
            val deadline = start + s.visitWaitMinutes * 60_000L
            val diff = if (cur == null) "" else String.format(Locale.US, " (%+.1f°)", cur - base)
            tvVisit.text = "👀 Слежу: было ${Notifications.fmt(base)}, сейчас ${Notifications.fmt(cur)}$diff\n" +
                "Нужно +${Notifications.fmt(s.visitRiseDelta)} до ${hm.format(Date(deadline))}, иначе разбужу"
            tvVisit.setTextColor(0xFFFFFFFF.toInt())
            pbVisit.visibility = View.VISIBLE
            pbVisit.progress = (((now - start).toDouble() / (deadline - start)) * 1000).toInt().coerceIn(0, 1000)
            btnVisitCancel.visibility = View.VISIBLE
            if (!visitBusy) btnVisit.text = "🪵 Был ещё раз"
        } else {
            pbVisit.visibility = View.GONE
            btnVisitCancel.visibility = View.GONE
            if (!visitBusy) btnVisit.text = "🪵 Я был у котла"
            when (s.visitResult) {
                "ROSE" -> {
                    tvVisit.text = "✅ Котёл разгорается — всё хорошо"
                    tvVisit.setTextColor(GaugeView.COLOR_OK)
                }
                "FAILED" -> {
                    tvVisit.text = "🪵 Котёл не разгорелся после последнего визита"
                    tvVisit.setTextColor(GaugeView.COLOR_HOT)
                }
                else -> {
                    tvVisit.text = "Нажмите, когда подбросили дрова или запустили котёл — " +
                        "приложение проследит, что он разгорается."
                    tvVisit.setTextColor(0xFF9AA3B2.toInt())
                }
            }
        }
    }

    /** Takes a fresh reading and starts watching that the temperature rises. */
    private fun startVisit() {
        if (!s.isConfigured()) {
            toast("Сначала заполните подключение в настройках")
            return
        }
        visitBusy = true
        btnVisit.isEnabled = false
        btnVisit.text = "Замеряю…"
        thread {
            val result = try {
                val snap = s.client().getDevice(s.deviceId)
                val t = s.temperatureOf(snap)
                if (t == null) "Не удалось получить температуру" else {
                    val now = System.currentTimeMillis()
                    s.startVisit(now, t)
                    journal.addVisit(now, t)
                    s.lastTemp = t.toFloat()
                    s.lastUpdate = now
                    s.lastOnline = snap.online
                    "Запомнил ${Notifications.fmt(t)}. Если за ${s.visitWaitMinutes} мин не вырастет — разбужу"
                }
            } catch (e: Exception) {
                "Ошибка: ${e.message}"
            }
            ui.post {
                visitBusy = false
                btnVisit.isEnabled = true
                // The user is at the boiler: silence a ringing cold/fast-rise alarm (not overheat / offline).
                val critical = s.activeAlerts.contains(AlertKind.HIGH.name) || s.activeAlerts.contains(AlertKind.OFFLINE.name)
                if (s.visitTime != 0L && AlarmPlayer.isPlaying && !critical) AlarmPlayer.stop(this)
                // The check runs inside the monitoring service.
                if (s.visitTime != 0L && !s.monitoring) MonitorService.start(this)
                toast(result)
                render()
            }
        }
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
