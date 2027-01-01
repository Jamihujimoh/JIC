package com.example.services

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.example.models.TrafficSnapshot
import com.example.models.TransportPath
import com.example.networking.TunnelFraming
import com.example.security.TunnelCrypto
import com.example.utils.JicFormatUtils
import com.example.utils.JicNotifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.SecretKey

/**
 * Provider-side userspace TCP/UDP Internet Gateway foreground service.
 *
 * Unlike kernel IP forwarding (which requires root on Android), this service binds outbound
 * TCP sockets and UDP datagram sockets to Phone A's normal upstream network, enforcing
 * destination safety (blocking LAN/loopback/metadata) and optional data/time limits.
 * Phone A keeps using its own internet connection normally without running VpnService.
 */
class ProviderGatewayService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var relaySocket: WebSocket? = null
    private var statsJob: Job? = null
    private var sessionKey: SecretKey? = null
    private var sessionId: String = ""
    private var receiverName: String = "Connected device"
    private var maxBytesLimit: Long = 0L
    private var maxDurationSeconds: Int = 0

    private val rxBytes = AtomicLong(0L) // bytes uploaded by receiver through us
    private val txBytes = AtomicLong(0L) // bytes downloaded by receiver from upstream
    private val lastPacketAt = AtomicLong(0L)
    private val startedAtMs = AtomicLong(0L)
    private val tcpSockets = ConcurrentHashMap<Int, Socket>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopGateway("Sharing stopped")
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val sId = intent.getStringExtra(EXTRA_SESSION_ID).orEmpty()
                val relayUrl = intent.getStringExtra(EXTRA_RELAY_URL).orEmpty()
                val relayToken = intent.getStringExtra(EXTRA_RELAY_TOKEN).orEmpty()
                receiverName = intent.getStringExtra(EXTRA_RECEIVER_NAME) ?: "Remote device"
                maxBytesLimit = intent.getLongExtra(EXTRA_MAX_BYTES, 0L)
                maxDurationSeconds = intent.getIntExtra(EXTRA_MAX_DURATION_SEC, 0)

                if (sId.isBlank() || relayUrl.isBlank() || relayToken.isBlank()) {
                    JicRuntimeState.updateGatewayRunning(false, "Missing gateway relay parameters")
                    stopSelf()
                    return START_NOT_STICKY
                }

                startForegroundBanner("Sharing internet", "Initializing gateway for $receiverName...")
                startGateway(sId, relayUrl, relayToken)
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundBanner(title: String, subtitle: String) {
        val stopIntent = PendingIntent.getService(
            this,
            20,
            Intent(this, ProviderGatewayService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = JicNotifications.buildGatewayNotification(this, title, subtitle, stopIntent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                JicNotifications.NOTIF_ID_GATEWAY,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(JicNotifications.NOTIF_ID_GATEWAY, notification)
        }
    }

    private fun startGateway(sId: String, relayUrl: String, relayToken: String) {
        sessionId = sId
        rxBytes.set(0L)
        txBytes.set(0L)
        lastPacketAt.set(0L)
        startedAtMs.set(System.currentTimeMillis())
        sessionKey = TunnelCrypto.deriveSymmetricKeyFromToken(sId, relayToken)
        JicRuntimeState.setActiveSessionId(sId)

        val client = OkHttpClient.Builder()
            .pingInterval(20, TimeUnit.SECONDS)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()

        val wsUrl = "${relayUrl.trimEnd('/')}?sessionId=$sId&role=provider&token=$relayToken"
        relaySocket = client.newWebSocket(
            Request.Builder().url(wsUrl).build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    JicRuntimeState.updateGatewayRunning(true, "Gateway active for $receiverName")
                    JicRuntimeState.updateTransportPath(TransportPath.RELAY)
                    startForegroundBanner("Sharing internet", "Serving $receiverName via encrypted gateway")
                    startStatsLoop()
                }

                override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                    handleEncryptedFrame(bytes.toByteArray())
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    Log.w(TAG, "Provider gateway socket failure: ${t.message}")
                    stopGateway("Gateway relay disconnected: ${t.message ?: "error"}")
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    stopGateway(reason.ifBlank { "Gateway closed" })
                }
            }
        )
    }

    private fun checkLimitsExceeded(): Boolean {
        val total = rxBytes.get() + txBytes.get()
        if (maxBytesLimit > 0L && total >= maxBytesLimit) return true
        val elapsedSec = (System.currentTimeMillis() - startedAtMs.get()) / 1000L
        if (maxDurationSeconds > 0 && elapsedSec >= maxDurationSeconds) return true
        return false
    }

    private fun handleEncryptedFrame(ciphertext: ByteArray) {
        val key = sessionKey ?: return
        val plaintext = runCatching { TunnelCrypto.decryptFrame(key, ciphertext) }.getOrNull() ?: return
        val frame = TunnelFraming.decode(plaintext) ?: return
        rxBytes.addAndGet(plaintext.size.toLong())
        lastPacketAt.set(System.currentTimeMillis())

        if (checkLimitsExceeded()) {
            sendEncryptedFrame(TunnelFraming.TYPE_LIMIT_REACHED, 0)
            stopGateway("Usage limit reached")
            return
        }

        when (frame.type) {
            TunnelFraming.TYPE_PING -> sendEncryptedFrame(TunnelFraming.TYPE_PONG, 0)
            TunnelFraming.TYPE_TCP_OPEN -> openUpstreamTcp(frame.flowId, frame.payload)
            TunnelFraming.TYPE_TCP_DATA -> {
                val sock = tcpSockets[frame.flowId] ?: return
                scope.launch {
                    runCatching {
                        sock.getOutputStream().write(frame.payload)
                        sock.getOutputStream().flush()
                    }.onFailure {
                        closeTcpFlow(frame.flowId, notifyReceiver = true)
                    }
                }
            }
            TunnelFraming.TYPE_TCP_CLOSE -> closeTcpFlow(frame.flowId, notifyReceiver = false)
            TunnelFraming.TYPE_UDP_SEND -> forwardUpstreamUdp(frame.flowId, frame.payload)
        }
    }

    private fun openUpstreamTcp(flowId: Int, payload: ByteArray) {
        val endpoint = TunnelFraming.decodeEndpoint(payload) ?: return
        val (ipBytes, port) = endpoint
        if (TunnelFraming.isDisallowedDestination(ipBytes) || port !in 1..65535) {
            sendEncryptedFrame(TunnelFraming.TYPE_TCP_CLOSE, flowId)
            return
        }

        scope.launch {
            runCatching {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val upstream = cm.activeNetwork
                val socket = upstream?.socketFactory?.createSocket() ?: Socket()
                socket.tcpNoDelay = true
                runCatching {
                    socket.receiveBufferSize = 64 * 1024
                    socket.sendBufferSize = 64 * 1024
                }
                socket.connect(InetSocketAddress(InetAddress.getByAddress(ipBytes), port), 12000)
                tcpSockets[flowId] = socket
                sendEncryptedFrame(TunnelFraming.TYPE_TCP_OPEN_OK, flowId)

                val input = socket.getInputStream()
                val buf = ByteArray(16384)
                while (isActive) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    val chunk = buf.copyOfRange(0, read)
                    sendEncryptedFrame(TunnelFraming.TYPE_TCP_DATA, flowId, chunk)
                }
            }.onFailure {
                Log.d(TAG, "Upstream TCP flow $flowId failed: ${it.message}")
            }.also {
                closeTcpFlow(flowId, notifyReceiver = true)
            }
        }
    }

    private fun forwardUpstreamUdp(flowId: Int, payload: ByteArray) {
        val udp = TunnelFraming.decodeUdpPayload(payload) ?: return
        if (TunnelFraming.isDisallowedDestination(udp.ip) || udp.remotePort !in 1..65535) return

        scope.launch {
            runCatching {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val upstream = cm.activeNetwork
                DatagramSocket().use { socket ->
                    upstream?.bindSocket(socket)
                    socket.soTimeout = 5000
                    val addr = InetAddress.getByAddress(udp.ip)
                    socket.send(DatagramPacket(udp.data, udp.data.size, addr, udp.remotePort))

                    val recvBuf = ByteArray(4096)
                    val resp = DatagramPacket(recvBuf, recvBuf.size)
                    socket.receive(resp)
                    val respData = recvBuf.copyOfRange(0, resp.length)
                    val encoded = TunnelFraming.encodeUdpPayload(udp.ip, udp.remotePort, udp.localPort, respData)
                    sendEncryptedFrame(TunnelFraming.TYPE_UDP_RECV, flowId, encoded)
                }
            }
        }
    }

    private fun closeTcpFlow(flowId: Int, notifyReceiver: Boolean) {
        tcpSockets.remove(flowId)?.let { runCatching { it.close() } }
        if (notifyReceiver) {
            sendEncryptedFrame(TunnelFraming.TYPE_TCP_CLOSE, flowId)
        }
    }

    private fun sendEncryptedFrame(type: Byte, flowId: Int, payload: ByteArray = ByteArray(0)) {
        val key = sessionKey ?: return
        val ws = relaySocket ?: return
        val plain = TunnelFraming.encode(type, flowId, payload)
        val encrypted = runCatching { TunnelCrypto.encryptFrame(key, plain) }.getOrNull() ?: return
        if (ws.send(encrypted.toByteString())) {
            txBytes.addAndGet(plain.size.toLong())
            lastPacketAt.set(System.currentTimeMillis())
        }
    }

    private fun startStatsLoop() {
        statsJob?.cancel()
        statsJob = scope.launch {
            var prevRx = 0L
            var prevTx = 0L
            while (isActive) {
                delay(1000L)
                val curRx = rxBytes.get()
                val curTx = txBytes.get()
                val ulBps = (curRx - prevRx).coerceAtLeast(0L)
                val dlBps = (curTx - prevTx).coerceAtLeast(0L)
                prevRx = curRx
                prevTx = curTx
                val duration = ((System.currentTimeMillis() - startedAtMs.get()) / 1000L).coerceAtLeast(0L)
                JicRuntimeState.updateTraffic(
                    TrafficSnapshot(
                        sessionBytesRx = curTx,
                        sessionBytesTx = curRx,
                        downloadBps = dlBps,
                        uploadBps = ulBps,
                        durationSeconds = duration,
                        activeTcpFlows = tcpSockets.size,
                        activeUdpFlows = 0,
                        lastPacketAtMs = lastPacketAt.get()
                    )
                )
                startForegroundBanner(
                    "Sharing internet • $receiverName",
                    "Relayed ${JicFormatUtils.formatBytes(curRx + curTx)}"
                )
            }
        }
    }

    private fun stopGateway(reason: String) {
        statsJob?.cancel()
        tcpSockets.values.forEach { runCatching { it.close() } }
        tcpSockets.clear()
        relaySocket?.close(1000, reason)
        relaySocket = null
        sessionKey = null
        JicRuntimeState.updateGatewayRunning(false, reason)
        JicRuntimeState.updateTransportPath(TransportPath.NONE)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        statsJob?.cancel()
        tcpSockets.values.forEach { runCatching { it.close() } }
        tcpSockets.clear()
        relaySocket?.close(1000, "Service destroyed")
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ProviderGatewayService"
        const val ACTION_START = "com.example.jic.GATEWAY_START"
        const val ACTION_STOP = "com.example.jic.GATEWAY_STOP"

        const val EXTRA_SESSION_ID = "extra_session_id"
        const val EXTRA_RELAY_URL = "extra_relay_url"
        const val EXTRA_RELAY_TOKEN = "extra_relay_token"
        const val EXTRA_RECEIVER_NAME = "extra_receiver_name"
        const val EXTRA_MAX_BYTES = "extra_max_bytes"
        const val EXTRA_MAX_DURATION_SEC = "extra_max_duration_sec"

        fun start(
            context: Context,
            sessionId: String,
            relayUrl: String,
            relayToken: String,
            receiverName: String,
            maxBytesLimit: Long = 0L,
            maxDurationSeconds: Int = 0
        ) {
            val intent = Intent(context, ProviderGatewayService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_SESSION_ID, sessionId)
                putExtra(EXTRA_RELAY_URL, relayUrl)
                putExtra(EXTRA_RELAY_TOKEN, relayToken)
                putExtra(EXTRA_RECEIVER_NAME, receiverName)
                putExtra(EXTRA_MAX_BYTES, maxBytesLimit)
                putExtra(EXTRA_MAX_DURATION_SEC, maxDurationSeconds)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, ProviderGatewayService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
