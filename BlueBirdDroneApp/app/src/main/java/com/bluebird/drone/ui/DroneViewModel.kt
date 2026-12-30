package com.bluebird.drone.ui

import android.app.Application
import android.net.Network
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bluebird.drone.data.ConnectionState
import com.bluebird.drone.data.ControlFrame
import com.bluebird.drone.data.DroneConstants
import com.bluebird.drone.data.DroneControllerClient
import com.bluebird.drone.data.DroneUiState
import com.bluebird.drone.data.FlightState
import com.bluebird.drone.data.LinkMode
import com.bluebird.drone.data.TelemetryParser
import com.bluebird.drone.data.UsbSerialClient
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class DroneViewModel(application: Application) : AndroidViewModel(application) {

    private val wifiClient = DroneControllerClient()
    private val usbClient = UsbSerialClient(application.applicationContext) { connected, deviceName, message ->
        onUsbStatusChanged(connected, deviceName, message)
    }

    private val _uiState = MutableStateFlow(DroneUiState())
    val uiState: StateFlow<DroneUiState> = _uiState.asStateFlow()

    @Volatile
    private var liveThr = DroneConstants.THR_MIN

    @Volatile
    private var liveAil = DroneConstants.CH_CENTER

    @Volatile
    private var liveEle = DroneConstants.CH_CENTER

    @Volatile
    private var liveRud = DroneConstants.CH_CENTER

    @Volatile
    private var pendingAckUnlock = false

    private var controlLoopJob: Job? = null
    private var consecutiveMisses = 0
    private var wasArmedBeforeDisconnect = false
    private var homeLat: Double? = null
    private var homeLon: Double? = null

    fun onWifiNetworkChanged(network: Network?) {
        wifiClient.updateSocketFactory(network?.socketFactory)
        _uiState.update { state ->
            state.copy(wifiBound = network != null)
        }
    }

    private fun onUsbStatusChanged(connected: Boolean, deviceName: String?, message: String) {
        _uiState.update { state ->
            if (state.linkMode != LinkMode.USB_433MHZ) {
                return@update state.copy(usbDeviceName = deviceName)
            }
            val armedLoss = !connected && (
                wasArmedBeforeDisconnect ||
                    state.flightState == FlightState.ARMED ||
                    state.flightState == FlightState.LOCKED
                )
            state.copy(
                usbDeviceName = deviceName,
                connectionState = if (connected) ConnectionState.CONNECTING else ConnectionState.DISCONNECTED,
                latencyMs = if (connected) state.latencyMs else null,
                failsafeActive = if (connected) state.failsafeActive else armedLoss,
                linkLostWhileArmed = if (connected) state.linkLostWhileArmed else armedLoss,
                statusMessage = message
            )
        }
    }

    fun startUsbTransport() {
        if (_uiState.value.linkMode == LinkMode.USB_433MHZ) {
            usbClient.start()
        }
    }

    fun stopUsbTransport() {
        usbClient.stop()
    }

    fun reconnectUsb() {
        usbClient.openFirstAvailablePort()
    }

    fun startControlLoop() {
        if (controlLoopJob?.isActive == true) return
        controlLoopJob = viewModelScope.launch {
            while (isActive) {
                val frame = ControlFrame(
                    thr = liveThr,
                    ail = liveAil,
                    ele = liveEle,
                    rud = liveRud
                )
                val ackUnlock = pendingAckUnlock
                val activeMode = _uiState.value.linkMode

                val result = when (activeMode) {
                    LinkMode.USB_433MHZ -> usbClient.sendControl(frame, ackUnlock)
                    LinkMode.WIFI_HTTP -> wifiClient.sendControl(frame, ackUnlock)
                }

                result.onSuccess { reply ->
                    consecutiveMisses = 0
                    if (ackUnlock && reply.flightState != FlightState.LOCKED) {
                        pendingAckUnlock = false
                    }

                    val enteringLock = reply.flightState == FlightState.LOCKED
                    if (enteringLock) {
                        // Sync local throttle to ESP32's ramp-down value so there is never a jump
                        liveThr = reply.throttleUs
                        liveAil = DroneConstants.CH_CENTER
                        liveEle = DroneConstants.CH_CENTER
                        liveRud = DroneConstants.CH_CENTER
                    } else if (reply.flightState == FlightState.DISARMED && liveThr != DroneConstants.THR_MIN) {
                        liveThr = DroneConstants.THR_MIN
                    }

                    val telem = reply.telemetry
                    val hasFix = telem.latitude != 0.0 || telem.longitude != 0.0
                    if (hasFix && (homeLat == null || (!wasArmedBeforeDisconnect && reply.flightState == FlightState.ARMED))) {
                        homeLat = telem.latitude
                        homeLon = telem.longitude
                    }
                    val distHome = if (hasFix && homeLat != null && homeLon != null) {
                        TelemetryParser.haversineMeters(homeLat!!, homeLon!!, telem.latitude, telem.longitude)
                    } else {
                        null
                    }

                    wasArmedBeforeDisconnect = (reply.flightState == FlightState.ARMED || enteringLock)

                    _uiState.update { state ->
                        val syncBump = if (enteringLock && (!state.failsafeActive || state.espThrottleUs != reply.throttleUs)) {
                            state.pendingThrottleSyncToken + 1
                        } else {
                            state.pendingThrottleSyncToken
                        }
                        state.copy(
                            connectionState = ConnectionState.CONNECTED,
                            flightState = reply.flightState,
                            latencyMs = reply.latencyMs,
                            espThrottleUs = reply.throttleUs,
                            thr = liveThr,
                            ail = liveAil,
                            ele = liveEle,
                            rud = liveRud,
                            altitudeM = telem.altitudeM ?: state.altitudeM,
                            tofMm = telem.tofMm,
                            batteryVoltageV = telem.batteryVoltageV ?: state.batteryVoltageV,
                            gpsSats = telem.gpsSats,
                            distanceFromHomeM = distHome ?: state.distanceFromHomeM,
                            headingDeg = telem.headingDeg ?: state.headingDeg,
                            failsafeActive = enteringLock,
                            linkLostWhileArmed = enteringLock,
                            pendingThrottleSyncToken = syncBump,
                            statusMessage = when (reply.flightState) {
                                FlightState.ARMED -> "ARMED · THR ${reply.throttleUs} µs"
                                FlightState.LOCKED -> "FAILSAFE LOCKED · Ramping down (${reply.throttleUs} µs)"
                                FlightState.DISARMED -> "DISARMED · Ready"
                            }
                        )
                    }
                }.onFailure { err ->
                    consecutiveMisses++
                    if (consecutiveMisses >= DroneConstants.FAILSAFE_CONSECUTIVE_MISSES) {
                        _uiState.update { state ->
                            val armedLoss = wasArmedBeforeDisconnect ||
                                state.flightState == FlightState.ARMED ||
                                state.flightState == FlightState.LOCKED
                            state.copy(
                                connectionState = ConnectionState.DISCONNECTED,
                                latencyMs = null,
                                failsafeActive = armedLoss,
                                linkLostWhileArmed = armedLoss,
                                statusMessage = "LINK LOST · ${err.message ?: "Unreachable"}"
                            )
                        }
                    } else if (consecutiveMisses == 1 && _uiState.value.connectionState == ConnectionState.CONNECTING) {
                        _uiState.update { state ->
                            val target = if (state.linkMode == LinkMode.USB_433MHZ) {
                                "433 MHz USB @ ${state.baudRate}"
                            } else {
                                state.baseUrl
                            }
                            state.copy(statusMessage = "Connecting to $target...")
                        }
                    }
                }

                delay(DroneConstants.CONTROL_INTERVAL_MS)
            }
        }
    }

    fun stopControlLoop() {
        controlLoopJob?.cancel()
        controlLoopJob = null
    }

    fun updateLeftStick(thr: Int, rud: Int) {
        val clampedThr = thr.coerceIn(DroneConstants.THR_MIN, DroneConstants.THR_MAX)
        val clampedRud = rud.coerceIn(DroneConstants.CH_MIN, DroneConstants.CH_MAX)
        liveThr = clampedThr
        liveRud = clampedRud
        _uiState.update { it.copy(thr = clampedThr, rud = clampedRud) }
    }

    fun updateRightStick(ail: Int, ele: Int) {
        val clampedAil = ail.coerceIn(DroneConstants.CH_MIN, DroneConstants.CH_MAX)
        val clampedEle = ele.coerceIn(DroneConstants.CH_MIN, DroneConstants.CH_MAX)
        liveAil = clampedAil
        liveEle = clampedEle
        _uiState.update { it.copy(ail = clampedAil, ele = clampedEle) }
    }

    fun arm() {
        if (!_uiState.value.canArm) return
        viewModelScope.launch {
            val res = if (_uiState.value.linkMode == LinkMode.USB_433MHZ) {
                usbClient.arm()
            } else {
                wifiClient.arm()
            }
            res.onSuccess { msg ->
                _uiState.update {
                    it.copy(
                        flightState = FlightState.ARMED,
                        statusMessage = msg
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(statusMessage = err.message ?: "Arm failed")
                }
            }
        }
    }

    fun disarm() {
        if (!_uiState.value.canDisarm) return
        pendingAckUnlock = false
        viewModelScope.launch {
            val res = if (_uiState.value.linkMode == LinkMode.USB_433MHZ) {
                usbClient.disarm()
            } else {
                wifiClient.disarm()
            }
            res.onSuccess { msg ->
                wasArmedBeforeDisconnect = false
                _uiState.update {
                    it.copy(
                        flightState = FlightState.DISARMED,
                        failsafeActive = false,
                        linkLostWhileArmed = false,
                        statusMessage = msg
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(statusMessage = err.message ?: "Disarm failed")
                }
            }
        }
    }

    fun kill() {
        // Immediately zero local sticks before round-trip
        liveThr = DroneConstants.THR_MIN
        liveAil = DroneConstants.CH_CENTER
        liveEle = DroneConstants.CH_CENTER
        liveRud = DroneConstants.CH_CENTER
        pendingAckUnlock = false
        wasArmedBeforeDisconnect = false

        _uiState.update {
            it.copy(
                thr = DroneConstants.THR_MIN,
                ail = DroneConstants.CH_CENTER,
                ele = DroneConstants.CH_CENTER,
                rud = DroneConstants.CH_CENTER,
                flightState = FlightState.DISARMED,
                failsafeActive = false,
                linkLostWhileArmed = false,
                pendingThrottleSyncToken = it.pendingThrottleSyncToken + 1,
                statusMessage = "EMERGENCY KILL SENT"
            )
        }

        viewModelScope.launch {
            val res = if (_uiState.value.linkMode == LinkMode.USB_433MHZ) {
                usbClient.kill()
            } else {
                wifiClient.kill()
            }
            res.onSuccess { msg ->
                _uiState.update { it.copy(statusMessage = msg) }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(statusMessage = "KILL SEND FAILED: ${err.message ?: "No link"}")
                }
            }
        }
    }

    fun clearFailsafeLock() {
        val syncedThr = _uiState.value.espThrottleUs.coerceIn(
            DroneConstants.THR_MIN,
            DroneConstants.THR_MAX
        )
        liveThr = syncedThr
        liveAil = DroneConstants.CH_CENTER
        liveEle = DroneConstants.CH_CENTER
        liveRud = DroneConstants.CH_CENTER
        pendingAckUnlock = true
        _uiState.update {
            it.copy(
                thr = syncedThr,
                ail = DroneConstants.CH_CENTER,
                ele = DroneConstants.CH_CENTER,
                rud = DroneConstants.CH_CENTER,
                pendingThrottleSyncToken = it.pendingThrottleSyncToken + 1,
                statusMessage = "Clearing failsafe lock at $syncedThr µs..."
            )
        }
    }

    fun updateConnectionSettings(mode: LinkMode, baseUrl: String, baudRate: Int) {
        wifiClient.setBaseUrl(baseUrl)
        usbClient.setBaudRate(baudRate)
        consecutiveMisses = 0
        if (mode == LinkMode.USB_433MHZ) {
            usbClient.start()
        } else {
            usbClient.stop()
        }
        _uiState.update {
            it.copy(
                linkMode = mode,
                baseUrl = wifiClient.getBaseUrl(),
                baudRate = usbClient.getBaudRate(),
                connectionState = ConnectionState.CONNECTING,
                latencyMs = null,
                statusMessage = if (mode == LinkMode.USB_433MHZ) {
                    "Connecting via 433 MHz USB @ ${usbClient.getBaudRate()}..."
                } else {
                    "Connecting to ${wifiClient.getBaseUrl()}..."
                }
            )
        }
    }

    fun runConnectionTest(mode: LinkMode, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val res = if (mode == LinkMode.USB_433MHZ) {
                if (!usbClient.isOpen()) usbClient.openFirstAvailablePort()
                usbClient.testConnection()
            } else {
                wifiClient.testConnection()
            }
            res.onSuccess { onResult(it) }
                .onFailure { onResult("Error: ${it.message ?: "Unreachable"}") }
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopControlLoop()
        usbClient.stop()
    }
}
