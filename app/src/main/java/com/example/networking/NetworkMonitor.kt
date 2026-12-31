package com.example.networking

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.example.models.NetworkSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.nio.ByteBuffer
import java.security.SecureRandom

/**
 * Monitors real Android network state and switching (Wi-Fi <-> Mobile Data <-> Offline).
 */
class NetworkMonitor(context: Context) {

    private val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val _networkState = MutableStateFlow(readCurrentSnapshotInternal(null, "Unknown"))
    val networkState: StateFlow<NetworkSnapshot> = _networkState.asStateFlow()

    @Volatile
    var activeUpstreamNetwork: Network? = cm.activeNetwork
        private set

    private var callback: ConnectivityManager.NetworkCallback? = null

    fun start(onNetworkChanged: ((NetworkSnapshot) -> Unit)? = null) {
        if (callback != null) return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                activeUpstreamNetwork = network
                val snap = readCurrentSnapshot()
                _networkState.value = snap
                onNetworkChanged?.invoke(snap)
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val snap = buildSnapshot(caps, _networkState.value.publicStunEndpoint, _networkState.value.natType)
                _networkState.value = snap
                onNetworkChanged?.invoke(snap)
            }

            override fun onLost(network: Network) {
                val snap = readCurrentSnapshot()
                _networkState.value = snap
                onNetworkChanged?.invoke(snap)
            }
        }
        callback = cb
        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching { cm.registerNetworkCallback(req, cb) }
        _networkState.value = readCurrentSnapshot()
    }

    fun stop() {
        callback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        callback = null
    }

    fun updateStunResult(endpoint: String?, natType: String) {
        _networkState.value = _networkState.value.copy(
            publicStunEndpoint = endpoint,
            natType = natType
        )
    }

    fun readCurrentSnapshot(): NetworkSnapshot =
        readCurrentSnapshotInternal(_networkState.value.publicStunEndpoint, _networkState.value.natType)

    private fun readCurrentSnapshotInternal(stunEndpoint: String?, natType: String): NetworkSnapshot {
        val active = runCatching { cm.activeNetwork }.getOrNull()
        activeUpstreamNetwork = active
        val caps = active?.let { runCatching { cm.getNetworkCapabilities(it) }.getOrNull() }
        return buildSnapshot(caps, stunEndpoint, natType)
    }

    private fun buildSnapshot(
        caps: NetworkCapabilities?,
        stunEndpoint: String?,
        natType: String
    ): NetworkSnapshot {
        if (caps == null) {
            return NetworkSnapshot(hasInternet = false, isValidated = false, transportType = "Offline")
        }
        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val isMetered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        val transport = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile Data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "Other"
        }
        return NetworkSnapshot(
            hasInternet = hasInternet,
            isValidated = isValidated,
            transportType = transport,
            isMetered = isMetered,
            publicStunEndpoint = stunEndpoint,
            natType = natType
        )
    }
}

/**
 * Minimal RFC 5389 STUN Binding Request client to discover real public reflexive IP:Port.
 */
object StunDiscoveryClient {
    private const val STUN_BINDING_REQUEST = 0x0001
    private const val STUN_BINDING_RESPONSE = 0x0101
    private const val MAGIC_COOKIE = 0x2112A442
    private const val ATTR_MAPPED_ADDRESS = 0x0001
    private const val ATTR_XOR_MAPPED_ADDRESS = 0x0020
    private val random = SecureRandom()

    data class StunResult(
        val success: Boolean,
        val publicIp: String? = null,
        val publicPort: Int = 0,
        val endpointLabel: String? = null,
        val natNote: String = "Unknown"
    )

    fun discover(host: String, port: Int, timeoutMs: Int = 3000): StunResult {
        if (host.isBlank() || port !in 1..65535) {
            return StunResult(false, natNote = "Invalid STUN config")
        }
        return runCatching {
            val address = InetAddress.getByName(host)
            val txId = ByteArray(12).also { random.nextBytes(it) }
            val req = ByteBuffer.allocate(20)
                .putShort(STUN_BINDING_REQUEST.toShort())
                .putShort(0)
                .putInt(MAGIC_COOKIE)
                .put(txId)
                .array()

            DatagramSocket().use { socket ->
                socket.soTimeout = timeoutMs
                socket.send(DatagramPacket(req, req.size, address, port))
                val respBuf = ByteArray(512)
                val packet = DatagramPacket(respBuf, respBuf.size)
                socket.receive(packet)
                parseResponse(respBuf, packet.length, txId)
            }
        }.getOrElse {
            StunResult(false, natNote = "STUN unreachable — relay fallback ready")
        }
    }

    internal fun parseResponse(data: ByteArray, length: Int, expectedTxId: ByteArray): StunResult {
        if (length < 20) return StunResult(false, natNote = "Malformed STUN reply")
        val buf = ByteBuffer.wrap(data, 0, length)
        val msgType = buf.short.toInt() and 0xFFFF
        val msgLen = buf.short.toInt() and 0xFFFF
        val cookie = buf.int
        val txId = ByteArray(12)
        buf.get(txId)
        if (msgType != STUN_BINDING_RESPONSE || cookie != MAGIC_COOKIE || !txId.contentEquals(expectedTxId)) {
            return StunResult(false, natNote = "Invalid STUN response")
        }
        val end = minOf(length, 20 + msgLen)
        while (buf.position() + 4 <= end) {
            val attrType = buf.short.toInt() and 0xFFFF
            val attrLen = buf.short.toInt() and 0xFFFF
            val attrStart = buf.position()
            if (attrStart + attrLen > end) break
            if ((attrType == ATTR_XOR_MAPPED_ADDRESS || attrType == ATTR_MAPPED_ADDRESS) && attrLen >= 8) {
                buf.get() // reserved
                val family = buf.get().toInt() and 0xFF
                if (family == 0x01) { // IPv4
                    var mappedPort = buf.short.toInt() and 0xFFFF
                    val ipBytes = ByteArray(4)
                    buf.get(ipBytes)
                    if (attrType == ATTR_XOR_MAPPED_ADDRESS) {
                        mappedPort = mappedPort xor (MAGIC_COOKIE ushr 16)
                        val cookieBytes = ByteBuffer.allocate(4).putInt(MAGIC_COOKIE).array()
                        for (i in 0..3) {
                            ipBytes[i] = (ipBytes[i].toInt() xor cookieBytes[i].toInt()).toByte()
                        }
                    }
                    val ip = ipBytes.joinToString(".") { (it.toInt() and 0xFF).toString() }
                    return StunResult(
                        success = true,
                        publicIp = ip,
                        publicPort = mappedPort,
                        endpointLabel = "$ip:$mappedPort",
                        natNote = "Reflexive IP discovered"
                    )
                }
            }
            val padded = (attrLen + 3) and 3.inv()
            buf.position(minOf(end, attrStart + padded))
        }
        return StunResult(false, natNote = "No mapped address")
    }
}
