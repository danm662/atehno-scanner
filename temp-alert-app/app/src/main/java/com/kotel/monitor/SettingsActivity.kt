package com.kotel.monitor

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Intent
import android.media.RingtoneManager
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
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.concurrent.thread

class SettingsActivity : AppCompatActivity() {
    private lateinit var s: Settings
    private val ui = Handler(Looper.getMainLooper())
    private val regions = TuyaClient.REGIONS.entries.toList()

    private val tvTestResult by lazy { findViewById<TextView>(R.id.tvTestResult) }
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
    private val swAlarm by lazy { findViewById<CompoundButton>(R.id.swAlarm) }
    private val swMaxVolume by lazy { findViewById<CompoundButton>(R.id.swMaxVolume) }
    private val swVibrate by lazy { findViewById<CompoundButton>(R.id.swVibrate) }
    private val tvRingtone by lazy { findViewById<TextView>(R.id.tvRingtone) }
    private val cbRise by lazy { findViewById<CheckBox>(R.id.cbRise) }
    private val etRise by lazy { findViewById<EditText>(R.id.etRise) }
    private val etVisitWait by lazy { findViewById<EditText>(R.id.etVisitWait) }
    private val etVisitDelta by lazy { findViewById<EditText>(R.id.etVisitDelta) }
    private val swVoice by lazy { findViewById<CompoundButton>(R.id.swVoice) }
    private val swRefuel by lazy { findViewById<CompoundButton>(R.id.swRefuel) }
    private val swRefuelAlarm by lazy { findViewById<CompoundButton>(R.id.swRefuelAlarm) }
    private val etRefuelTemp by lazy { findViewById<EditText>(R.id.etRefuelTemp) }
    private val etRefuelLead by lazy { findViewById<EditText>(R.id.etRefuelLead) }
    private val swReport by lazy { findViewById<CompoundButton>(R.id.swReport) }
    private val etReportHour by lazy { findViewById<EditText>(R.id.etReportHour) }
    private val etLowStock by lazy { findViewById<EditText>(R.id.etLowStock) }
    private val etCity by lazy { findViewById<EditText>(R.id.etCity) }
    private val tvCity by lazy { findViewById<TextView>(R.id.tvCity) }
    private val etAsh by lazy { findViewById<EditText>(R.id.etAsh) }
    private val etCleanUnits by lazy { findViewById<EditText>(R.id.etCleanUnits) }
    private val etCleanDays by lazy { findViewById<EditText>(R.id.etCleanDays) }

    private val pickRingtone = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val uri: Uri? = if (Build.VERSION.SDK_INT >= 33) {
            r.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            r.data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        }
        if (r.resultCode == RESULT_OK) {
            s.alarmUri = uri?.toString() ?: ""
            renderRingtone()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        s = Settings(this)
        applyInsets(this, R.id.scroll, R.id.root)

        spRegion.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, regions.map { it.key })
        loadForm()

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        btnTest.setOnClickListener { testConnection() }
        findViewById<Button>(R.id.btnBattery).setOnClickListener { requestIgnoreBattery() }
        findViewById<Button>(R.id.btnTestAlarm).setOnClickListener {
            saveForm(quiet = true)
            testAlarm(this, s)
        }
        findViewById<Button>(R.id.btnRingtone).setOnClickListener {
            pickRingtone.launch(
                Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM or RingtoneManager.TYPE_RINGTONE)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Мелодия тревоги")
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                    .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                    .putExtra(
                        RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                        s.alarmUri.takeIf { it.isNotEmpty() }?.let { Uri.parse(it) }
                            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    )
            )
        }
        findViewById<Button>(R.id.btnFullScreen).setOnClickListener { requestFullScreen() }
        findViewById<Button>(R.id.btnCity).setOnClickListener { findCity() }
    }

    override fun onResume() {
        super.onResume()
        val fsBtn = findViewById<Button>(R.id.btnFullScreen)
        val allowed = Build.VERSION.SDK_INT < 34 ||
            getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
        fsBtn.text = if (allowed) "Показ поверх блокировки разрешён ✅" else "Разрешить показ поверх блокировки"
    }

    override fun onPause() {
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
        swAlarm.isChecked = s.alarmEnabled
        swMaxVolume.isChecked = s.alarmMaxVolume
        swVibrate.isChecked = s.alarmVibrate
        cbRise.isChecked = s.riseEnabled
        etRise.setText(num(s.riseDelta))
        etVisitWait.setText(s.visitWaitMinutes.toString())
        etVisitDelta.setText(num(s.visitRiseDelta))
        swVoice.isChecked = s.voiceEnabled
        swRefuel.isChecked = s.refuelEnabled
        swRefuelAlarm.isChecked = s.refuelAlarm
        etRefuelTemp.setText(num(s.refuelTemp))
        etRefuelLead.setText(s.refuelLeadMinutes.toString())
        swReport.isChecked = s.reportEnabled
        etReportHour.setText(s.reportHour.toString())
        etLowStock.setText(num(s.lowStockUnits))
        etCity.setText(s.city)
        if (s.hasLocation()) tvCity.text = "📍 ${s.city}" + (s.lastOutdoor.takeUnless { it.isNaN() }
            ?.let { String.format(java.util.Locale.US, " · сейчас %+.0f°", it) } ?: "")
        etAsh.setText(num(s.ashEveryUnits))
        etCleanUnits.setText(num(s.cleanEveryUnits))
        etCleanDays.setText(s.cleanEveryDays.toString())
        renderRingtone()
    }

    private fun renderRingtone() {
        val name = s.alarmUri.takeIf { it.isNotEmpty() }?.let {
            try {
                RingtoneManager.getRingtone(this, Uri.parse(it))?.getTitle(this)
            } catch (_: Exception) {
                null
            }
        } ?: "стандартный будильник"
        tvRingtone.text = "Мелодия: $name"
    }

    /** Validates and stores the form. Returns false (and shows why) when a number is invalid. */
    private fun saveForm(quiet: Boolean = false): Boolean {
        val high = etHigh.dbl()
        val low = etLow.dbl()
        val hyst = etHyst.dbl()
        val rise = etRise.dbl()
        val visitWait = etVisitWait.text.toString().trim().toIntOrNull()
        val visitDelta = etVisitDelta.dbl()
        val refuelTemp = etRefuelTemp.dbl()
        val refuelLead = etRefuelLead.text.toString().trim().toIntOrNull()
        val reportHour = etReportHour.text.toString().trim().toIntOrNull()
        val repeat = etRepeat.text.toString().trim().toIntOrNull()
        val interval = etInterval.text.toString().trim().toIntOrNull()
        val scale = etScale.text.toString().trim().toIntOrNull()
        val cloudFail = etCloudFail.text.toString().trim().toIntOrNull()
        if (high == null || low == null || hyst == null || rise == null || visitWait == null || visitDelta == null ||
            refuelTemp == null || refuelLead == null || reportHour == null ||
            repeat == null || interval == null ||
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
        s.alarmEnabled = swAlarm.isChecked
        s.alarmMaxVolume = swMaxVolume.isChecked
        s.alarmVibrate = swVibrate.isChecked
        s.riseEnabled = cbRise.isChecked
        s.riseDelta = rise.coerceAtLeast(0.5)
        s.visitWaitMinutes = visitWait.coerceIn(5, 600)
        s.visitRiseDelta = visitDelta.coerceAtLeast(0.5)
        s.voiceEnabled = swVoice.isChecked
        s.refuelEnabled = swRefuel.isChecked
        s.refuelAlarm = swRefuelAlarm.isChecked
        s.refuelTemp = refuelTemp
        s.refuelLeadMinutes = refuelLead.coerceIn(0, 300)
        s.reportEnabled = swReport.isChecked
        s.reportHour = reportHour.coerceIn(0, 23)
        etLowStock.dbl()?.let { s.lowStockUnits = it.coerceAtLeast(0.0) }
        etAsh.dbl()?.let { s.ashEveryUnits = it.coerceAtLeast(0.0) }
        etCleanUnits.dbl()?.let { s.cleanEveryUnits = it.coerceAtLeast(0.0) }
        etCleanDays.text.toString().trim().toIntOrNull()?.let { s.cleanEveryDays = it.coerceAtLeast(0) }
        return true
    }

    @SuppressLint("SetTextI18n")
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

    private fun findCity() {
        val q = etCity.text.toString().trim()
        if (q.isEmpty()) return
        tvCity.text = "Ищу…"
        thread {
            val msg = try {
                val place = Weather.geocode(q)
                if (place == null) "Не нашёл «$q». Попробуйте по-другому, например «Chisinau»" else {
                    val t = Weather.currentTemp(place.lat, place.lon)
                    s.city = place.name
                    s.lat = place.lat
                    s.lon = place.lon
                    s.lastOutdoor = t.toFloat()
                    s.lastOutdoorAt = System.currentTimeMillis()
                    History.outdoor(this).add(System.currentTimeMillis(), t)
                    String.format(java.util.Locale.US, "📍 %s · сейчас %+.0f°", place.name, t)
                }
            } catch (e: Exception) {
                "Ошибка: ${e.message}"
            }
            ui.post { tvCity.text = msg }
        }
    }

    private fun requestFullScreen() {
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                startActivity(
                    Intent(AndroidSettings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName"))
                )
                return
            } catch (_: Exception) {
            }
        }
        // Older Android: allowed by default; open app settings so the user can enable "show on lock screen" (Xiaomi).
        startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        toast("Включите «Показ на экране блокировки» и «Всплывающие окна», если есть")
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
