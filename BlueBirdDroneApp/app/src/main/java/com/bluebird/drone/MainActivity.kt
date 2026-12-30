package com.bluebird.drone

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bluebird.drone.data.WifiNetworkBinder
import com.bluebird.drone.ui.ControllerScreen
import com.bluebird.drone.ui.DroneViewModel
import com.bluebird.drone.ui.theme.BlueBirdDroneTheme

class MainActivity : ComponentActivity() {

    private val viewModel: DroneViewModel by viewModels()
    private lateinit var wifiBinder: WifiNetworkBinder

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hideSystemBars()

        wifiBinder = WifiNetworkBinder(this) { network ->
            viewModel.onWifiNetworkChanged(network)
        }

        setContent {
            BlueBirdDroneTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                ControllerScreen(
                    uiState = uiState,
                    onLeftStick = viewModel::updateLeftStick,
                    onRightStick = viewModel::updateRightStick,
                    onArm = viewModel::arm,
                    onDisarm = viewModel::disarm,
                    onKill = viewModel::kill,
                    onClearLock = viewModel::clearFailsafeLock,
                    onSaveSettings = viewModel::updateConnectionSettings,
                    onTestConnection = viewModel::runConnectionTest,
                    onReconnectUsb = viewModel::reconnectUsb
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        wifiBinder.start()
        viewModel.startUsbTransport()
        viewModel.startControlLoop()
    }

    override fun onPause() {
        // Stopping the 20 Hz loop triggers ESP32 failsafe automatically if armed
        viewModel.stopControlLoop()
        viewModel.stopUsbTransport()
        wifiBinder.stop()
        super.onPause()
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}
