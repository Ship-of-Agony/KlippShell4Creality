package com.shipofagony.klippshell4creality

import android.net.Uri
import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class MoonrakerPollManager(
    private val getHostIp: () -> String,
    private val getCurrentActiveUrl: () -> String,
    private val onDataFetched: (String) -> Unit
) {
    private var pollingJob: Job? = null
    private var cachedMoonrakerUrl: URL? = null

    var knownChamberSensor: String? = "temperature_sensor chamber_temp"
    var knownChamberHeater: String? = "heater_generic chamber_heater"
    var knownFilamentSensor: String? = null
        private set

    private var hasScannedFilamentSensor = false
    private var cachedChamberQueryString: String = "&temperature_sensor%20chamber_temp&heater_generic%20chamber_heater"

    val chamberSensorsToTry = listOf(
        "temperature_sensor chamber_temp",
        "temperature_sensor chamber",
        "temperature_sensor enclosure_temp",
        "temperature_sensor enclosure"
    )
    val chamberHeatersToTry = listOf(
        "heater_generic chamber_heater",
        "heater_generic chamber",
        "heater_generic enclosure_heater",
        "enclosure_heater"
    )

    fun updateMoonrakerUrl() {
        val host = getHostIp()
        if (host.isEmpty()) {
            cachedMoonrakerUrl = null
            return
        }
        try {
            val filamentPart = knownFilamentSensor?.takeIf { it.isNotBlank() }?.let { "&${Uri.encode(it)}" } ?: ""
            val qs = "&webhooks&pause_resume&load_ai&output_pin%20fan0&output_pin%20fan2&temperature_fan%20chamber_fan&output_pin%20LED$cachedChamberQueryString$filamentPart"
            cachedMoonrakerUrl = URL("http://$host:7125/printer/objects/query?extruder&heater_bed&print_stats&display_status$qs")
        } catch (_: Exception) {
            cachedMoonrakerUrl = null
        }
    }

    fun runChamberAutoSearch(status: JSONObject) {
        for (sensor in chamberSensorsToTry) {
            if (status.has(sensor)) {
                knownChamberSensor = sensor
                break
            }
        }
        for (heater in chamberHeatersToTry) {
            if (status.has(heater)) {
                knownChamberHeater = heater
                break
            }
        }
        cachedChamberQueryString = "&${Uri.encode(knownChamberSensor)}&${Uri.encode(knownChamberHeater)}"
        updateMoonrakerUrl()
    }

    private fun discoverFilamentSensorOnce() {
        if (hasScannedFilamentSensor) return
        val host = getHostIp()
        if (host.isEmpty()) return
        hasScannedFilamentSensor = true

        var conn: HttpURLConnection? = null
        try {
            conn = (URL("http://$host:7125/printer/objects/list").openConnection() as HttpURLConnection).apply {
                connectTimeout = 2000
                readTimeout = 2500
                useCaches = false
            }
            if (conn.responseCode == 200) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val objects = JSONObject(body).optJSONObject("result")?.optJSONArray("objects")
                if (objects != null) {
                    for (i in 0 until objects.length()) {
                        val objName = objects.optString(i, "")
                        if (objName.startsWith("filament_switch_sensor ") || objName.startsWith("filament_motion_sensor ")) {
                            knownFilamentSensor = objName
                            updateMoonrakerUrl()
                            break
                        }
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Wird nur im Fehler- oder Pausenfall einmalig aufgerufen, wenn Klipper keine direkte Nachricht geliefert hat.
     */
    suspend fun fetchLastConsoleMessage(): String = withContext(Dispatchers.IO) {
        val host = getHostIp()
        if (host.isEmpty()) return@withContext ""
        var conn: HttpURLConnection? = null
        try {
            conn = (URL("http://$host:7125/server/gcode_store?count=8").openConnection() as HttpURLConnection).apply {
                connectTimeout = 2000
                readTimeout = 2500
                useCaches = false
            }
            if (conn.responseCode == 200) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val store = JSONObject(body).optJSONObject("result")?.optJSONArray("gcode_store") ?: return@withContext ""
                for (i in store.length() - 1 downTo 0) {
                    val msg = store.optJSONObject(i)?.optString("message", "")?.trim().orEmpty()
                    if (msg.startsWith("!!")) {
                        return@withContext msg.removePrefix("!!").trim()
                    }
                }
                for (i in store.length() - 1 downTo 0) {
                    val msg = store.optJSONObject(i)?.optString("message", "")?.trim().orEmpty()
                    val lower = msg.lowercase()
                    if (lower.contains("spaghetti") || lower.contains("filament") || lower.contains("runout") || lower.contains("error") || lower.contains("pause")) {
                        return@withContext msg.removePrefix("//").trim()
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            conn?.disconnect()
        }
        ""
    }

    fun startPolling(scope: CoroutineScope, isOffline: () -> Boolean) {
        updateMoonrakerUrl()
        pollingJob?.cancel()
        pollingJob = scope.launch(Dispatchers.IO) {
            discoverFilamentSensorOnce()
            while (isActive) {
                val responseText = fetchMoonrakerData()
                withContext(Dispatchers.Main) {
                    onDataFetched(responseText)
                }
                val currentDelay = if (isOffline()) 2000L else 3000L
                delay(currentDelay)
            }
        }
    }

    fun stopPolling() {
        pollingJob?.cancel()
        pollingJob = null
    }

    private fun fetchMoonrakerData(): String {
        val targetUrl = cachedMoonrakerUrl ?: return ""
        var conn: HttpURLConnection? = null
        return try {
            conn = targetUrl.openConnection() as HttpURLConnection
            conn.connectTimeout = 3500
            conn.readTimeout = 4000
            conn.useCaches = false
            if (conn.responseCode == 200) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else ""
        } catch (_: Exception) {
            ""
        } finally {
            conn?.disconnect()
        }
    }
}