package com.bluebird.drone.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.hoho.android.usbserial.driver.UsbSerialPort
import com.hoho.android.usbserial.driver.UsbSerialProber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * USB-C OTG serial client for the 3DR Single TTL MINI 433 MHz 500 mW ground radio
 * (default 57600 baud, 8N1). Uses compact newline-terminated ASCII frames:
 *   TX: C,<thr>,<ail>,<ele>,<rud>,<k>\n   | A\n | D\n | K\n | P\n
 *   RX: T,<state>,<thr>,<altM>,<tofMm>,<batV>,<sats>,<lat>,<lon>,<hdg>\n
 */
class UsbSerialClient(
    private val context: Context,
    private val onStatusChanged: (connected: Boolean, deviceName: String?, message: String) -> Unit
) {
    companion object {
        private const val ACTION_USB_PERMISSION = "com.bluebird.drone.USB_PERMISSION"
        private const val READ_TIMEOUT_MS = 180
        private const val WRITE_TIMEOUT_MS = 180
    }

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as UsbManager
    private val ioMutex = Mutex()
    private val rxBuffer = StringBuilder()

    @Volatile
    private var serialPort: UsbSerialPort? = null

    @Volatile
    private var baudRate: Int = DroneConstants.RADIO_BAUD_RATE

    @Volatile
    private var receiverRegistered = false

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    } else {
                        @Suppress("DEPRECATION")
                        intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                    }
                    if (granted && device != null) {
                        openFirstAvailablePort()
                    } else {
                        onStatusChanged(false, null, "USB permission denied for 433 MHz radio")
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> openFirstAvailablePort()
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    close()
                    onStatusChanged(false, null, "433 MHz USB dongle unplugged")
                }
            }
        }
    }

    fun start() {
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(ACTION_USB_PERMISSION)
                addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            }
            ContextCompat.registerReceiver(
                context,
                usbReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            receiverRegistered = true
        }
        openFirstAvailablePort()
    }

    fun stop() {
        if (receiverRegistered) {
            runCatching { context.unregisterReceiver(usbReceiver) }
            receiverRegistered = false
        }
        close()
    }

    fun setBaudRate(newBaud: Int) {
        if (baudRate == newBaud) return
        baudRate = newBaud
        if (serialPort != null) {
            close()
            openFirstAvailablePort()
        }
    }

    fun getBaudRate(): Int = baudRate

    fun isOpen(): Boolean = serialPort != null

    fun openFirstAvailablePort(): Boolean {
        val drivers = UsbSerialProber.getDefaultProber().findAllDrivers(usbManager)
        if (drivers.isEmpty()) {
            onStatusChanged(false, null, "Plug in 433 MHz USB dongle via OTG")
            return false
        }

        val driver = drivers.first()
        val device = driver.device
        if (!usbManager.hasPermission(device)) {
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE
            } else {
                0
            }
            val pi = PendingIntent.getBroadcast(
                context,
                0,
                Intent(ACTION_USB_PERMISSION).setPackage(context.packageName),
                flags
            )
            usbManager.requestPermission(device, pi)
            onStatusChanged(false, device.productName ?: device.deviceName, "Grant USB permission...")
            return false
        }

        val connection = usbManager.openDevice(device)
        if (connection == null) {
            onStatusChanged(false, null, "Failed to open USB device")
            return false
        }

        return try {
            close()
            val port = driver.ports.first()
            port.open(connection)
            port.setParameters(
                baudRate,
                UsbSerialPort.DATABITS_8,
                UsbSerialPort.STOPBITS_1,
                UsbSerialPort.PARITY_NONE
            )
            port.dtr = true
            port.rts = true
            serialPort = port
            val label = device.productName ?: device.deviceName
            onStatusChanged(true, label, "USB ready ($label @ $baudRate)")
            true
        } catch (e: IOException) {
            close()
            onStatusChanged(false, null, "USB open error: ${e.message}")
            false
        }
    }

    fun close() {
        val port = serialPort
        serialPort = null
        if (port != null) {
            runCatching { port.close() }
        }
        rxBuffer.clear()
    }

    suspend fun sendControl(frame: ControlFrame, ackUnlock: Boolean): Result<ControlReply> =
        withContext(Dispatchers.IO) {
            ioMutex.withLock {
                val port = serialPort
                    ?: return@withContext Result.failure(IllegalStateException("433 MHz USB not connected"))
                val kFlag = if (ackUnlock) 1 else 0
                val payload = "C,${frame.thr},${frame.ail},${frame.ele},${frame.rud},$kFlag\n"
                val t0 = System.nanoTime()
                runCatching {
                    port.write(payload.toByteArray(Charsets.US_ASCII), WRITE_TIMEOUT_MS)
                    val line = readTelemetryLine(port)
                        ?: error("No telemetry reply")
                    val latencyMs = (System.nanoTime() - t0) / 1_000_000L
                    TelemetryParser.parseReply(line, frame.thr, latencyMs)
                        ?: error("Bad reply: $line")
                }
            }
        }

    suspend fun arm(): Result<String> = sendSimpleCommand("A\n")

    suspend fun disarm(): Result<String> = sendSimpleCommand("D\n")

    suspend fun kill(): Result<String> = sendSimpleCommand("K\n")

    suspend fun testConnection(): Result<String> = sendSimpleCommand("P\n")

    private suspend fun sendSimpleCommand(cmd: String): Result<String> =
        withContext(Dispatchers.IO) {
            ioMutex.withLock {
                val port = serialPort
                    ?: return@withContext Result.failure(IllegalStateException("433 MHz USB not connected"))
                runCatching {
                    port.write(cmd.toByteArray(Charsets.US_ASCII), WRITE_TIMEOUT_MS)
                    val line = readAnyLine(port) ?: "Sent"
                    if (line.startsWith("ERR,")) {
                        error(line.removePrefix("ERR,"))
                    }
                    line.removePrefix("OK,")
                }
            }
        }

    private fun readTelemetryLine(port: UsbSerialPort): String? {
        val buf = ByteArray(128)
        val deadline = System.currentTimeMillis() + READ_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            val n = runCatching { port.read(buf, 40) }.getOrDefault(0)
            if (n > 0) {
                val line = appendAndExtractLatest(buf, n) { it.startsWith("T,") }
                if (line != null) return line
            }
        }
        return null
    }

    private fun readAnyLine(port: UsbSerialPort): String? {
        val buf = ByteArray(128)
        val deadline = System.currentTimeMillis() + READ_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            val n = runCatching { port.read(buf, 40) }.getOrDefault(0)
            if (n > 0) {
                val line = appendAndExtractLatest(buf, n) {
                    it.startsWith("OK,") || it.startsWith("ERR,") || it.startsWith("T,")
                }
                if (line != null) return line
            }
        }
        return null
    }

    private fun appendAndExtractLatest(
        bytes: ByteArray,
        count: Int,
        matcher: (String) -> Boolean
    ): String? {
        var matched: String? = null
        for (i in 0 until count) {
            val c = bytes[i].toInt().toChar()
            if (c == '\n') {
                val line = rxBuffer.toString().trim()
                rxBuffer.clear()
                if (line.isNotEmpty() && matcher(line)) {
                    matched = line
                }
            } else if (c != '\r' && rxBuffer.length < 160) {
                rxBuffer.append(c)
            }
        }
        return matched
    }
}
