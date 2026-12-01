package com.kotel.monitor

import android.content.Context

class Settings(context: Context) {
    private val p = context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var endpoint: String
        get() = p.getString("endpoint", TuyaClient.REGIONS.values.first())!!
        set(v) = p.edit().putString("endpoint", v).apply()
    var accessId: String
        get() = p.getString("accessId", "")!!
        set(v) = p.edit().putString("accessId", v.trim()).apply()
    var accessSecret: String
        get() = p.getString("accessSecret", "")!!
        set(v) = p.edit().putString("accessSecret", v.trim()).apply()
    var deviceId: String
        get() = p.getString("deviceId", "")!!
        set(v) = p.edit().putString("deviceId", v.trim()).apply()
    var tempCode: String
        get() = p.getString("tempCode", "")!!
        set(v) = p.edit().putString("tempCode", v.trim()).apply()
    /** Raw value is divided by 10^scale (Tuya "scale"). */
    var scale: Int
        get() = p.getInt("scale", 1)
        set(v) = p.edit().putInt("scale", v).apply()

    var highEnabled: Boolean
        get() = p.getBoolean("highEnabled", true)
        set(v) = p.edit().putBoolean("highEnabled", v).apply()
    var high: Double
        get() = p.getFloat("high", 80f).toDouble()
        set(v) = p.edit().putFloat("high", v.toFloat()).apply()
    var lowEnabled: Boolean
        get() = p.getBoolean("lowEnabled", true)
        set(v) = p.edit().putBoolean("lowEnabled", v).apply()
    var low: Double
        get() = p.getFloat("low", 30f).toDouble()
        set(v) = p.edit().putFloat("low", v.toFloat()).apply()
    var offlineEnabled: Boolean
        get() = p.getBoolean("offlineEnabled", true)
        set(v) = p.edit().putBoolean("offlineEnabled", v).apply()
    var hysteresis: Double
        get() = p.getFloat("hysteresis", 1f).toDouble()
        set(v) = p.edit().putFloat("hysteresis", v.toFloat()).apply()
    var repeatMinutes: Int
        get() = p.getInt("repeatMinutes", 10)
        set(v) = p.edit().putInt("repeatMinutes", v).apply()
    var intervalSeconds: Int
        get() = p.getInt("intervalSeconds", 60)
        set(v) = p.edit().putInt("intervalSeconds", v).apply()
    /** Alert when the cloud has been unreachable this many polls in a row; 0 = never. */
    var cloudFailAlertAfter: Int
        get() = p.getInt("cloudFailAlertAfter", 5)
        set(v) = p.edit().putInt("cloudFailAlertAfter", v).apply()

    // Alarm ("будильник") options.
    var alarmEnabled: Boolean
        get() = p.getBoolean("alarmEnabled", true)
        set(v) = p.edit().putBoolean("alarmEnabled", v).apply()
    var alarmMaxVolume: Boolean
        get() = p.getBoolean("alarmMaxVolume", true)
        set(v) = p.edit().putBoolean("alarmMaxVolume", v).apply()
    var alarmVibrate: Boolean
        get() = p.getBoolean("alarmVibrate", true)
        set(v) = p.edit().putBoolean("alarmVibrate", v).apply()
    /** Ringtone URI; empty = system alarm sound. */
    var alarmUri: String
        get() = p.getString("alarmUri", "")!!
        set(v) = p.edit().putString("alarmUri", v).apply()
    /** No alarm sound until this time (ms). */
    var muteUntil: Long
        get() = p.getLong("muteUntil", 0)
        set(v) = p.edit().putLong("muteUntil", v).apply()

    var riseEnabled: Boolean
        get() = p.getBoolean("riseEnabled", false)
        set(v) = p.edit().putBoolean("riseEnabled", v).apply()
    var riseDelta: Double
        get() = p.getFloat("riseDelta", 5f).toDouble()
        set(v) = p.edit().putFloat("riseDelta", v.toFloat()).apply()

    /** Relay state from the last poll: 1 on, 0 off, -1 unknown. */
    var lastRelay: Int
        get() = p.getInt("lastRelay", -1)
        set(v) = p.edit().putInt("lastRelay", v).apply()
    var lastRise: Float
        get() = p.getFloat("lastRise", Float.NaN)
        set(v) = p.edit().putFloat("lastRise", v).apply()
    /** Comma separated names of active alerts. */
    var activeAlerts: String
        get() = p.getString("activeAlerts", "")!!
        set(v) = p.edit().putString("activeAlerts", v).apply()

    // "Я был у котла" check.
    var visitTime: Long
        get() = p.getLong("visitTime", 0)
        set(v) = p.edit().putLong("visitTime", v).apply()
    var visitTemp: Float
        get() = p.getFloat("visitTemp", Float.NaN)
        set(v) = p.edit().putFloat("visitTemp", v).apply()
    var visitMax: Float
        get() = p.getFloat("visitMax", Float.NaN)
        set(v) = p.edit().putFloat("visitMax", v).apply()
    /** Result of the last finished check: "", "ROSE" or "FAILED". */
    var visitResult: String
        get() = p.getString("visitResult", "")!!
        set(v) = p.edit().putString("visitResult", v).apply()
    var visitWaitMinutes: Int
        get() = p.getInt("visitWaitMinutes", 60)
        set(v) = p.edit().putInt("visitWaitMinutes", v).apply()
    var visitRiseDelta: Double
        get() = p.getFloat("visitRiseDelta", 3f).toDouble()
        set(v) = p.edit().putFloat("visitRiseDelta", v.toFloat()).apply()

    /** When "Я был у котла" was last pressed (for the quiet period); 0 = none. */
    var lastVisitAt: Long
        get() = p.getLong("lastVisitAt", 0)
        set(v) = p.edit().putLong("lastVisitAt", v).apply()

    fun inVisitGrace(now: Long) = VisitCheck.inGrace(lastVisitAt, now, visitWaitMinutes)

    fun startVisit(now: Long, temp: Double) {
        lastVisitAt = now
        visitTime = now
        visitTemp = temp.toFloat()
        visitMax = temp.toFloat()
        visitResult = ""
    }

    fun cancelVisit() {
        lastVisitAt = 0
        visitTime = 0
        visitResult = ""
    }

    // "Пора подбросить дрова" forecast.
    var refuelEnabled: Boolean
        get() = p.getBoolean("refuelEnabled", true)
        set(v) = p.edit().putBoolean("refuelEnabled", v).apply()
    var refuelTemp: Double
        get() = p.getFloat("refuelTemp", 45f).toDouble()
        set(v) = p.edit().putFloat("refuelTemp", v.toFloat()).apply()
    var refuelLeadMinutes: Int
        get() = p.getInt("refuelLeadMinutes", 30)
        set(v) = p.edit().putInt("refuelLeadMinutes", v).apply()
    var refuelAlarm: Boolean
        get() = p.getBoolean("refuelAlarm", false)
        set(v) = p.edit().putBoolean("refuelAlarm", v).apply()

    var voiceEnabled: Boolean
        get() = p.getBoolean("voiceEnabled", true)
        set(v) = p.edit().putBoolean("voiceEnabled", v).apply()

    // Morning report.
    var reportEnabled: Boolean
        get() = p.getBoolean("reportEnabled", true)
        set(v) = p.edit().putBoolean("reportEnabled", v).apply()
    var reportHour: Int
        get() = p.getInt("reportHour", 8)
        set(v) = p.edit().putInt("reportHour", v).apply()
    var lastReportDay: String
        get() = p.getString("lastReportDay", "")!!
        set(v) = p.edit().putString("lastReportDay", v).apply()

    // Fuel economy.
    var fuelJson: String
        get() = p.getString("fuelJson", "")!!
        set(v) = p.edit().putString("fuelJson", v).apply()
    var lowStockUnits: Double
        get() = p.getFloat("lowStockUnits", 2f).toDouble()
        set(v) = p.edit().putFloat("lowStockUnits", v.toFloat()).apply()

    fun fuel(): FuelBook = FuelBook.fromJson(fuelJson)
    fun saveFuel(book: FuelBook) { fuelJson = book.toJson() }

    // Weather.
    var city: String
        get() = p.getString("city", "")!!
        set(v) = p.edit().putString("city", v).apply()
    var lat: Double
        get() = p.getFloat("lat", Float.NaN).toDouble()
        set(v) = p.edit().putFloat("lat", v.toFloat()).apply()
    var lon: Double
        get() = p.getFloat("lon", Float.NaN).toDouble()
        set(v) = p.edit().putFloat("lon", v.toFloat()).apply()
    var lastOutdoor: Float
        get() = p.getFloat("lastOutdoor", Float.NaN)
        set(v) = p.edit().putFloat("lastOutdoor", v).apply()
    var lastOutdoorAt: Long
        get() = p.getLong("lastOutdoorAt", 0)
        set(v) = p.edit().putLong("lastOutdoorAt", v).apply()

    fun hasLocation() = !lat.isNaN() && !lon.isNaN()

    // Maintenance.
    var ashEveryUnits: Double
        get() = p.getFloat("ashEveryUnits", 5f).toDouble()
        set(v) = p.edit().putFloat("ashEveryUnits", v.toFloat()).apply()
    var cleanEveryUnits: Double
        get() = p.getFloat("cleanEveryUnits", 30f).toDouble()
        set(v) = p.edit().putFloat("cleanEveryUnits", v.toFloat()).apply()
    var cleanEveryDays: Int
        get() = p.getInt("cleanEveryDays", 14)
        set(v) = p.edit().putInt("cleanEveryDays", v).apply()

    private fun lastDone(id: String): Long {
        val v = p.getLong("maint_${id}_last", 0)
        if (v != 0L) return v
        val now = System.currentTimeMillis()
        p.edit().putLong("maint_${id}_last", now).apply() // start counting from first use
        return now
    }

    fun maintTasks(): List<MaintTask> = listOf(
        MaintTask("ash", "Выгрести золу", "🧹", ashEveryUnits, 0, lastDone("ash")),
        MaintTask("clean", "Почистить котёл и дымоход", "🧽", cleanEveryUnits, cleanEveryDays, lastDone("clean")),
    ).filter { it.everyUnits > 0 || it.everyDays > 0 }

    fun markDone(id: String, now: Long = System.currentTimeMillis()) =
        p.edit().putLong("maint_${id}_last", now).apply()

    /** Notify once per cycle: remembers the cycle (lastDoneAt) we already notified for. */
    fun maintNotified(task: MaintTask) = p.getLong("maint_${task.id}_notified", -1) == task.lastDoneAt
    fun setMaintNotified(task: MaintTask) = p.edit().putLong("maint_${task.id}_notified", task.lastDoneAt).apply()

    /** Season budget in lei; 0 = not set. */
    var budget: Double
        get() = p.getFloat("budget", 0f).toDouble()
        set(v) = p.edit().putFloat("budget", v.toFloat()).apply()

    var monitoring: Boolean
        get() = p.getBoolean("monitoring", false)
        set(v) = p.edit().putBoolean("monitoring", v).apply()

    // Last reading, shown in the UI.
    var lastTemp: Float
        get() = p.getFloat("lastTemp", Float.NaN)
        set(v) = p.edit().putFloat("lastTemp", v).apply()
    var lastOnline: Boolean
        get() = p.getBoolean("lastOnline", false)
        set(v) = p.edit().putBoolean("lastOnline", v).apply()
    var lastUpdate: Long
        get() = p.getLong("lastUpdate", 0)
        set(v) = p.edit().putLong("lastUpdate", v).apply()
    var lastError: String
        get() = p.getString("lastError", "")!!
        set(v) = p.edit().putString("lastError", v).apply()

    /** All monitoring-relevant settings, to detect changes. */
    fun signature() = listOf(
        endpoint, accessId, accessSecret, deviceId, tempCode, scale, highEnabled, high, lowEnabled, low,
        offlineEnabled, hysteresis, repeatMinutes, intervalSeconds, cloudFailAlertAfter, riseEnabled, riseDelta,
    ).joinToString("|")

    fun isConfigured() = accessId.isNotEmpty() && accessSecret.isNotEmpty() && deviceId.isNotEmpty()

    fun alertConfig() = AlertConfig(
        highEnabled = highEnabled, high = high,
        lowEnabled = lowEnabled, low = low,
        offlineEnabled = offlineEnabled,
        hysteresis = hysteresis, repeatMinutes = repeatMinutes,
        riseEnabled = riseEnabled, riseDelta = riseDelta,
    )

    /** Relay data point code, e.g. "switch_1". */
    fun relayCode(snapshot: DeviceSnapshot): String? =
        listOf("switch_1", "switch", "switch_on").firstOrNull { snapshot.status[it] is Boolean }

    fun client() = TuyaClient(endpoint, accessId, accessSecret)

    fun temperatureOf(snapshot: DeviceSnapshot): Double? {
        val code = tempCode.ifEmpty { TuyaClient.guessTemperatureCode(snapshot.status) ?: return null }
        val raw = snapshot.status[code] as? Number ?: return null
        var v = raw.toDouble()
        repeat(scale.coerceIn(0, 6)) { v /= 10.0 }
        return v
    }
}
