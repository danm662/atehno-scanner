package com.kotel.monitor

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/** Main screen with three tabs: boiler, fuel, journal. */
class MainActivity : AppCompatActivity() {
    private lateinit var s: Settings
    private lateinit var history: History
    private lateinit var journal: Journal
    private lateinit var fuelPage: FuelPage
    private lateinit var journalPage: JournalPage
    private val ui = Handler(Looper.getMainLooper())
    private var rangeHours = 6
    private var relayBusy = false
    private var visitBusy = false
    private var tab = R.id.nav_home

    private val gauge by lazy { findViewById<GaugeView>(R.id.gauge) }
    private val chart by lazy { findViewById<ChartView>(R.id.chart) }
    private val tvState by lazy { findViewById<TextView>(R.id.tvState) }
    private val tvError by lazy { findViewById<TextView>(R.id.tvError) }
    private val tvAlert by lazy { findViewById<TextView>(R.id.tvAlert) }
    private val cardAlert by lazy { findViewById<View>(R.id.cardAlert) }
    private val btnToggle by lazy { findViewById<Button>(R.id.btnToggle) }

    private val refresher = object : Runnable {
        override fun run() {
            if (tab == R.id.nav_home) renderHome()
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
        fuelPage = FuelPage(this, s)
        journalPage = JournalPage(this)

        // Edge-to-edge: pad page content below the status bar; the bottom bar handles the navigation bar.
        val roots = listOf(R.id.homeRoot, R.id.fuelRoot, R.id.journalRoot).map { findViewById<View>(it) }
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.mainRoot)) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val pad = (16 * resources.displayMetrics.density).toInt()
            roots.forEach { it.setPadding(pad + bars.left, pad + bars.top, pad + bars.right, pad) }
            insets
        }

        findViewById<BottomNavigationView>(R.id.bottomNav).setOnItemSelectedListener {
            showTab(it.itemId)
            true
        }
        findViewById<View>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        btnToggle.setOnClickListener {
            if (s.monitoring) {
                MaterialAlertDialogBuilder(this)
                    .setTitle("Остановить мониторинг?")
                    .setMessage("Тревоги и будильник перестанут работать.")
                    .setPositiveButton("Остановить") { _, _ -> MonitorService.stop(this); renderHome() }
                    .setNegativeButton("Отмена", null)
                    .show()
            } else {
                if (!s.isConfigured()) {
                    toast("Сначала заполните подключение в настройках")
                    startActivity(Intent(this, SettingsActivity::class.java))
                    return@setOnClickListener
                }
                askNotificationPermission()
                MonitorService.start(this)
                renderHome()
            }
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
        findViewById<View>(R.id.tileVisit).setOnClickListener { startVisit() }
        findViewById<View>(R.id.tileBurn).setOnClickListener { FuelUi.burn(this, s) { renderHome() } }
        findViewById<View>(R.id.tileRelay).setOnClickListener { confirmRelay() }
        findViewById<View>(R.id.btnVisitCancel).setOnClickListener {
            s.cancelVisit()
            renderHome()
        }
        findViewById<View>(R.id.cardFuel).setOnClickListener {
            findViewById<BottomNavigationView>(R.id.bottomNav).selectedItemId = R.id.nav_fuel
        }
        askNotificationPermission()
        if (!s.isConfigured()) startActivity(Intent(this, SettingsActivity::class.java))
    }

    override fun onResume() {
        super.onResume()
        showTab(tab)
        ui.post(refresher)
    }

    override fun onPause() {
        ui.removeCallbacks(refresher)
        super.onPause()
    }

    private fun showTab(id: Int) {
        tab = id
        findViewById<View>(R.id.pageHome).visibility = if (id == R.id.nav_home) View.VISIBLE else View.GONE
        findViewById<View>(R.id.pageFuel).visibility = if (id == R.id.nav_fuel) View.VISIBLE else View.GONE
        findViewById<View>(R.id.pageJournal).visibility = if (id == R.id.nav_journal) View.VISIBLE else View.GONE
        when (id) {
            R.id.nav_fuel -> fuelPage.render()
            R.id.nav_journal -> journalPage.render()
            else -> renderHome()
        }
    }

    @SuppressLint("SetTextI18n")
    private fun renderHome() {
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
        // Hero colour follows the state.
        findViewById<View>(R.id.hero).setBackgroundResource(
            when {
                !s.monitoring || t == null || !s.lastOnline -> R.drawable.bg_hero_off
                s.highEnabled && t >= s.high -> R.drawable.bg_hero_hot
                s.lowEnabled && t <= s.low -> R.drawable.bg_hero_cold
                s.highEnabled && t >= s.high - 5 -> R.drawable.bg_hero_warn
                else -> R.drawable.bg_hero_ok
            }
        )

        btnToggle.text = if (s.monitoring) "Остановить" else "Запустить мониторинг"
        val upd = s.lastUpdate
        val time = if (upd == 0L) "" else SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(upd))
        tvState.text = when {
            !s.monitoring -> "Мониторинг выключен"
            upd == 0L -> "Запуск…"
            s.lastOnline -> "🟢 В сети · обновлено $time"
            else -> "🔴 Датчик не в сети · $time"
        }
        val out = s.lastOutdoor
        findViewById<TextView>(R.id.tvOutdoor).apply {
            visibility = if (out.isNaN()) View.GONE else View.VISIBLE
            text = String.format(Locale.US, "🌡 %+.0f°", out)
        }
        val err = s.lastError
        tvError.visibility = if (s.monitoring && err.isNotEmpty()) View.VISIBLE else View.GONE
        tvError.text = err

        val active = s.activeAlerts.split(',').filter { it.isNotEmpty() }
            .mapNotNull { runCatching { AlertKind.valueOf(it) }.getOrNull() }
        var alertText = active.joinToString("\n") { Notifications.titleFor(it, t, s).first }
        if (System.currentTimeMillis() < s.muteUntil) {
            val until = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(s.muteUntil))
            alertText = (alertText + "\n🔕 Будильник приглушён до $until").trim()
        }
        cardAlert.visibility = if (s.monitoring && alertText.isNotEmpty()) View.VISIBLE else View.GONE
        tvAlert.text = alertText

        val rise = s.lastRise
        findViewById<TextView>(R.id.tvTrend).apply {
            text = when {
                rise.isNaN() -> "—"
                rise > 0.2 -> String.format(Locale.US, "↑ +%.1f°", rise)
                else -> "→ ровно"
            }
            setTextColor(if (!rise.isNaN() && rise >= 3) GaugeView.COLOR_WARN else 0xFFFFFFFF.toInt())
        }

        val day = history.load(System.currentTimeMillis() - 24 * 3600_000L)
        findViewById<TextView>(R.id.tvMin).text = day.minOfOrNull { it.temp }?.let { String.format(Locale.US, "%.1f°", it) } ?: "—"
        findViewById<TextView>(R.id.tvMax).text = day.maxOfOrNull { it.temp }?.let { String.format(Locale.US, "%.1f°", it) } ?: "—"
        renderForecast(day, t)
        renderChart(day)
        renderVisit()
        renderMaintenance()

        val book = s.fuel()
        findViewById<TextView>(R.id.tvFuel).text = FuelUi.summary(s)
        findViewById<TextView>(R.id.tvTileBurn).text = book.current()?.let {
            "${it.type.emoji} осталось ${FuelUi.num(book.totalInStock())}"
        } ?: "добавьте топливо"
        findViewById<TextView>(R.id.tvTileRelay).text = when {
            relayBusy -> "…"
            s.lastRelay == 1 -> "включено"
            s.lastRelay == 0 -> "выключено"
            else -> "нет данных"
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

    @SuppressLint("SetTextI18n")
    private fun renderForecast(day: List<History.Point>, t: Double?) {
        val tv = findViewById<TextView>(R.id.tvForecast)
        val now = System.currentTimeMillis()
        val pts = day.filter { it.time >= now - 25 * 60_000L }
        val rate = Forecast.rate(pts.map { it.time }, pts.map { it.temp }, now)
        if (!s.monitoring || t == null || rate == null) {
            tv.visibility = View.GONE
            return
        }
        tv.visibility = View.VISIBLE
        val eta = Forecast.minutesTo(t, s.refuelTemp, rate)
        tv.text = when {
            rate > RefuelLogic.MIN_COOLING -> String.format(Locale.US, "🔥 Греется +%.1f° за 10 мин", rate * 10)
            rate >= -RefuelLogic.MIN_COOLING -> "Температура стабильна"
            eta != null -> {
                val at = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(now + (eta * 60_000).toLong()))
                String.format(Locale.US, "📉 Остывает · до %.0f° около %s (%s)", s.refuelTemp, at, minutesText(eta))
            }
            else -> "📉 Остывает · пора подбросить дрова"
        }
    }

    private fun minutesText(m: Double): String {
        val total = m.toInt()
        return if (total < 60) "через $total мин" else "через ${total / 60} ч ${total % 60} мин"
    }

    @SuppressLint("SetTextI18n")
    private fun renderVisit() {
        val card = findViewById<View>(R.id.cardVisit)
        val title = findViewById<TextView>(R.id.tvVisitTitle)
        val tv = findViewById<TextView>(R.id.tvVisit)
        val pb = findViewById<LinearProgressIndicator>(R.id.pbVisit)
        val cancel = findViewById<View>(R.id.btnVisitCancel)
        val tile = findViewById<TextView>(R.id.tvTileVisit)
        val start = s.visitTime
        val now = System.currentTimeMillis()
        val hm = SimpleDateFormat("HH:mm", Locale.getDefault())
        if (start != 0L) {
            val base = s.visitTemp.toDouble()
            val cur = s.lastTemp.takeUnless { it.isNaN() }?.toDouble()
            val deadline = start + s.visitWaitMinutes * 60_000L
            val diff = if (cur == null) "" else String.format(Locale.US, " (%+.1f°)", cur - base)
            card.visibility = View.VISIBLE
            title.text = "👀 Слежу за розжигом"
            tv.text = "Было ${Notifications.fmt(base)}, сейчас ${Notifications.fmt(cur)}$diff\n" +
                "Нужно +${Notifications.fmt(s.visitRiseDelta)} до ${hm.format(Date(deadline))}, иначе разбужу"
            pb.visibility = View.VISIBLE
            pb.progress = (((now - start).toDouble() / (deadline - start)) * 1000).toInt().coerceIn(0, 1000)
            cancel.visibility = View.VISIBLE
            tile.text = if (visitBusy) "замеряю…" else "слежу до ${hm.format(Date(deadline))}"
        } else {
            pb.visibility = View.GONE
            cancel.visibility = View.GONE
            tile.text = if (visitBusy) "замеряю…" else "проверю розжиг"
            when (s.visitResult) {
                "ROSE" -> {
                    card.visibility = View.VISIBLE
                    title.text = "✅ Котёл разгорается"
                    tv.text = "После последнего визита температура выросла — всё хорошо"
                }
                "FAILED" -> {
                    card.visibility = View.VISIBLE
                    title.text = "🪵 Котёл не разгорелся"
                    tv.text = "Температура не выросла после последнего визита"
                }
                else -> card.visibility = View.GONE
            }
        }
    }

    /** Ash / cleaning rows with progress and a "Сделал" button. */
    private fun renderMaintenance() {
        val list = findViewById<LinearLayout>(R.id.maintList)
        list.removeAllViews()
        val book = s.fuel()
        val now = System.currentTimeMillis()
        val tasks = s.maintTasks()
        if (tasks.isEmpty()) {
            list.addView(TextView(this).apply { text = "Напоминания выключены в настройках"; setTextColor(0xFF9AA3B2.toInt()) })
            return
        }
        for (task in tasks) {
            val st = Maintenance.status(task, book, now)
            val row = LayoutInflater.from(this).inflate(R.layout.row_maint, list, false)
            row.findViewById<TextView>(R.id.maintTitle).text = "${task.emoji} ${task.title}" + if (st.due) " — пора!" else ""
            row.findViewById<TextView>(R.id.maintTitle).setTextColor(if (st.due) GaugeView.COLOR_WARN else 0xFFFFFFFF.toInt())
            row.findViewById<TextView>(R.id.maintSub).text = st.describe()
            row.findViewById<LinearProgressIndicator>(R.id.maintBar).apply {
                progress = (st.progress.coerceAtMost(1.0) * 1000).toInt()
                setIndicatorColor(if (st.due) GaugeView.COLOR_WARN else GaugeView.COLOR_OK)
            }
            row.findViewById<MaterialButton>(R.id.maintDone).setOnClickListener {
                s.markDone(task.id)
                toast("${task.emoji} Отмечено: ${task.title.lowercase()}")
                renderHome()
            }
            list.addView(row)
        }
    }

    private fun startVisit() {
        if (visitBusy) return
        visitBusy = true
        renderVisit()
        thread {
            val msg = startVisitNow(this, s)
            ui.post {
                visitBusy = false
                // The check runs inside the monitoring service.
                if (s.visitTime != 0L && !s.monitoring) MonitorService.start(this)
                toast(msg)
                KotelWidget.updateAll(this)
                renderHome()
            }
        }
    }

    private fun confirmRelay() {
        if (!s.isConfigured()) return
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
        renderHome()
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
                renderHome()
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
