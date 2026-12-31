package com.example.networking

import java.nio.ByteBuffer

/**
 * Binary wire framing carried inside AES-256-GCM encrypted tunnel payloads between
 * Receiver (JicVpnService) and Provider (ProviderGatewayService).
 *
 * Frame layout:
 * [1 byte: type] [4 bytes: flowId (big-endian)] [2 bytes: payloadLen] [payload bytes]
 */
object TunnelFraming {
    const val TYPE_PING: Byte = 0x01
    const val TYPE_PONG: Byte = 0x02
    const val TYPE_TCP_OPEN: Byte = 0x10
    const val TYPE_TCP_OPEN_OK: Byte = 0x11
    const val TYPE_TCP_DATA: Byte = 0x12
    const val TYPE_TCP_CLOSE: Byte = 0x13
    const val TYPE_UDP_SEND: Byte = 0x20
    const val TYPE_UDP_RECV: Byte = 0x21
    const val TYPE_LIMIT_REACHED: Byte = 0x30

    const val HEADER_SIZE = 7
    const val MAX_PAYLOAD_SIZE = 16384

    data class Frame(
        val type: Byte,
        val flowId: Int,
        val payload: ByteArray
    )

    fun encode(type: Byte, flowId: Int, payload: ByteArray = ByteArray(0)): ByteArray {
        require(payload.size <= MAX_PAYLOAD_SIZE) { "Frame payload exceeds $MAX_PAYLOAD_SIZE bytes" }
        return ByteBuffer.allocate(HEADER_SIZE + payload.size)
            .put(type)
            .putInt(flowId)
            .putShort(payload.size.toShort())
            .put(payload)
            .array()
    }

    fun decode(bytes: ByteArray): Frame? {
        if (bytes.size < HEADER_SIZE) return null
        val buf = ByteBuffer.wrap(bytes)
        val type = buf.get()
        val flowId = buf.int
        val len = buf.short.toInt() and 0xFFFF
        if (bytes.size < HEADER_SIZE + len) return null
        val payload = ByteArray(len)
        buf.get(payload)
        return Frame(type, flowId, payload)
    }

    /**
     * Encodes an IPv4 endpoint payload: [4 bytes IPv4] [2 bytes port].
     */
    fun encodeEndpoint(ipv4: ByteArray, port: Int): ByteArray {
        require(ipv4.size == 4) { "Expected 4-byte IPv4 address" }
        return ByteBuffer.allocate(6)
            .put(ipv4)
            .putShort(port.toShort())
            .array()
    }

    fun decodeEndpoint(payload: ByteArray): Pair<ByteArray, Int>? {
        if (payload.size < 6) return null
        val ip = payload.copyOfRange(0, 4)
        val port = ((payload[4].toInt() and 0xFF) shl 8) or (payload[5].toInt() and 0xFF)
        return ip to port
    }

    /**
     * Encodes a UDP datagram frame payload: [4B dst/src IP] [2B dst/src port] [2B peerPort] [data].
     */
    fun encodeUdpPayload(ip: ByteArray, remotePort: Int, localPort: Int, data: ByteArray): ByteArray {
        require(ip.size == 4) { "Expected 4-byte IPv4 address" }
        return ByteBuffer.allocate(8 + data.size)
            .put(ip)
            .putShort(remotePort.toShort())
            .putShort(localPort.toShort())
            .put(data)
            .array()
    }

    data class UdpFramePayload(
        val ip: ByteArray,
        val remotePort: Int,
        val localPort: Int,
        val data: ByteArray
    )

    fun decodeUdpPayload(payload: ByteArray): UdpFramePayload? {
        if (payload.size < 8) return null
        val buf = ByteBuffer.wrap(payload)
        val ip = ByteArray(4)
        buf.get(ip)
        val remotePort = buf.short.toInt() and 0xFFFF
        val localPort = buf.short.toInt() and 0xFFFF
        val data = ByteArray(buf.remaining())
        buf.get(data)
        return UdpFramePayload(ip, remotePort, localPort, data)
    }

    fun ipv4BytesToString(ip: ByteArray): String =
        ip.joinToString(".") { (it.toInt() and 0xFF).toString() }

    /**
     * Blocks loopback, link-local, multicast, and private LAN destinations on the provider phone
     * so remote receivers cannot scan or access Phone A's local network.
     */
    fun isDisallowedDestination(ip: ByteArray): Boolean {
        if (ip.size != 4) return true
        val b0 = ip[0].toInt() and 0xFF
        val b1 = ip[1].toInt() and 0xFF
        return when {
            b0 == 0 -> true
            b0 == 10 -> true
            b0 == 127 -> true
            b0 == 100 && b1 in 64..127 -> true // CGNAT
            b0 == 169 && b1 == 254 -> true // Link-local / metadata
            b0 == 172 && b1 in 16..31 -> true
            b0 == 192 && b1 == 168 -> true
            b0 >= 224 -> true // Multicast & reserved
            else -> false
        }
    }
}
