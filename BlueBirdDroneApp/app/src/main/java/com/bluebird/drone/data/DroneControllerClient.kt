package com.bluebird.drone.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

class DroneControllerClient {

    @Volatile
    private var baseUrl: String = DroneConstants.DEFAULT_BASE_URL

    @Volatile
    private var currentSocketFactory: SocketFactory? = null

    private val connectionPool = ConnectionPool(2, 30, TimeUnit.SECONDS)

    @Volatile
    private var client: OkHttpClient = buildClient(null)

    private fun buildClient(socketFactory: SocketFactory?): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectionPool(connectionPool)
            .connectTimeout(600, TimeUnit.MILLISECONDS)
            .readTimeout(450, TimeUnit.MILLISECONDS)
            .writeTimeout(450, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
        if (socketFactory != null) {
            builder.socketFactory(socketFactory)
        }
        return builder.build()
    }

    fun setBaseUrl(rawUrl: String) {
        val trimmed = rawUrl.trim().trimEnd('/')
        baseUrl = when {
            trimmed.isEmpty() -> DroneConstants.DEFAULT_BASE_URL
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            else -> "http://$trimmed"
        }
    }

    fun getBaseUrl(): String = baseUrl

    fun updateSocketFactory(factory: SocketFactory?) {
        if (factory === currentSocketFactory) return
        currentSocketFactory = factory
        client = buildClient(factory)
    }

    suspend fun sendControl(frame: ControlFrame, ackUnlock: Boolean): Result<ControlReply> =
        withContext(Dispatchers.IO) {
            val kFlag = if (ackUnlock) 1 else 0
            val url = "$baseUrl/c?t=${frame.thr}&a=${frame.ail}&e=${frame.ele}&r=${frame.rud}&k=$kFlag"
            val request = Request.Builder()
                .url(url)
                .header("Connection", "keep-alive")
                .build()

            val t0 = System.nanoTime()
            runCatching {
                client.newCall(request).execute().use { response ->
                    val latencyMs = (System.nanoTime() - t0) / 1_000_000L
                    val body = response.body?.string()?.trim().orEmpty()
                    if (!response.isSuccessful) {
                        error("HTTP ${response.code}: $body")
                    }
                    val parts = body.split(',')
                    val state = when (parts.firstOrNull()?.uppercase()) {
                        "ARMED" -> FlightState.ARMED
                        "LOCKED" -> FlightState.LOCKED
                        else -> FlightState.DISARMED
                    }
                    val thr = parts.getOrNull(1)?.toIntOrNull() ?: frame.thr
                    ControlReply(
                        flightState = state,
                        throttleUs = thr.coerceIn(DroneConstants.THR_MIN, DroneConstants.THR_MAX),
                        latencyMs = latencyMs
                    )
                }
            }
        }

    suspend fun arm(): Result<String> = simpleGet("/arm")

    suspend fun disarm(): Result<String> = simpleGet("/disarm")

    suspend fun kill(): Result<String> = simpleGet("/kill")

    suspend fun testConnection(): Result<String> = simpleGet("/control?cmd=TEST")

    private suspend fun simpleGet(path: String): Result<String> = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$baseUrl$path")
            .header("Connection", "keep-alive")
            .build()

        runCatching {
            client.newCall(request).execute().use { response ->
                val body = response.body?.string()?.trim().orEmpty()
                if (!response.isSuccessful) {
                    error(body.ifEmpty { "HTTP ${response.code}" })
                }
                body
            }
        }
    }
}
