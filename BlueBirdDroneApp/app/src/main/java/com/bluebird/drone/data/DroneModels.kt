package com.bluebird.drone.data

object DroneConstants {
    const val DEFAULT_BASE_URL = "http://192.168.4.1"
    const val EXPECTED_WIFI_SSID = "DRONE_CONTROLLER"

    const val THR_MIN = 1000
    const val THR_MAX = 1800
    const val CH_MIN = 1100
    const val CH_MAX = 1900
    const val CH_CENTER = 1500

    const val CONTROL_INTERVAL_MS = 50L       // 20 Hz control loop
    const val FAILSAFE_CONSECUTIVE_MISSES = 4 // ~200-400ms+ before marking link lost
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

data class ControlReply(
    val flightState: FlightState,
    val throttleUs: Int,
    val latencyMs: Long
)

data class DroneUiState(
    val baseUrl: String = DroneConstants.DEFAULT_BASE_URL,
    val connectionState: ConnectionState = ConnectionState.CONNECTING,
    val flightState: FlightState = FlightState.DISARMED,
    val wifiBound: Boolean = false,
    val latencyMs: Long? = null,
    val thr: Int = DroneConstants.THR_MIN,
    val ail: Int = DroneConstants.CH_CENTER,
    val ele: Int = DroneConstants.CH_CENTER,
    val rud: Int = DroneConstants.CH_CENTER,
    val espThrottleUs: Int = DroneConstants.THR_MIN,
    val statusMessage: String = "Connecting to ${DroneConstants.EXPECTED_WIFI_SSID}...",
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

    val throttlePercent: Int
        get() = (((thr - DroneConstants.THR_MIN).toFloat() /
            (DroneConstants.THR_MAX - DroneConstants.THR_MIN)) * 100f)
            .toInt()
            .coerceIn(0, 100)
}
