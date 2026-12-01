package com.kotel.monitor

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TuyaClientTest {
    // Expected values computed independently (Python hmac/hashlib) from the Tuya signing spec.
    @Test fun tokenSignature() {
        val s = TuyaClient.sign("client123", "secretABC", "", "1700000000000", "n0nce", "GET", "/v1.0/token?grant_type=1", "")
        assertEquals("841F4D05B7592373CC2AC9EAEAED8094887EAF30E51B8C925C49C816ABFB28E2", s)
    }

    @Test fun businessSignatureSortsQuery() {
        val s = TuyaClient.sign("client123", "secretABC", "tok456", "1700000000000", "n0nce", "GET", "/v1.0/devices/abc?b=2&a=1", "")
        assertEquals("B84E5B85633F7F6A4F51094A1D3A0960553490F302A594ADEF1E596481700AB5", s)
    }

    @Test fun guessesTemperatureCode() {
        val status = TuyaClient.parseStatus(
            JSONArray("""[{"code":"switch","value":true},{"code":"temp_current","value":419},{"code":"temp_set","value":50}]""")
        )
        assertEquals("temp_current", TuyaClient.guessTemperatureCode(status))
        assertEquals("va_temp", TuyaClient.guessTemperatureCode(mapOf("temp_set" to 5, "va_temp" to 210)))
        assertNull(TuyaClient.guessTemperatureCode(mapOf("switch" to true)))
    }

    @Test fun scaleFromThingModel() {
        val model = """{"services":[{"properties":[
            {"code":"switch_1","typeSpec":{"type":"bool"}},
            {"code":"temp_current","typeSpec":{"type":"value","scale":1,"min":-200,"max":1200}}]}]}"""
        assertEquals(1, TuyaClient.scaleFromModelJson(model, "temp_current"))
        assertNull(TuyaClient.scaleFromModelJson(model, "switch_1"))
        assertNull(TuyaClient.scaleFromModelJson("not json", "x"))
    }
}
