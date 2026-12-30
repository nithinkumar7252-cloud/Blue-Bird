package com.bluebird.drone.data

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

object DroneConstants {
    const val DEFAULT_BASE_URL = "http://192.168.4.1"
    const val EXPECTED_WIFI_SSID = "DRONE_CONTROLLER"

    const val RADIO_BAUD_RATE = 57600 // Default 3DR / SiK 433 MHz telemetry baud

    const val THR_MIN = 1000
    const val THR_MAX = 1800
    const val CH_MIN = 1100
    const val CH_MAX = 1900
    const val CH_CENTER = 1500

    const val LOW_BATTERY_WARN_V = 10.5f     // 3.5V / cell warning
    const val LOW_BATTERY_CRITICAL_V = 9.9f  // 3.3V / cell critical

    const val CONTROL_INTERVAL_MS = 50L       // 20 Hz control loop
    const val FAILSAFE_CONSECUTIVE_MISSES = 4 // ~200-400ms+ before marking link lost
}

enum class LinkMode(val label: String) {
    USB_433MHZ("USB 433 MHz"),
    WIFI_HTTP("Wi-Fi HTTP")
}

enum class ConnectionState {
    CONNECTING,
    CONNECTED,
    DISCONNECTED
}

enum class FlightState {
    DISARMED,
    ARMED,
    LOCKED
}

data class ControlFrame(
    val thr: Int = DroneConstants.THR_MIN,
    val ail: Int = DroneConstants.CH_CENTER,
    val ele: Int = DroneConstants.CH_CENTER,
    val rud: Int = DroneConstants.CH_CENTER
)

data class TelemetryData(
    val altitudeM: Float? = null,
    val tofMm: Int = -1,
    val batteryVoltageV: Float? = null,
    val gpsSats: Int = 0,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val headingDeg: Float? = null
)

data class ControlReply(
    val flightState: FlightState,
    val throttleUs: Int,
    val latencyMs: Long,
    val telemetry: TelemetryData = TelemetryData()
)

data class DroneUiState(
    val linkMode: LinkMode = LinkMode.USB_433MHZ,
    val baseUrl: String = DroneConstants.DEFAULT_BASE_URL,
    val baudRate: Int = DroneConstants.RADIO_BAUD_RATE,
    val usbDeviceName: String? = null,
    val connectionState: ConnectionState = ConnectionState.CONNECTING,
    val flightState: FlightState = FlightState.DISARMED,
    val wifiBound: Boolean = false,
    val latencyMs: Long? = null,
    val thr: Int = DroneConstants.THR_MIN,
    val ail: Int = DroneConstants.CH_CENTER,
    val ele: Int = DroneConstants.CH_CENTER,
    val rud: Int = DroneConstants.CH_CENTER,
    val espThrottleUs: Int = DroneConstants.THR_MIN,
    val altitudeM: Float? = null,
    val tofMm: Int = -1,
    val batteryVoltageV: Float? = null,
    val gpsSats: Int = 0,
    val distanceFromHomeM: Float? = null,
    val headingDeg: Float? = null,
    val statusMessage: String = "Connecting via 433 MHz USB...",
    val failsafeActive: Boolean = false,
    val linkLostWhileArmed: Boolean = false,
    val pendingThrottleSyncToken: Int = 0
) {
    val canArm: Boolean
        get() = connectionState == ConnectionState.CONNECTED &&
            flightState == FlightState.DISARMED &&
            thr <= DroneConstants.THR_MIN

    val canDisarm: Boolean
        get() = connectionState == ConnectionState.CONNECTED &&
            (flightState == FlightState.ARMED || flightState == FlightState.LOCKED) &&
            thr <= DroneConstants.THR_MIN

    val canKill: Boolean
        get() = connectionState == ConnectionState.CONNECTED

    val lowBatteryWarning: Boolean
        get() = batteryVoltageV != null && batteryVoltageV > 4.0f &&
            batteryVoltageV <= DroneConstants.LOW_BATTERY_WARN_V

    val lowBatteryCritical: Boolean
        get() = batteryVoltageV != null && batteryVoltageV > 4.0f &&
            batteryVoltageV <= DroneConstants.LOW_BATTERY_CRITICAL_V

    val throttlePercent: Int
        get() = (((thr - DroneConstants.THR_MIN).toFloat() /
            (DroneConstants.THR_MAX - DroneConstants.THR_MIN)) * 100f)
            .toInt()
            .coerceIn(0, 100)
}

object TelemetryParser {
    /**
     * Parses both legacy ("ARMED,1200") and upgraded telemetry lines:
     * T,<state>,<thr>,<altM>,<tofMm>,<batV>,<sats>,<lat>,<lon>,<hdg>
     */
    fun parseReply(raw: String, fallbackThr: Int, latencyMs: Long): ControlReply? {
        val parts = raw.trim().split(',')
        if (parts.isEmpty()) return null

        return if (parts[0] == "T" && parts.size >= 3) {
            val state = parseFlightState(parts[1])
            val thr = (parts[2].toIntOrNull() ?: fallbackThr)
                .coerceIn(DroneConstants.THR_MIN, DroneConstants.THR_MAX)
            val altM = parts.getOrNull(3)?.takeIf { it != "NA" }?.toFloatOrNull()
            val tofMm = parts.getOrNull(4)?.toIntOrNull() ?: -1
            val batV = parts.getOrNull(5)?.toFloatOrNull()?.takeIf { it > 0.5f }
            val sats = parts.getOrNull(6)?.toIntOrNull() ?: 0
            val lat = parts.getOrNull(7)?.toDoubleOrNull() ?: 0.0
            val lon = parts.getOrNull(8)?.toDoubleOrNull() ?: 0.0
            val hdg = parts.getOrNull(9)?.takeIf { it != "NA" }?.toFloatOrNull()

            ControlReply(
                flightState = state,
                throttleUs = thr,
                latencyMs = latencyMs,
                telemetry = TelemetryData(
                    altitudeM = altM,
                    tofMm = tofMm,
                    batteryVoltageV = batV,
                    gpsSats = sats,
                    latitude = lat,
                    longitude = lon,
                    headingDeg = hdg
                )
            )
        } else if (parts[0].uppercase() in listOf("ARMED", "DISARMED", "LOCKED")) {
            ControlReply(
                flightState = parseFlightState(parts[0]),
                throttleUs = (parts.getOrNull(1)?.toIntOrNull() ?: fallbackThr)
                    .coerceIn(DroneConstants.THR_MIN, DroneConstants.THR_MAX),
                latencyMs = latencyMs
            )
        } else {
            null
        }
    }

    private fun parseFlightState(token: String): FlightState = when (token.uppercase()) {
        "ARMED" -> FlightState.ARMED
        "LOCKED" -> FlightState.LOCKED
        else -> FlightState.DISARMED
    }

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
        val r = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2.0) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2.0)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return (r * c).toFloat()
    }
}
