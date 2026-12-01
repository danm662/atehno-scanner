package com.kotel.monitor

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Snapshot of the device as reported by the Tuya cloud. */
data class DeviceSnapshot(
    val name: String,
    val online: Boolean,
    /** Raw data points: code -> value (Number, Boolean or String). */
    val status: Map<String, Any?>,
)

class TuyaException(message: String, val code: Int? = null) : Exception(message)

/**
 * Minimal Tuya OpenAPI client (Cloud project, "Smart Home" data center).
 * Signing follows the current Tuya scheme (HMAC-SHA256 over client_id + token + t + nonce + stringToSign).
 */
class TuyaClient(
    private val endpoint: String,
    private val accessId: String,
    private val accessSecret: String,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private var token: String? = null

    /** Why the extended data point request failed, for diagnostics. */
    var shadowError: String? = null
        private set
    private var tokenExpiresAt: Long = 0

    fun getDevice(deviceId: String): DeviceSnapshot {
        val id = deviceId.trim()
        val detail = try {
            request("GET", "/v1.0/devices/$id")
        } catch (e: TuyaException) {
            if (e.code == null) throw e
            request("GET", "/v1.0/iot-03/devices/$id")
        }
        val result = detail.optJSONObject("result") ?: throw TuyaException("Пустой ответ облака")
        var statusArr = result.optJSONArray("status")
        if (statusArr == null || statusArr.length() == 0) {
            statusArr = request("GET", "/v1.0/devices/$id/status").optJSONArray("result") ?: JSONArray()
        }
        val status = LinkedHashMap(parseStatus(statusArr))
        // Standard "status" only lists data points mapped to the Tuya standard instruction set.
        // Many sensors (e.g. temperature relays) expose temperature only as a non-standard DP,
        // which the shadow properties endpoint returns.
        try {
            val props = request("GET", "/v2.0/cloud/thing/$id/shadow/properties")
                .optJSONObject("result")?.optJSONArray("properties")
            if (props != null) {
                for ((k, v) in parseStatus(props)) if (!status.containsKey(k) || status[k] == null || status[k] == "") status[k] = v
            }
            shadowError = null
        } catch (e: TuyaException) {
            // Endpoint not available for this project; use standard status only.
            shadowError = e.message
        }
        return DeviceSnapshot(
            name = result.optString("name", id),
            online = result.optBoolean("online", result.optBoolean("is_online", false)),
            status = status,
        )
    }

    /** Returns the "scale" of a numeric status code from the device specification, or null. */
    fun getScale(deviceId: String, code: String): Int? {
        try {
            getScaleFromSpec(deviceId, code)?.let { return it }
        } catch (_: TuyaException) {
        }
        return getScaleFromModel(deviceId, code)
    }

    /** Thing model (v2.0) covers non-standard data points too. */
    private fun getScaleFromModel(deviceId: String, code: String): Int? {
        val model = request("GET", "/v2.0/cloud/thing/${deviceId.trim()}/model").optJSONObject("result")
            ?.optString("model")?.takeIf { it.isNotEmpty() } ?: return null
        return scaleFromModelJson(model, code)
    }

    private fun getScaleFromSpec(deviceId: String, code: String): Int? {
        val spec = request("GET", "/v1.0/devices/${deviceId.trim()}/specifications").optJSONObject("result") ?: return null
        for (listName in listOf("status", "functions")) {
            val arr = spec.optJSONArray(listName) ?: continue
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                if (item.optString("code") != code) continue
                val values = item.optString("values")
                if (values.isNullOrEmpty()) continue
                return try {
                    val v = JSONObject(values)
                    if (v.has("scale")) v.getInt("scale") else null
                } catch (_: Exception) {
                    null
                }
            }
        }
        return null
    }

    private fun ensureToken(): String {
        val now = clock()
        token?.let { if (now < tokenExpiresAt) return it }
        val json = request("GET", "/v1.0/token?grant_type=1", withToken = false)
        val result = json.optJSONObject("result") ?: throw TuyaException("Не удалось получить токен")
        val t = result.getString("access_token")
        token = t
        // Refresh one minute before real expiry.
        tokenExpiresAt = now + (result.optLong("expire_time", 3600) - 60).coerceAtLeast(60) * 1000
        return t
    }

    /** Sends a command, e.g. code "switch_1" value true. */
    fun sendCommand(deviceId: String, code: String, value: Any) {
        val body = JSONObject().put(
            "commands", JSONArray().put(JSONObject().put("code", code).put("value", value))
        ).toString()
        request("POST", "/v1.0/devices/${deviceId.trim()}/commands", body = body)
    }

    private fun request(
        method: String, pathWithQuery: String, withToken: Boolean = true, body: String = "",
    ): JSONObject {
        val accessToken = if (withToken) ensureToken() else ""
        val t = clock().toString()
        val nonce = UUID.randomUUID().toString().replace("-", "")
        val sign = sign(accessId, accessSecret, accessToken, t, nonce, method, pathWithQuery, body)

        val conn = URL(endpoint.trimEnd('/') + pathWithQuery).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 15000
            conn.readTimeout = 15000
            conn.setRequestProperty("client_id", accessId)
            conn.setRequestProperty("sign", sign)
            conn.setRequestProperty("t", t)
            conn.setRequestProperty("nonce", nonce)
            conn.setRequestProperty("sign_method", "HMAC-SHA256")
            if (withToken) conn.setRequestProperty("access_token", accessToken)
            if (body.isNotEmpty()) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            val json = try {
                JSONObject(body)
            } catch (_: Exception) {
                throw TuyaException("HTTP ${conn.responseCode}: неожиданный ответ")
            }
            if (!json.optBoolean("success", false)) {
                val code = json.optInt("code", -1)
                if (code == 1010 || code == 1011) token = null // token invalid / expired
                throw TuyaException(describeError(code, json.optString("msg")), code)
            }
            return json
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val EMPTY_BODY_SHA256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"

        val REGIONS = linkedMapOf(
            "Центральная Европа" to "https://openapi.tuyaeu.com",
            "Западная Европа" to "https://openapi-weaz.tuyaeu.com",
            "Америка (запад)" to "https://openapi.tuyaus.com",
            "Америка (восток)" to "https://openapi-ueaz.tuyaus.com",
            "Китай" to "https://openapi.tuyacn.com",
            "Индия" to "https://openapi.tuyain.com",
        )

        fun sign(
            clientId: String, secret: String, accessToken: String, t: String, nonce: String,
            method: String, pathWithQuery: String, body: String,
        ): String {
            val contentHash = if (body.isEmpty()) EMPTY_BODY_SHA256 else sha256Hex(body)
            val stringToSign = "$method\n$contentHash\n\n${canonicalUrl(pathWithQuery)}"
            val str = clientId + accessToken + t + nonce + stringToSign
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
            return mac.doFinal(str.toByteArray(Charsets.UTF_8)).toHex().uppercase()
        }

        /** Path plus query parameters sorted by key, as Tuya expects. */
        fun canonicalUrl(pathWithQuery: String): String {
            val idx = pathWithQuery.indexOf('?')
            if (idx < 0) return pathWithQuery
            val path = pathWithQuery.substring(0, idx)
            val params = pathWithQuery.substring(idx + 1).split('&').filter { it.isNotEmpty() }
                .sortedBy { it.substringBefore('=') }
            return if (params.isEmpty()) path else path + "?" + params.joinToString("&")
        }

        fun parseStatus(arr: JSONArray): Map<String, Any?> {
            val map = linkedMapOf<String, Any?>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                map[o.optString("code")] = if (o.isNull("value")) null else o.get("value")
            }
            return map
        }

        fun scaleFromModelJson(model: String, code: String): Int? = try {
            val services = JSONObject(model).optJSONArray("services") ?: JSONArray()
            var found: Int? = null
            for (i in 0 until services.length()) {
                val props = services.optJSONObject(i)?.optJSONArray("properties") ?: continue
                for (j in 0 until props.length()) {
                    val p = props.optJSONObject(j) ?: continue
                    if (p.optString("code") != code) continue
                    val spec = p.optJSONObject("typeSpec") ?: continue
                    if (spec.has("scale")) found = spec.getInt("scale")
                }
            }
            found
        } catch (_: Exception) {
            null
        }

        /** Picks the most likely temperature data point code. */
        fun guessTemperatureCode(status: Map<String, Any?>): String? {
            val preferred = listOf("temp_current", "va_temperature", "temp_value", "temperature", "cur_temp", "temp_current_f")
            preferred.firstOrNull { status[it] is Number }?.let { return it }
            return status.entries.firstOrNull { (k, v) ->
                v is Number && k.contains("temp", ignoreCase = true) && !k.contains("set", ignoreCase = true)
            }?.key
        }

        private fun describeError(code: Int, msg: String?): String = when (code) {
            1004 -> "Неверная подпись: проверьте Access Secret"
            1010, 1011 -> "Токен недействителен, повторю запрос"
            1106 -> "Нет доступа к устройству: проверьте привязку аккаунта и права (Controllable) в проекте Tuya"
            2009 -> "Неверный Access ID"
            28841105 -> "Нет доступа к API: подпишитесь на сервис IoT Core в проекте Tuya"
            28841101 -> "Пробный период API закончился: продлите IoT Core в кабинете Tuya"
            else -> "Ошибка Tuya $code: ${msg ?: ""}"
        }

        private fun sha256Hex(s: String): String =
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)).toHex()

        private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
    }
}
