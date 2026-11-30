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
        offlineEnabled, hysteresis, repeatMinutes, intervalSeconds, cloudFailAlertAfter,
    ).joinToString("|")

    fun isConfigured() = accessId.isNotEmpty() && accessSecret.isNotEmpty() && deviceId.isNotEmpty()

    fun alertConfig() = AlertConfig(
        highEnabled = highEnabled, high = high,
        lowEnabled = lowEnabled, low = low,
        offlineEnabled = offlineEnabled,
        hysteresis = hysteresis, repeatMinutes = repeatMinutes,
    )

    fun client() = TuyaClient(endpoint, accessId, accessSecret)

    fun temperatureOf(snapshot: DeviceSnapshot): Double? {
        val code = tempCode.ifEmpty { TuyaClient.guessTemperatureCode(snapshot.status) ?: return null }
        val raw = snapshot.status[code] as? Number ?: return null
        var v = raw.toDouble()
        repeat(scale.coerceIn(0, 6)) { v /= 10.0 }
        return v
    }
}
