package com.kotel.monitor

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Outdoor temperature from Open-Meteo (free, no key). */
object Weather {
    data class Place(val name: String, val lat: Double, val lon: Double)

    fun geocode(query: String): Place? {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val json = get("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=1&language=ru&format=json")
        val r = json.optJSONArray("results")?.optJSONObject(0) ?: return null
        val name = listOf(r.optString("name"), r.optString("country")).filter { it.isNotBlank() }.joinToString(", ")
        return Place(name, r.getDouble("latitude"), r.getDouble("longitude"))
    }

    fun currentTemp(lat: Double, lon: Double): Double {
        val json = get("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m")
        return json.getJSONObject("current").getDouble("temperature_2m")
    }

    private fun get(url: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15000
            c.readTimeout = 15000
            return JSONObject(c.inputStream.bufferedReader().use { it.readText() })
        } finally {
            c.disconnect()
        }
    }
}
