package ua.deyewidget

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class ApiException(msg: String) : Exception(msg)

/** Minimal client for the Deye Cloud developer API (https://developer.deyecloud.com). */
object DeyeApi {
    const val DEFAULT_BASE = "https://eu1-developer.deyecloud.com/v1.0"

    fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun post(url: String, body: Any, token: String?): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 15000
            c.readTimeout = 20000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
            c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw ApiException("HTTP $code ${text.take(120)}")
            val j = JSONObject(text)
            if (j.has("success") && !j.optBoolean("success")) {
                throw ApiException(j.optString("msg", j.toString().take(120)))
            }
            return j
        } finally {
            c.disconnect()
        }
    }

    fun token(base: String, appId: String, appSecret: String, email: String, pwHash: String): String {
        val body = JSONObject()
            .put("appSecret", appSecret)
            .put("email", email)
            .put("password", pwHash)
        val j = post("$base/account/token?appId=$appId", body, null)
        val t = j.optString("accessToken").ifEmpty {
            j.optJSONObject("data")?.optString("accessToken") ?: ""
        }
        if (t.isEmpty()) throw ApiException("Немає токена: ${j.optString("msg", j.toString().take(120))}")
        return t
    }

    fun firstStation(base: String, token: String): Long {
        val j = post("$base/station/list", JSONObject().put("page", 1).put("size", 20), token)
        val arr = j.optJSONArray("stationList")
            ?: j.optJSONObject("data")?.optJSONArray("stationList")
            ?: throw ApiException("Станцію не знайдено")
        if (arr.length() == 0) throw ApiException("У акаунті немає станцій")
        return arr.getJSONObject(0).getLong("id")
    }

    fun stationLatest(base: String, token: String, stationId: Long): JSONObject {
        val j = post("$base/station/latest", JSONObject().put("stationId", stationId), token)
        return j.optJSONObject("data") ?: j
    }

    /** Finds the inverter serial number of the station, or null. */
    fun findInverterSn(base: String, token: String, stationId: Long): String? {
        val attempts = listOf(
            "station/device" to JSONObject().put("page", 1).put("size", 20)
                .put("stationIds", JSONArray().put(stationId)),
            "station/listWithDevice" to JSONObject().put("page", 1).put("size", 20),
            "device/list" to JSONObject().put("page", 1).put("size", 20),
        )
        var lastErr: Exception? = null
        for ((path, body) in attempts) {
            try {
                val j = post("$base/$path", body, token)
                val found = collect(j) { it.has("deviceSn") }
                val inv = found.firstOrNull { it.optString("deviceType").equals("INVERTER", true) }
                    ?: found.firstOrNull { !it.optString("deviceType").contains("COLLECTOR", true) }
                    ?: found.firstOrNull()
                val sn = inv?.optString("deviceSn")?.takeIf { it.isNotEmpty() }
                if (sn != null) return sn
            } catch (e: Exception) {
                lastErr = e
            }
        }
        if (lastErr != null) throw lastErr
        return null
    }

    /** Returns all key/value measure points of the device. */
    fun deviceLatest(base: String, token: String, sn: String): Map<String, String> {
        val j = post("$base/device/latest", JSONObject().put("deviceList", JSONArray().put(sn)), token)
        val out = LinkedHashMap<String, String>()
        collect(j) { it.has("key") && it.has("value") }.forEach {
            out[it.optString("key")] = it.optString("value")
        }
        return out
    }

    private fun collect(node: Any?, pred: (JSONObject) -> Boolean): List<JSONObject> {
        val res = mutableListOf<JSONObject>()
        fun walk(n: Any?) {
            when (n) {
                is JSONObject -> {
                    if (pred(n)) res.add(n)
                    val keys = n.keys()
                    while (keys.hasNext()) walk(n.opt(keys.next()))
                }
                is JSONArray -> for (i in 0 until n.length()) walk(n.opt(i))
            }
        }
        walk(node)
        return res
    }
}
