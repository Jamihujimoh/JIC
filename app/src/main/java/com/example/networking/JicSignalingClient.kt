package com.example.networking

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

sealed class SignalingEvent {
    data object Connected : SignalingEvent()
    data class Disconnected(val reason: String) : SignalingEvent()
    data class Error(val message: String) : SignalingEvent()
    data class DeviceOnline(val deviceId: String, val deviceCode: String) : SignalingEvent()
    data class DeviceOffline(val deviceId: String, val deviceCode: String) : SignalingEvent()
    data class ConnectionRequest(val payload: JSONObject) : SignalingEvent()
    data class ConnectionApproved(val payload: JSONObject) : SignalingEvent()
    data class ConnectionRejected(val requestId: String, val reason: String) : SignalingEvent()
    data class TunnelReady(val payload: JSONObject) : SignalingEvent()
    data class TunnelConnected(val sessionId: String, val mode: String) : SignalingEvent()
    data class TunnelDisconnected(val sessionId: String, val reason: String) : SignalingEvent()
    data class TrafficUpdate(val sessionId: String, val bytesRx: Long, val bytesTx: Long) : SignalingEvent()
    data class HeartbeatAck(val serverTimeMs: Long) : SignalingEvent()
    data class ProviderUnavailable(val deviceCode: String, val reason: String) : SignalingEvent()
}

/**
 * Real-time WebSocket signaling client implementing all 11 JIC signaling events.
 */
class JicSignalingClient(
    private val okHttpClient: OkHttpClient,
    private val onEvent: (SignalingEvent) -> Unit
) {
    private var webSocket: WebSocket? = null
    private val isOpen = AtomicBoolean(false)

    fun connect(wsBaseUrl: String, authToken: String, deviceId: String) {
        disconnect()
        val clean = wsBaseUrl.trim().trimEnd('/')
        if (clean.isEmpty() || authToken.isBlank()) return
        val fullUrl = "$clean/ws?deviceId=${deviceId}"
        val request = Request.Builder()
            .url(fullUrl)
            .header("Authorization", "Bearer $authToken")
            .build()

        webSocket = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                isOpen.set(true)
                onEvent(SignalingEvent.Connected)
                sendJson(
                    JSONObject()
                        .put("type", "device_online")
                        .put("deviceId", deviceId)
                        .put("timestamp", System.currentTimeMillis())
                )
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                runCatching {
                    val json = JSONObject(text)
                    val type = json.optString("type")
                    val data = json.optJSONObject("payload") ?: json
                    when (type) {
                        "device_online" -> onEvent(
                            SignalingEvent.DeviceOnline(
                                data.optString("deviceId"),
                                data.optString("deviceCode")
                            )
                        )
                        "device_offline" -> onEvent(
                            SignalingEvent.DeviceOffline(
                                data.optString("deviceId"),
                                data.optString("deviceCode")
                            )
                        )
                        "connection_request" -> onEvent(SignalingEvent.ConnectionRequest(data))
                        "connection_approved" -> onEvent(SignalingEvent.ConnectionApproved(data))
                        "connection_rejected" -> onEvent(
                            SignalingEvent.ConnectionRejected(
                                data.optString("requestId"),
                                data.optString("reason", "Rejected by provider")
                            )
                        )
                        "tunnel_ready" -> onEvent(SignalingEvent.TunnelReady(data))
                        "tunnel_connected" -> onEvent(
                            SignalingEvent.TunnelConnected(
                                data.optString("sessionId"),
                                data.optString("mode", "relay")
                            )
                        )
                        "tunnel_disconnected" -> onEvent(
                            SignalingEvent.TunnelDisconnected(
                                data.optString("sessionId"),
                                data.optString("reason", "Session ended")
                            )
                        )
                        "traffic_update" -> onEvent(
                            SignalingEvent.TrafficUpdate(
                                data.optString("sessionId"),
                                data.optLong("bytesRx"),
                                data.optLong("bytesTx")
                            )
                        )
                        "heartbeat" -> onEvent(
                            SignalingEvent.HeartbeatAck(data.optLong("serverTime", System.currentTimeMillis()))
                        )
                        "provider_unavailable" -> onEvent(
                            SignalingEvent.ProviderUnavailable(
                                data.optString("deviceCode"),
                                data.optString("reason", "Provider went offline")
                            )
                        )
                    }
                }.onFailure {
                    onEvent(SignalingEvent.Error("Malformed signaling frame"))
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                isOpen.set(false)
                onEvent(SignalingEvent.Error(t.message ?: "Signaling connection failed"))
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                isOpen.set(false)
                onEvent(SignalingEvent.Disconnected(reason.ifBlank { "Closed ($code)" }))
            }
        })
    }

    fun sendHeartbeat(deviceId: String, sessionId: String? = null) {
        val payload = JSONObject()
            .put("type", "heartbeat")
            .put("deviceId", deviceId)
            .put("timestamp", System.currentTimeMillis())
        if (!sessionId.isNullOrBlank()) payload.put("sessionId", sessionId)
        sendJson(payload)
    }

    fun sendTrafficUpdate(sessionId: String, bytesRx: Long, bytesTx: Long) {
        sendJson(
            JSONObject()
                .put("type", "traffic_update")
                .put("sessionId", sessionId)
                .put("bytesRx", bytesRx)
                .put("bytesTx", bytesTx)
                .put("timestamp", System.currentTimeMillis())
        )
    }

    fun sendTunnelEvent(type: String, sessionId: String, mode: String = "relay", reason: String = "") {
        val json = JSONObject()
            .put("type", type)
            .put("sessionId", sessionId)
            .put("mode", mode)
            .put("timestamp", System.currentTimeMillis())
        if (reason.isNotBlank()) json.put("reason", reason)
        sendJson(json)
    }

    private fun sendJson(obj: JSONObject): Boolean {
        if (!isOpen.get()) return false
        return webSocket?.send(obj.toString()) == true
    }

    fun disconnect() {
        isOpen.set(false)
        webSocket?.close(1000, "Client shutdown")
        webSocket = null
    }
}
