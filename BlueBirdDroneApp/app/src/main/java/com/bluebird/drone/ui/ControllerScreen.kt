package com.bluebird.drone.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.FilterChip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bluebird.drone.data.ConnectionState
import com.bluebird.drone.data.DroneConstants
import com.bluebird.drone.data.DroneUiState
import com.bluebird.drone.data.FlightState
import com.bluebird.drone.data.LinkMode
import com.bluebird.drone.ui.components.PitchRollPad
import com.bluebird.drone.ui.components.ThrottleYawPad
import com.bluebird.drone.ui.theme.DroneColors
import java.util.Locale

@Composable
fun ControllerScreen(
    uiState: DroneUiState,
    onLeftStick: (thr: Int, rud: Int) -> Unit,
    onRightStick: (ail: Int, ele: Int) -> Unit,
    onArm: () -> Unit,
    onDisarm: () -> Unit,
    onKill: () -> Unit,
    onClearLock: () -> Unit,
    onSaveSettings: (mode: LinkMode, baseUrl: String, baudRate: Int) -> Unit,
    onTestConnection: (mode: LinkMode, onResult: (String) -> Unit) -> Unit,
    onReconnectUsb: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    var showSettings by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(DroneColors.Background)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        // --- Top Control Bar ---
        TopSafetyBar(
            uiState = uiState,
            onArm = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onArm()
            },
            onDisarm = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onDisarm()
            },
            onKill = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onKill()
            },
            onOpenSettings = { showSettings = true }
        )

        Spacer(modifier = Modifier.height(6.dp))

        // --- Compact Live Telemetry Strip ---
        TelemetryStrip(uiState = uiState)

        Spacer(modifier = Modifier.height(6.dp))

        // --- Failsafe / Low Battery / Link Banner ---
        val showBanner = uiState.failsafeActive ||
            uiState.flightState == FlightState.LOCKED ||
            uiState.connectionState == ConnectionState.DISCONNECTED ||
            uiState.lowBatteryWarning

        AnimatedVisibility(
            visible = showBanner,
            enter = expandVertically(),
            exit = shrinkVertically()
        ) {
            Column {
                FailsafeBanner(
                    uiState = uiState,
                    onClearLock = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onClearLock()
                    }
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
        }

        // --- Main Dual Joystick Cockpit ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center
            ) {
                ThrottleYawPad(
                    thr = uiState.thr,
                    rud = uiState.rud,
                    syncToken = uiState.pendingThrottleSyncToken,
                    armed = uiState.flightState == FlightState.ARMED,
                    modifier = Modifier.fillMaxHeight(0.96f),
                    onChanged = onLeftStick
                )
            }

            // Center compact status column
            CenterTelemetryColumn(uiState = uiState)

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center
            ) {
                PitchRollPad(
                    ail = uiState.ail,
                    ele = uiState.ele,
                    armed = uiState.flightState == FlightState.ARMED,
                    modifier = Modifier.fillMaxHeight(0.96f),
                    onChanged = onRightStick
                )
            }
        }
    }

    if (showSettings) {
        ConnectionSettingsDialog(
            currentMode = uiState.linkMode,
            currentUrl = uiState.baseUrl,
            currentBaud = uiState.baudRate,
            usbDeviceName = uiState.usbDeviceName,
            onDismiss = { showSettings = false },
            onSave = { mode, newUrl, baud ->
                onSaveSettings(mode, newUrl, baud)
                showSettings = false
            },
            onTest = onTestConnection,
            onReconnectUsb = onReconnectUsb
        )
    }
}

@Composable
private fun TopSafetyBar(
    uiState: DroneUiState,
    onArm: () -> Unit,
    onDisarm: () -> Unit,
    onKill: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(DroneColors.Surface)
            .border(1.dp, DroneColors.Border, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        // Brand + Connection Pill
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "BLUE BIRD",
                color = DroneColors.TextPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.4.sp
            )

            ConnectionPill(uiState = uiState)
        }

        // Arm / Disarm / Emergency Kill
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onArm,
                enabled = uiState.canArm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DroneColors.ArmedGreen,
                    contentColor = Color(0xFF04210F),
                    disabledContainerColor = DroneColors.SurfaceElevated,
                    disabledContentColor = DroneColors.TextMuted.copy(alpha = 0.55f)
                ),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                modifier = Modifier.height(38.dp)
            ) {
                Text("ARM", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, letterSpacing = 0.8.sp)
            }

            Button(
                onClick = onDisarm,
                enabled = uiState.canDisarm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DroneColors.DisarmAmber,
                    contentColor = Color(0xFF2B1A02),
                    disabledContainerColor = DroneColors.SurfaceElevated,
                    disabledContentColor = DroneColors.TextMuted.copy(alpha = 0.55f)
                ),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                modifier = Modifier.height(38.dp)
            ) {
                Text("DISARM", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, letterSpacing = 0.8.sp)
            }

            Button(
                onClick = onKill,
                enabled = uiState.canKill,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DroneColors.KillRed,
                    contentColor = Color.White,
                    disabledContainerColor = DroneColors.KillRedDark.copy(alpha = 0.45f),
                    disabledContentColor = Color.White.copy(alpha = 0.5f)
                ),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                modifier = Modifier.height(38.dp)
            ) {
                Text("KILL", fontWeight = FontWeight.Black, fontSize = 13.sp, letterSpacing = 1.sp)
            }

            IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = "Connection settings",
                    tint = DroneColors.TextMuted,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun ConnectionPill(uiState: DroneUiState) {
    val dotColor = when (uiState.connectionState) {
        ConnectionState.CONNECTED -> DroneColors.ArmedGreen
        ConnectionState.CONNECTING -> DroneColors.DisarmAmber
        ConnectionState.DISCONNECTED -> DroneColors.KillRed
    }
    val label = when (uiState.connectionState) {
        ConnectionState.CONNECTED -> {
            val ms = uiState.latencyMs?.let { " · ${it}ms" } ?: ""
            val tag = if (uiState.linkMode == LinkMode.USB_433MHZ) "433MHz" else "Wi-Fi"
            "$tag$ms"
        }
        ConnectionState.CONNECTING -> if (uiState.linkMode == LinkMode.USB_433MHZ) "USB..." else "CONNECTING"
        ConnectionState.DISCONNECTED -> if (uiState.linkMode == LinkMode.USB_433MHZ) "NO USB" else "OFFLINE"
    }

    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(DroneColors.SurfaceElevated)
            .border(1.dp, dotColor.copy(alpha = 0.45f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = when {
                uiState.linkMode == LinkMode.USB_433MHZ -> Icons.Default.Usb
                uiState.connectionState == ConnectionState.CONNECTED -> Icons.Default.Wifi
                else -> Icons.Default.WifiOff
            },
            contentDescription = null,
            tint = dotColor,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = label,
            color = DroneColors.TextPrimary,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun TelemetryStrip(uiState: DroneUiState) {
    val altText = uiState.altitudeM?.let { String.format(Locale.US, "%.1f m", it) } ?: "--"
    val gndText = if (uiState.tofMm >= 0) {
        String.format(Locale.US, "%.2f m", uiState.tofMm / 1000f)
    } else {
        "--"
    }
    val distText = uiState.distanceFromHomeM?.let { String.format(Locale.US, "%.0f m", it) } ?: "--"
    val batText = uiState.batteryVoltageV?.let { String.format(Locale.US, "%.2f V", it) } ?: "--"
    val hdgText = uiState.headingDeg?.let { String.format(Locale.US, "%.0f°", it) } ?: "--"
    val batColor = when {
        uiState.lowBatteryCritical -> DroneColors.KillRed
        uiState.lowBatteryWarning -> DroneColors.DisarmAmber
        uiState.batteryVoltageV != null -> DroneColors.ArmedGreen
        else -> DroneColors.TextMuted
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(DroneColors.Surface)
            .border(1.dp, DroneColors.Border, RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        TelemetryItem("ALT", altText, DroneColors.Accent)
        TelemetryItem("GND", gndText, DroneColors.TextPrimary)
        TelemetryItem("DIST", distText, DroneColors.TextPrimary)
        TelemetryItem("SATS", "${uiState.gpsSats}", if (uiState.gpsSats >= 6) DroneColors.ArmedGreen else DroneColors.TextMuted)
        TelemetryItem("HDG", hdgText, DroneColors.TextPrimary)
        TelemetryItem("BAT", batText, batColor)
    }
}

@Composable
private fun TelemetryItem(label: String, value: String, valueColor: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = label,
            color = DroneColors.TextMuted,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = value,
            color = valueColor,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun FailsafeBanner(
    uiState: DroneUiState,
    onClearLock: () -> Unit
) {
    val isLockedOrArmedLoss = uiState.flightState == FlightState.LOCKED ||
        uiState.linkLostWhileArmed ||
        uiState.lowBatteryCritical
    val bgColor = if (isLockedOrArmedLoss) DroneColors.FailsafeBg else DroneColors.WarningBg
    val accent = if (isLockedOrArmedLoss) DroneColors.KillRed else DroneColors.DisarmAmber

    val title = when {
        uiState.flightState == FlightState.LOCKED ->
            "FAILSAFE LOCKED — Throttle ramping down (${uiState.espThrottleUs} µs)"
        uiState.linkLostWhileArmed ->
            "LINK LOST WHILE ARMED — ESP32 failsafe active (100 µs/s ramp-down)"
        uiState.lowBatteryCritical ->
            "CRITICAL 3S BATTERY (${String.format(Locale.US, "%.2f V", uiState.batteryVoltageV ?: 0f)}) — LAND IMMEDIATELY"
        uiState.connectionState == ConnectionState.DISCONNECTED && uiState.linkMode == LinkMode.USB_433MHZ ->
            uiState.statusMessage.ifBlank { "Plug in 433 MHz USB telemetry dongle via OTG" }
        uiState.connectionState == ConnectionState.DISCONNECTED ->
            "NO LINK — Connect phone Wi-Fi to \"${DroneConstants.EXPECTED_WIFI_SSID}\""
        else ->
            "LOW 3S BATTERY (${String.format(Locale.US, "%.2f V", uiState.batteryVoltageV ?: 0f)}) — Descend & swap LiPo"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(1.5.dp, accent.copy(alpha = 0.8f), RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = if (uiState.lowBatteryWarning && uiState.connectionState == ConnectionState.CONNECTED) {
                    Icons.Default.BatteryAlert
                } else {
                    Icons.Default.Warning
                },
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = title,
                color = DroneColors.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (uiState.flightState == FlightState.LOCKED && uiState.connectionState == ConnectionState.CONNECTED) {
            Spacer(modifier = Modifier.width(10.dp))
            Button(
                onClick = onClearLock,
                colors = ButtonDefaults.buttonColors(
                    containerColor = accent,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                modifier = Modifier.height(30.dp)
            ) {
                Text("CLEAR LOCK", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

@Composable
private fun CenterTelemetryColumn(uiState: DroneUiState) {
    val stateColor = when (uiState.flightState) {
        FlightState.ARMED -> DroneColors.ArmedGreen
        FlightState.LOCKED -> DroneColors.KillRed
        FlightState.DISARMED -> DroneColors.TextMuted
    }

    Column(
        modifier = Modifier
            .width(126.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(DroneColors.Surface)
            .border(1.dp, DroneColors.Border, RoundedCornerShape(16.dp))
            .padding(horizontal = 10.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(stateColor)
        )
        Text(
            text = uiState.flightState.name,
            color = stateColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.sp
        )

        Spacer(modifier = Modifier.height(2.dp))

        PwmMiniRow("THR", uiState.thr)
        PwmMiniRow("YAW", uiState.rud)
        PwmMiniRow("PIT", uiState.ele)
        PwmMiniRow("ROL", uiState.ail)

        Spacer(modifier = Modifier.height(2.dp))

        Text(
            text = when {
                uiState.linkMode == LinkMode.USB_433MHZ -> "USB 433 MHz"
                uiState.wifiBound -> "Wi-Fi LOCKED"
                else -> "DEFAULT NET"
            },
            color = if (uiState.connectionState == ConnectionState.CONNECTED) DroneColors.Accent else DroneColors.TextMuted,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold
        )

        if (uiState.flightState == FlightState.DISARMED && uiState.thr > DroneConstants.THR_MIN) {
            Text(
                text = "Lower THR\nto ARM",
                color = DroneColors.DisarmAmber,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 12.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun PwmMiniRow(label: String, value: Int) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = DroneColors.TextMuted,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = "$value",
            color = DroneColors.TextPrimary,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun ConnectionSettingsDialog(
    currentMode: LinkMode,
    currentUrl: String,
    currentBaud: Int,
    usbDeviceName: String?,
    onDismiss: () -> Unit,
    onSave: (LinkMode, String, Int) -> Unit,
    onTest: (mode: LinkMode, onResult: (String) -> Unit) -> Unit,
    onReconnectUsb: () -> Unit
) {
    var selectedMode by remember { mutableStateOf(currentMode) }
    var urlInput by remember { mutableStateOf(currentUrl) }
    var baudInput by remember { mutableStateOf(currentBaud.toString()) }
    var testResult by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DroneColors.SurfaceElevated,
        title = {
            Text("Drone Link Settings", color = DroneColors.TextPrimary, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = selectedMode == LinkMode.USB_433MHZ,
                        onClick = { selectedMode = LinkMode.USB_433MHZ },
                        label = { Text("USB 433 MHz") }
                    )
                    FilterChip(
                        selected = selectedMode == LinkMode.WIFI_HTTP,
                        onClick = { selectedMode = LinkMode.WIFI_HTTP },
                        label = { Text("Wi-Fi HTTP") }
                    )
                }

                if (selectedMode == LinkMode.USB_433MHZ) {
                    Text(
                        text = "3DR Single TTL MINI 433 MHz 500 mW (default 57600 baud). Always attach antennas before power-on.",
                        color = DroneColors.TextMuted,
                        fontSize = 11.sp,
                        lineHeight = 14.sp
                    )
                    OutlinedTextField(
                        value = baudInput,
                        onValueChange = { baudInput = it.filter(Char::isDigit) },
                        label = { Text("Baud Rate") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = "USB Device: ${usbDeviceName ?: "None detected"}",
                        color = DroneColors.TextMuted,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onReconnectUsb,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("RECONNECT USB", fontSize = 11.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                testResult = "Testing..."
                                onTest(selectedMode) { msg -> testResult = msg }
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("TEST LINK", fontSize = 11.sp)
                        }
                    }
                } else {
                    Text(
                        text = "Join Wi-Fi \"${DroneConstants.EXPECTED_WIFI_SSID}\" (password: drone12345). Default address is ${DroneConstants.DEFAULT_BASE_URL}.",
                        color = DroneColors.TextMuted,
                        fontSize = 11.sp,
                        lineHeight = 14.sp
                    )
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        label = { Text("Controller URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedButton(
                        onClick = {
                            testResult = "Testing..."
                            onTest(selectedMode) { msg -> testResult = msg }
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("TEST LINK", fontSize = 11.sp)
                    }
                }

                testResult?.let { msg ->
                    Text(
                        text = msg,
                        color = if (msg.startsWith("Error")) DroneColors.KillRed else DroneColors.ArmedGreen,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val baud = baudInput.toIntOrNull()?.takeIf { it >= 9600 }
                        ?: DroneConstants.RADIO_BAUD_RATE
                    onSave(selectedMode, urlInput, baud)
                },
                colors = ButtonDefaults.buttonColors(containerColor = DroneColors.Accent)
            ) {
                Text("SAVE", color = DroneColors.Background, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("CANCEL", color = DroneColors.TextMuted)
            }
        }
    )
}
