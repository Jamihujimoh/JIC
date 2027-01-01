package com.example.vpn

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import com.example.models.ConnectionState
import com.example.models.TrafficSnapshot
import com.example.models.TransportPath
import com.example.networking.TunnelFraming
import com.example.security.TunnelCrypto
import com.example.services.JicRuntimeState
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
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.SecretKey
import javax.net.SocketFactory

/**
 * Receiver-side system-wide Android VpnService.
 *
 * Establishes a local TUN interface (10.88.0.2/24, default route 0.0.0.0/0, DNS 1.1.1.1/8.8.8.8),
 * reads outbound IPv4 packets from the OS, translates TCP flows and UDP datagrams (including DNS)
 * into AES-256-GCM encrypted TunnelFraming messages, and sends them over the protected relay
 * WebSocket to the approved ProviderGatewayService.
 */
class JicVpnService : VpnService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunInterface: ParcelFileDescriptor? = null
    private var tunOutput: FileOutputStream? = null
    private var readerJob: Job? = null
    private var statsJob: Job? = null
    private var relaySocket: WebSocket? = null
    private var sessionKey: SecretKey? = null
    private var sessionId: String = ""
    private var providerName: String = "Provider"

    private val rxBytes = AtomicLong(0L)
    private val txBytes = AtomicLong(0L)
    private val lastPacketAt = AtomicLong(0L)
    private val startedAtMs = AtomicLong(0L)
    private val flowIdGen = AtomicInteger(1)

    private val tcpFlowsByKey = ConcurrentHashMap<String, TcpFlowState>()
    private val tcpFlowsById = ConcurrentHashMap<Int, TcpFlowState>()
    private val udpPortsByFlow = ConcurrentHashMap<Int, UdpRoute>()
    private val outputLock = Any()

    private data class TcpFlowState(
        val flowId: Int,
        val key: String,
        val clientIp: ByteArray,
        val clientPort: Int,
        val remoteIp: ByteArray,
        val remotePort: Int,
        @Volatile var serverSeq: Long,
        @Volatile var clientNextSeq: Long,
        @Volatile var connected: Boolean = false
    )

    private data class UdpRoute(
        val clientIp: ByteArray,
        val clientPort: Int
    )

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                stopTunnel("Disconnected by user")
                return START_NOT_STICKY
            }
            ACTION_CONNECT -> {
                val sId = intent.getStringExtra(EXTRA_SESSION_ID).orEmpty()
                val relayUrl = intent.getStringExtra(EXTRA_RELAY_URL).orEmpty()
                val relayToken = intent.getStringExtra(EXTRA_RELAY_TOKEN).orEmpty()
                val localIp = intent.getStringExtra(EXTRA_LOCAL_IP) ?: "10.88.0.2"
                val dns1 = intent.getStringExtra(EXTRA_DNS_1) ?: "1.1.1.1"
                val dns2 = intent.getStringExtra(EXTRA_DNS_2) ?: "8.8.8.8"
                val mtu = intent.getIntExtra(EXTRA_MTU, 1280)
                val lowLatency = intent.getBooleanExtra(EXTRA_LOW_LATENCY, true)
                providerName = intent.getStringExtra(EXTRA_PROVIDER_NAME) ?: "JIC Provider"

                if (sId.isBlank() || relayUrl.isBlank() || relayToken.isBlank()) {
                    JicRuntimeState.updateVpnState(
                        ConnectionState.CONNECTION_FAILED,
                        "Missing tunnel relay credentials from backend"
                    )
                    stopSelf()
                    return START_NOT_STICKY
                }

                startForegroundBanner("Connecting to $providerName", "Establishing encrypted tunnel...")
                startTunnel(sId, relayUrl, relayToken, localIp, dns1, dns2, mtu, lowLatency)
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundBanner(title: String, subtitle: String) {
        val disconnectIntent = PendingIntent.getService(
            this,
            10,
            Intent(this, JicVpnService::class.java).apply { action = ACTION_DISCONNECT },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = JicNotifications.buildVpnNotification(this, title, subtitle, disconnectIntent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                JicNotifications.NOTIF_ID_VPN,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(JicNotifications.NOTIF_ID_VPN, notification)
        }
    }

    private fun startTunnel(
        sId: String,
        relayUrl: String,
        relayToken: String,
        localIp: String,
        dns1: String,
        dns2: String,
        mtu: Int,
        lowLatency: Boolean
    ) {
        sessionId = sId
        rxBytes.set(0L)
        txBytes.set(0L)
        lastPacketAt.set(0L)
        startedAtMs.set(System.currentTimeMillis())
        JicRuntimeState.setActiveSessionId(sId)
        JicRuntimeState.updateVpnState(ConnectionState.ESTABLISHING_TUNNEL, "Preparing VPN interface...")

        sessionKey = TunnelCrypto.deriveSymmetricKeyFromToken(sId, relayToken)

        // Exclude this app's own sockets from the VPN interface as defense-in-depth alongside protect()
        val effectiveMtu = if (lowLatency) maxOf(mtu, 1360) else mtu
        val builder = Builder()
            .setSession("Jimskay Internet Connection")
            .setMtu(effectiveMtu.coerceIn(1200, 1500))
            .addAddress(localIp, 24)
            .addRoute("0.0.0.0", 0)
            .addDnsServer(dns1)
            .addDnsServer(dns2)
        runCatching { builder.addDisallowedApplication(packageName) }

        val pfd = runCatching { builder.establish() }.getOrNull()
        if (pfd == null) {
            JicRuntimeState.updateVpnState(
                ConnectionState.CONNECTION_FAILED,
                "Android denied or failed to create VPN interface"
            )
            stopSelf()
            return
        }
        tunInterface = pfd
        tunOutput = FileOutputStream(pfd.fileDescriptor)

        connectRelaySocket(relayUrl, sId, relayToken, lowLatency)
        startStatsLoop()
    }

    private fun connectRelaySocket(
        relayUrl: String,
        sId: String,
        relayToken: String,
        lowLatency: Boolean
    ) {
        val protectedFactory = object : SocketFactory() {
            private val delegate = getDefault()
            private fun Socket.tuneAndProtect(): Socket = apply {
                protect(this)
                if (lowLatency) {
                    runCatching {
                        tcpNoDelay = true
                        receiveBufferSize = 64 * 1024
                        sendBufferSize = 64 * 1024
                    }
                }
            }
            override fun createSocket(): Socket = delegate.createSocket().tuneAndProtect()
            override fun createSocket(host: String?, port: Int): Socket =
                delegate.createSocket(host, port).tuneAndProtect()
            override fun createSocket(
                host: String?,
                port: Int,
                localHost: java.net.InetAddress?,
                localPort: Int
            ): Socket = delegate.createSocket(host, port, localHost, localPort).tuneAndProtect()
            override fun createSocket(host: java.net.InetAddress?, port: Int): Socket =
                delegate.createSocket(host, port).tuneAndProtect()
            override fun createSocket(
                address: java.net.InetAddress?,
                port: Int,
                localAddress: java.net.InetAddress?,
                localPort: Int
            ): Socket = delegate.createSocket(address, port, localAddress, localPort).tuneAndProtect()
        }

        val client = OkHttpClient.Builder()
            .socketFactory(protectedFactory)
            .pingInterval(20, TimeUnit.SECONDS)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()

        val wsUrl = "${relayUrl.trimEnd('/')}?sessionId=$sId&role=receiver&token=$relayToken"
        val req = Request.Builder().url(wsUrl).build()

        JicRuntimeState.updateVpnState(ConnectionState.CONNECTING, "Connecting encrypted relay channel...")
        relaySocket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                JicRuntimeState.updateTransportPath(TransportPath.RELAY)
                JicRuntimeState.updateVpnState(
                    ConnectionState.RELAY_ACTIVE,
                    "Encrypted relay tunnel active via $providerName"
                )
                startForegroundBanner("Connected to $providerName", "Encrypted JIC tunnel active")
                startTunReaderLoop()
                sendEncryptedFrame(TunnelFraming.TYPE_PING, 0, ByteArray(0))
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleIncomingEncryptedFrame(bytes.toByteArray())
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "Relay socket failure: ${t.message}")
                stopTunnel("Tunnel relay lost: ${t.message ?: "network error"}", ConnectionState.CONNECTION_FAILED)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (tunInterface != null) {
                    stopTunnel(reason.ifBlank { "Relay channel closed" }, ConnectionState.DISCONNECTED)
                }
            }
        })
    }

    private fun startTunReaderLoop() {
        readerJob?.cancel()
        val pfd = tunInterface ?: return
        readerJob = scope.launch {
            val input = FileInputStream(pfd.fileDescriptor)
            val buffer = ByteArray(4096)
            while (isActive) {
                val len = runCatching { input.read(buffer) }.getOrDefault(-1)
                if (len <= 0) {
                    if (len < 0) break
                    continue
                }
                val pkt = Ipv4PacketParser.parse(buffer, len) ?: continue
                when (pkt.protocol) {
                    Ipv4PacketParser.PROTO_TCP -> handleOutboundTcp(pkt)
                    Ipv4PacketParser.PROTO_UDP -> handleOutboundUdp(pkt)
                }
            }
        }
    }

    private fun handleOutboundTcp(pkt: Ipv4PacketParser.ParsedPacket) {
        val tcp = pkt.tcp ?: return
        if (TunnelFraming.isDisallowedDestination(pkt.dstIp)) return
        val key = "${TunnelFraming.ipv4BytesToString(pkt.srcIp)}:${tcp.srcPort}->${TunnelFraming.ipv4BytesToString(pkt.dstIp)}:${tcp.dstPort}"

        if (tcp.isSyn && !tcp.isAck) {
            val flowId = flowIdGen.getAndIncrement()
            val flow = TcpFlowState(
                flowId = flowId,
                key = key,
                clientIp = pkt.srcIp,
                clientPort = tcp.srcPort,
                remoteIp = pkt.dstIp,
                remotePort = tcp.dstPort,
                serverSeq = (System.nanoTime() and 0x7FFFFFFFL),
                clientNextSeq = (tcp.seq + 1L) and 0xFFFFFFFFL
            )
            tcpFlowsByKey[key] = flow
            tcpFlowsById[flowId] = flow
            val openPayload = TunnelFraming.encodeEndpoint(pkt.dstIp, tcp.dstPort)
            sendEncryptedFrame(TunnelFraming.TYPE_TCP_OPEN, flowId, openPayload)
            return
        }

        val flow = tcpFlowsByKey[key] ?: return

        if (tcp.isRst) {
            closeTcpFlow(flow, notifyProvider = true)
            return
        }

        if (pkt.payload.isNotEmpty()) {
            flow.clientNextSeq = (tcp.seq + pkt.payload.size.toLong()) and 0xFFFFFFFFL
            // Acknowledge received payload to Android TCP stack immediately
            writeTunPacket(
                Ipv4PacketParser.buildTcpPacket(
                    srcIp = flow.remoteIp,
                    dstIp = flow.clientIp,
                    srcPort = flow.remotePort,
                    dstPort = flow.clientPort,
                    seq = flow.serverSeq,
                    ack = flow.clientNextSeq,
                    flags = Ipv4PacketParser.TCP_ACK
                )
            )
            sendEncryptedFrame(TunnelFraming.TYPE_TCP_DATA, flow.flowId, pkt.payload)
        }

        if (tcp.isFin) {
            flow.clientNextSeq = (tcp.seq + pkt.payload.size.toLong() + 1L) and 0xFFFFFFFFL
            writeTunPacket(
                Ipv4PacketParser.buildTcpPacket(
                    srcIp = flow.remoteIp,
                    dstIp = flow.clientIp,
                    srcPort = flow.remotePort,
                    dstPort = flow.clientPort,
                    seq = flow.serverSeq,
                    ack = flow.clientNextSeq,
                    flags = Ipv4PacketParser.TCP_FIN or Ipv4PacketParser.TCP_ACK
                )
            )
            closeTcpFlow(flow, notifyProvider = true)
        }
    }

    private fun handleOutboundUdp(pkt: Ipv4PacketParser.ParsedPacket) {
        val udp = pkt.udp ?: return
        if (TunnelFraming.isDisallowedDestination(pkt.dstIp)) return
        val flowId = flowIdGen.getAndIncrement()
        udpPortsByFlow[flowId] = UdpRoute(pkt.srcIp, udp.srcPort)
        val payload = TunnelFraming.encodeUdpPayload(pkt.dstIp, udp.dstPort, udp.srcPort, pkt.payload)
        sendEncryptedFrame(TunnelFraming.TYPE_UDP_SEND, flowId, payload)
    }

    private fun handleIncomingEncryptedFrame(ciphertext: ByteArray) {
        val key = sessionKey ?: return
        val plaintext = runCatching { TunnelCrypto.decryptFrame(key, ciphertext) }.getOrNull() ?: return
        val frame = TunnelFraming.decode(plaintext) ?: return
        rxBytes.addAndGet(plaintext.size.toLong())
        lastPacketAt.set(System.currentTimeMillis())

        when (frame.type) {
            TunnelFraming.TYPE_PONG -> {
                if (JicRuntimeState.vpnState.value != ConnectionState.CONNECTED) {
                    JicRuntimeState.updateVpnState(ConnectionState.CONNECTED, "Connected via $providerName")
                }
            }
            TunnelFraming.TYPE_TCP_OPEN_OK -> {
                val flow = tcpFlowsById[frame.flowId] ?: return
                flow.connected = true
                val synAck = Ipv4PacketParser.buildTcpPacket(
                    srcIp = flow.remoteIp,
                    dstIp = flow.clientIp,
                    srcPort = flow.remotePort,
                    dstPort = flow.clientPort,
                    seq = flow.serverSeq,
                    ack = flow.clientNextSeq,
                    flags = Ipv4PacketParser.TCP_SYN or Ipv4PacketParser.TCP_ACK
                )
                flow.serverSeq = (flow.serverSeq + 1L) and 0xFFFFFFFFL
                writeTunPacket(synAck)
            }
            TunnelFraming.TYPE_TCP_DATA -> {
                val flow = tcpFlowsById[frame.flowId] ?: return
                val data = frame.payload
                var offset = 0
                val mss = 1150
                while (offset < data.size) {
                    val end = minOf(offset + mss, data.size)
                    val chunk = data.copyOfRange(offset, end)
                    val pkt = Ipv4PacketParser.buildTcpPacket(
                        srcIp = flow.remoteIp,
                        dstIp = flow.clientIp,
                        srcPort = flow.remotePort,
                        dstPort = flow.clientPort,
                        seq = flow.serverSeq,
                        ack = flow.clientNextSeq,
                        flags = Ipv4PacketParser.TCP_PSH or Ipv4PacketParser.TCP_ACK,
                        payload = chunk
                    )
                    flow.serverSeq = (flow.serverSeq + chunk.size.toLong()) and 0xFFFFFFFFL
                    writeTunPacket(pkt)
                    offset = end
                }
            }
            TunnelFraming.TYPE_TCP_CLOSE -> {
                val flow = tcpFlowsById[frame.flowId] ?: return
                writeTunPacket(
                    Ipv4PacketParser.buildTcpPacket(
                        srcIp = flow.remoteIp,
                        dstIp = flow.clientIp,
                        srcPort = flow.remotePort,
                        dstPort = flow.clientPort,
                        seq = flow.serverSeq,
                        ack = flow.clientNextSeq,
                        flags = Ipv4PacketParser.TCP_FIN or Ipv4PacketParser.TCP_ACK
                    )
                )
                closeTcpFlow(flow, notifyProvider = false)
            }
            TunnelFraming.TYPE_UDP_RECV -> {
                val route = udpPortsByFlow.remove(frame.flowId) ?: return
                val udp = TunnelFraming.decodeUdpPayload(frame.payload) ?: return
                val pkt = Ipv4PacketParser.buildUdpPacket(
                    srcIp = udp.ip,
                    dstIp = route.clientIp,
                    srcPort = udp.remotePort,
                    dstPort = route.clientPort,
                    payload = udp.data
                )
                writeTunPacket(pkt)
            }
            TunnelFraming.TYPE_LIMIT_REACHED -> {
                stopTunnel("Provider usage limit reached", ConnectionState.SESSION_EXPIRED)
            }
        }
    }

    private fun closeTcpFlow(flow: TcpFlowState, notifyProvider: Boolean) {
        tcpFlowsByKey.remove(flow.key)
        tcpFlowsById.remove(flow.flowId)
        if (notifyProvider) {
            sendEncryptedFrame(TunnelFraming.TYPE_TCP_CLOSE, flow.flowId)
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

    private fun writeTunPacket(packet: ByteArray) {
        synchronized(outputLock) {
            runCatching {
                tunOutput?.write(packet)
            }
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
                val dlBps = (curRx - prevRx).coerceAtLeast(0L)
                val ulBps = (curTx - prevTx).coerceAtLeast(0L)
                prevRx = curRx
                prevTx = curTx
                val duration = ((System.currentTimeMillis() - startedAtMs.get()) / 1000L).coerceAtLeast(0L)
                val snap = TrafficSnapshot(
                    sessionBytesRx = curRx,
                    sessionBytesTx = curTx,
                    downloadBps = dlBps,
                    uploadBps = ulBps,
                    durationSeconds = duration,
                    activeTcpFlows = tcpFlowsById.size,
                    activeUdpFlows = udpPortsByFlow.size,
                    lastPacketAtMs = lastPacketAt.get()
                )
                JicRuntimeState.updateTraffic(snap)
                startForegroundBanner(
                    "Connected to $providerName",
                    "↓ ${JicFormatUtils.formatSpeedBps(dlBps)}  ↑ ${JicFormatUtils.formatSpeedBps(ulBps)}"
                )
            }
        }
    }

    private fun stopTunnel(reason: String, finalState: ConnectionState = ConnectionState.DISCONNECTED) {
        readerJob?.cancel()
        statsJob?.cancel()
        relaySocket?.close(1000, reason)
        relaySocket = null
        tcpFlowsByKey.clear()
        tcpFlowsById.clear()
        udpPortsByFlow.clear()
        runCatching { tunOutput?.close() }
        tunOutput = null
        runCatching { tunInterface?.close() }
        tunInterface = null
        sessionKey = null

        JicRuntimeState.updateTransportPath(TransportPath.NONE)
        JicRuntimeState.updateVpnState(finalState, reason)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onRevoke() {
        stopTunnel("VPN permission revoked by system", ConnectionState.ACCESS_DENIED)
        super.onRevoke()
    }

    override fun onDestroy() {
        readerJob?.cancel()
        statsJob?.cancel()
        relaySocket?.close(1000, "Service destroyed")
        runCatching { tunOutput?.close() }
        runCatching { tunInterface?.close() }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "JicVpnService"
        const val ACTION_CONNECT = "com.example.jic.VPN_CONNECT"
        const val ACTION_DISCONNECT = "com.example.jic.VPN_DISCONNECT"

        const val EXTRA_SESSION_ID = "extra_session_id"
        const val EXTRA_RELAY_URL = "extra_relay_url"
        const val EXTRA_RELAY_TOKEN = "extra_relay_token"
        const val EXTRA_LOCAL_IP = "extra_local_ip"
        const val EXTRA_DNS_1 = "extra_dns_1"
        const val EXTRA_DNS_2 = "extra_dns_2"
        const val EXTRA_MTU = "extra_mtu"
        const val EXTRA_LOW_LATENCY = "extra_low_latency"
        const val EXTRA_PROVIDER_NAME = "extra_provider_name"

        fun prepareStartIntent(
            context: Context,
            sessionId: String,
            relayUrl: String,
            relayToken: String,
            providerName: String,
            localIp: String = "10.88.0.2",
            dnsServers: List<String> = listOf("1.1.1.1", "8.8.8.8"),
            mtu: Int = 1280,
            lowLatencyMode: Boolean = true
        ): Intent = Intent(context, JicVpnService::class.java).apply {
            action = ACTION_CONNECT
            putExtra(EXTRA_SESSION_ID, sessionId)
            putExtra(EXTRA_RELAY_URL, relayUrl)
            putExtra(EXTRA_RELAY_TOKEN, relayToken)
            putExtra(EXTRA_PROVIDER_NAME, providerName)
            putExtra(EXTRA_LOCAL_IP, localIp)
            putExtra(EXTRA_DNS_1, dnsServers.getOrElse(0) { "1.1.1.1" })
            putExtra(EXTRA_DNS_2, dnsServers.getOrElse(1) { "1.0.0.1" })
            putExtra(EXTRA_MTU, mtu)
            putExtra(EXTRA_LOW_LATENCY, lowLatencyMode)
        }

        fun disconnect(context: Context) {
            val intent = Intent(context, JicVpnService::class.java).apply {
                action = ACTION_DISCONNECT
            }
            context.startService(intent)
        }
    }
}
