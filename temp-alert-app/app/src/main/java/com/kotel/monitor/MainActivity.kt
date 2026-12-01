package com.kotel.monitor

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {
    private lateinit var s: Settings
    private val ui = Handler(Looper.getMainLooper())
    private val regions = TuyaClient.REGIONS.entries.toList()

    private val tvTemp by lazy { findViewById<TextView>(R.id.tvTemp) }
    private val tvState by lazy { findViewById<TextView>(R.id.tvState) }
    private val tvError by lazy { findViewById<TextView>(R.id.tvError) }
    private val tvTestResult by lazy { findViewById<TextView>(R.id.tvTestResult) }
    private val btnToggle by lazy { findViewById<Button>(R.id.btnToggle) }
    private val btnTest by lazy { findViewById<Button>(R.id.btnTest) }
    private val spRegion by lazy { findViewById<Spinner>(R.id.spRegion) }
    private val etAccessId by lazy { findViewById<EditText>(R.id.etAccessId) }
    private val etSecret by lazy { findViewById<EditText>(R.id.etSecret) }
    private val etDeviceId by lazy { findViewById<EditText>(R.id.etDeviceId) }
    private val etCode by lazy { findViewById<EditText>(R.id.etCode) }
    private val etScale by lazy { findViewById<EditText>(R.id.etScale) }
    private val cbHigh by lazy { findViewById<CheckBox>(R.id.cbHigh) }
    private val etHigh by lazy { findViewById<EditText>(R.id.etHigh) }
    private val cbLow by lazy { findViewById<CheckBox>(R.id.cbLow) }
    private val etLow by lazy { findViewById<EditText>(R.id.etLow) }
    private val cbOffline by lazy { findViewById<CheckBox>(R.id.cbOffline) }
    private val etRepeat by lazy { findViewById<EditText>(R.id.etRepeat) }
    private val etHyst by lazy { findViewById<EditText>(R.id.etHyst) }
    private val etInterval by lazy { findViewById<EditText>(R.id.etInterval) }
    private val etCloudFail by lazy { findViewById<EditText>(R.id.etCloudFail) }

    private val refresher = object : Runnable {
        override fun run() {
            renderStatus()
            ui.postDelayed(this, 2000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        s = Settings(this)
        Notifications.createChannels(this)

        val root = findViewById<View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.scroll)) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            val pad = (16 * resources.displayMetrics.density).toInt()
            root.setPadding(pad + bars.left, pad + bars.top, pad + bars.right, pad + bars.bottom)
            insets
        }

        spRegion.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, regions.map { it.key })
        loadForm()

        btnToggle.setOnClickListener {
            if (s.monitoring) {
                MonitorService.stop(this)
            } else {
                if (!saveForm()) return@setOnClickListener
                if (!s.isConfigured()) {
                    toast("Заполните Access ID, Access Secret и Device ID")
                    return@setOnClickListener
                }
                askNotificationPermission()
                MonitorService.start(this)
            }
            renderStatus()
        }
        btnTest.setOnClickListener { testConnection() }
        findViewById<Button>(R.id.btnBattery).setOnClickListener { requestIgnoreBattery() }
        findViewById<Button>(R.id.btnTestAlert).setOnClickListener {
            askNotificationPermission()
            Notifications.showEvent(this, s, AlertEvent.Raised(AlertKind.HIGH, s.high + 1, repeat = false))
        }
        askNotificationPermission()
    }

    override fun onResume() {
        super.onResume()
        ui.post(refresher)
    }

    override fun onPause() {
        ui.removeCallbacks(refresher)
        val before = s.signature()
        // Restart the service only when something actually changed, so active alerts are not re-raised.
        if (saveForm(quiet = true) && s.monitoring && s.signature() != before) MonitorService.start(this)
        super.onPause()
    }

    private fun loadForm() {
        spRegion.setSelection(regions.indexOfFirst { it.value == s.endpoint }.coerceAtLeast(0))
        etAccessId.setText(s.accessId)
        etSecret.setText(s.accessSecret)
        etDeviceId.setText(s.deviceId)
        etCode.setText(s.tempCode)
        etScale.setText(s.scale.toString())
        cbHigh.isChecked = s.highEnabled
        etHigh.setText(num(s.high))
        cbLow.isChecked = s.lowEnabled
        etLow.setText(num(s.low))
        cbOffline.isChecked = s.offlineEnabled
        etRepeat.setText(s.repeatMinutes.toString())
        etHyst.setText(num(s.hysteresis))
        etInterval.setText(s.intervalSeconds.toString())
        etCloudFail.setText(s.cloudFailAlertAfter.toString())
    }

    /** Validates and stores the form. Returns false (and shows why) when a number is invalid. */
    private fun saveForm(quiet: Boolean = false): Boolean {
        val high = etHigh.dbl()
        val low = etLow.dbl()
        val hyst = etHyst.dbl()
        val repeat = etRepeat.text.toString().trim().toIntOrNull()
        val interval = etInterval.text.toString().trim().toIntOrNull()
        val scale = etScale.text.toString().trim().toIntOrNull()
        val cloudFail = etCloudFail.text.toString().trim().toIntOrNull()
        if (high == null || low == null || hyst == null || repeat == null || interval == null ||
            scale == null || cloudFail == null
        ) {
            if (!quiet) toast("Проверьте числа в настройках")
            return false
        }
        if (cbHigh.isChecked && cbLow.isChecked && low >= high) {
            if (!quiet) toast("Нижний порог должен быть меньше верхнего")
            return false
        }
        s.endpoint = regions[spRegion.selectedItemPosition.coerceAtLeast(0)].value
        s.accessId = etAccessId.text.toString()
        s.accessSecret = etSecret.text.toString()
        s.deviceId = etDeviceId.text.toString()
        s.tempCode = etCode.text.toString()
        s.scale = scale.coerceIn(0, 6)
        s.highEnabled = cbHigh.isChecked
        s.high = high
        s.lowEnabled = cbLow.isChecked
        s.low = low
        s.offlineEnabled = cbOffline.isChecked
        s.repeatMinutes = repeat.coerceAtLeast(0)
        s.hysteresis = hyst.coerceAtLeast(0.0)
        s.intervalSeconds = interval.coerceAtLeast(15)
        s.cloudFailAlertAfter = cloudFail.coerceAtLeast(0)
        return true
    }

    @SuppressLint("SetTextI18n")
    private fun renderStatus() {
        btnToggle.text = if (s.monitoring) "Остановить" else "Запустить"
        val t = s.lastTemp
        tvTemp.text = if (t.isNaN()) "—" else String.format(Locale.US, "%.1f°", t)
        val upd = s.lastUpdate
        val time = if (upd == 0L) "" else
            " · обновлено " + SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(upd))
        tvState.text = when {
            !s.monitoring -> "Мониторинг выключен$time"
            upd == 0L -> "Мониторинг запущен…"
            s.lastOnline -> "В сети$time"
            else -> "Датчик НЕ в сети$time"
        }
        val err = s.lastError
        tvError.visibility = if (s.monitoring && err.isNotEmpty()) View.VISIBLE else View.GONE
        tvError.text = err
    }

    private fun testConnection() {
        if (!saveForm()) return
        if (!s.isConfigured()) {
            toast("Заполните Access ID, Access Secret и Device ID")
            return
        }
        btnTest.isEnabled = false
        tvTestResult.visibility = View.VISIBLE
        tvTestResult.text = "Подключаюсь…"
        thread {
            val text = try {
                val c = s.client()
                val snap = c.getDevice(s.deviceId)
                val code = s.tempCode.ifEmpty { TuyaClient.guessTemperatureCode(snap.status) ?: "" }
                val scale = if (code.isEmpty()) null else try {
                    c.getScale(s.deviceId, code)
                } catch (_: Exception) {
                    null
                }
                ui.post {
                    if (code.isNotEmpty() && s.tempCode.isEmpty()) {
                        etCode.setText(code); s.tempCode = code
                    }
                    if (scale != null) {
                        etScale.setText(scale.toString()); s.scale = scale
                    }
                }
                if (scale != null) s.scale = scale
                buildString {
                    append("✅ ${snap.name}: ${if (snap.online) "в сети" else "НЕ в сети"}\n")
                    append("Температура: ${Notifications.fmt(s.temperatureOf(snap))}")
                    append("  (код «$code», scale ${scale ?: s.scale})\n\nВсе данные устройства:\n")
                    snap.status.forEach { (k, v) -> append("  $k = $v\n") }
                    c.shadowError?.let { append("\n(доп. данные недоступны: $it)\n") }
                    if (code.isEmpty()) append("\n⚠ Не нашёл температуру — впишите код вручную.")
                }
            } catch (e: Exception) {
                "❌ ${e.message ?: e.javaClass.simpleName}"
            }
            ui.post {
                tvTestResult.text = text
                btnTest.isEnabled = true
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

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBattery() {
        val pm = getSystemService(PowerManager::class.java)
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            toast("Оптимизация батареи уже отключена ✅")
            return
        }
        try {
            startActivity(
                Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
            )
        } catch (_: Exception) {
            startActivity(Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun EditText.dbl() = text.toString().trim().replace(',', '.').toDoubleOrNull()
    private fun num(d: Double) = if (d == Math.floor(d)) d.toLong().toString() else d.toString()
    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()
}
