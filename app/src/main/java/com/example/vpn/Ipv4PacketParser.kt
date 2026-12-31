package com.example.vpn

import java.nio.ByteBuffer

/**
 * Pure Kotlin IPv4 + TCP + UDP packet parser and synthesizer for unrooted Android TUN forwarding.
 * Handles header validation, RFC 1071 Internet checksums, and response packet construction.
 */
object Ipv4PacketParser {
    const val PROTO_ICMP = 1
    const val PROTO_TCP = 6
    const val PROTO_UDP = 17

    const val TCP_FIN = 0x01
    const val TCP_SYN = 0x02
    const val TCP_RST = 0x04
    const val TCP_PSH = 0x08
    const val TCP_ACK = 0x10

    data class ParsedPacket(
        val version: Int,
        val ipHeaderLength: Int,
        val totalLength: Int,
        val protocol: Int,
        val srcIp: ByteArray,
        val dstIp: ByteArray,
        val transportOffset: Int,
        val tcp: TcpHeader? = null,
        val udp: UdpHeader? = null,
        val payload: ByteArray = ByteArray(0)
    )

    data class TcpHeader(
        val srcPort: Int,
        val dstPort: Int,
        val seq: Long,
        val ack: Long,
        val dataOffset: Int,
        val flags: Int,
        val window: Int
    ) {
        val isSyn: Boolean get() = (flags and TCP_SYN) != 0
        val isAck: Boolean get() = (flags and TCP_ACK) != 0
        val isFin: Boolean get() = (flags and TCP_FIN) != 0
        val isRst: Boolean get() = (flags and TCP_RST) != 0
        val isPsh: Boolean get() = (flags and TCP_PSH) != 0
    }

    data class UdpHeader(
        val srcPort: Int,
        val dstPort: Int,
        val length: Int
    )

    fun parse(raw: ByteArray, length: Int): ParsedPacket? {
        if (length < 20) return null
        val verIhl = raw[0].toInt() and 0xFF
        val version = verIhl ushr 4
        if (version != 4) return null
        val ihl = (verIhl and 0x0F) * 4
        if (ihl < 20 || length < ihl) return null

        val totalLen = ((raw[2].toInt() and 0xFF) shl 8) or (raw[3].toInt() and 0xFF)
        val effectiveLen = minOf(length, totalLen)
        if (effectiveLen < ihl) return null

        val protocol = raw[9].toInt() and 0xFF
        val srcIp = raw.copyOfRange(12, 16)
        val dstIp = raw.copyOfRange(16, 20)

        return when (protocol) {
            PROTO_TCP -> {
                if (effectiveLen < ihl + 20) return null
                val buf = ByteBuffer.wrap(raw, ihl, effectiveLen - ihl)
                val srcPort = buf.short.toInt() and 0xFFFF
                val dstPort = buf.short.toInt() and 0xFFFF
                val seq = buf.int.toLong() and 0xFFFFFFFFL
                val ack = buf.int.toLong() and 0xFFFFFFFFL
                val dataOff = ((buf.get().toInt() and 0xFF) ushr 4) * 4
                val flags = buf.get().toInt() and 0xFF
                val window = buf.short.toInt() and 0xFFFF
                if (dataOff < 20 || effectiveLen < ihl + dataOff) return null
                val payloadStart = ihl + dataOff
                val payload = if (payloadStart < effectiveLen) {
                    raw.copyOfRange(payloadStart, effectiveLen)
                } else ByteArray(0)
                ParsedPacket(
                    version = 4,
                    ipHeaderLength = ihl,
                    totalLength = effectiveLen,
                    protocol = PROTO_TCP,
                    srcIp = srcIp,
                    dstIp = dstIp,
                    transportOffset = ihl,
                    tcp = TcpHeader(srcPort, dstPort, seq, ack, dataOff, flags, window),
                    payload = payload
                )
            }
            PROTO_UDP -> {
                if (effectiveLen < ihl + 8) return null
                val srcPort = ((raw[ihl].toInt() and 0xFF) shl 8) or (raw[ihl + 1].toInt() and 0xFF)
                val dstPort = ((raw[ihl + 2].toInt() and 0xFF) shl 8) or (raw[ihl + 3].toInt() and 0xFF)
                val udpLen = ((raw[ihl + 4].toInt() and 0xFF) shl 8) or (raw[ihl + 5].toInt() and 0xFF)
                val payloadStart = ihl + 8
                val payloadEnd = minOf(effectiveLen, ihl + udpLen)
                val payload = if (payloadStart < payloadEnd) {
                    raw.copyOfRange(payloadStart, payloadEnd)
                } else ByteArray(0)
                ParsedPacket(
                    version = 4,
                    ipHeaderLength = ihl,
                    totalLength = effectiveLen,
                    protocol = PROTO_UDP,
                    srcIp = srcIp,
                    dstIp = dstIp,
                    transportOffset = ihl,
                    udp = UdpHeader(srcPort, dstPort, udpLen),
                    payload = payload
                )
            }
            else -> ParsedPacket(
                version = 4,
                ipHeaderLength = ihl,
                totalLength = effectiveLen,
                protocol = protocol,
                srcIp = srcIp,
                dstIp = dstIp,
                transportOffset = ihl
            )
        }
    }

    fun buildTcpPacket(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        seq: Long,
        ack: Long,
        flags: Int,
        window: Int = 65535,
        payload: ByteArray = ByteArray(0)
    ): ByteArray {
        val ipLen = 20
        val tcpLen = 20 + payload.size
        val totalLen = ipLen + tcpLen
        val packet = ByteArray(totalLen)
        val buf = ByteBuffer.wrap(packet)

        // IPv4 Header
        buf.put(0x45.toByte())
        buf.put(0x00.toByte())
        buf.putShort(totalLen.toShort())
        buf.putShort(0) // ID
        buf.putShort(0x4000.toShort()) // Don't Fragment
        buf.put(64.toByte()) // TTL
        buf.put(PROTO_TCP.toByte())
        buf.putShort(0) // checksum placeholder
        buf.put(srcIp)
        buf.put(dstIp)

        // TCP Header
        buf.putShort(srcPort.toShort())
        buf.putShort(dstPort.toShort())
        buf.putInt((seq and 0xFFFFFFFFL).toInt())
        buf.putInt((ack and 0xFFFFFFFFL).toInt())
        buf.put(0x50.toByte()) // 20 byte TCP header
        buf.put(flags.toByte())
        buf.putShort(window.toShort())
        buf.putShort(0) // TCP checksum placeholder
        buf.putShort(0) // urgent pointer
        buf.put(payload)

        val ipSum = checksum(packet, 0, ipLen)
        packet[10] = (ipSum ushr 8).toByte()
        packet[11] = (ipSum and 0xFF).toByte()

        val tcpSum = transportChecksum(srcIp, dstIp, PROTO_TCP, packet, ipLen, tcpLen)
        packet[ipLen + 16] = (tcpSum ushr 8).toByte()
        packet[ipLen + 17] = (tcpSum and 0xFF).toByte()

        return packet
    }

    fun buildUdpPacket(
        srcIp: ByteArray,
        dstIp: ByteArray,
        srcPort: Int,
        dstPort: Int,
        payload: ByteArray
    ): ByteArray {
        val ipLen = 20
        val udpLen = 8 + payload.size
        val totalLen = ipLen + udpLen
        val packet = ByteArray(totalLen)
        val buf = ByteBuffer.wrap(packet)

        // IPv4 Header
        buf.put(0x45.toByte())
        buf.put(0x00.toByte())
        buf.putShort(totalLen.toShort())
        buf.putShort(0)
        buf.putShort(0)
        buf.put(64.toByte())
        buf.put(PROTO_UDP.toByte())
        buf.putShort(0)
        buf.put(srcIp)
        buf.put(dstIp)

        // UDP Header
        buf.putShort(srcPort.toShort())
        buf.putShort(dstPort.toShort())
        buf.putShort(udpLen.toShort())
        buf.putShort(0)
        buf.put(payload)

        val ipSum = checksum(packet, 0, ipLen)
        packet[10] = (ipSum ushr 8).toByte()
        packet[11] = (ipSum and 0xFF).toByte()

        val udpSum = transportChecksum(srcIp, dstIp, PROTO_UDP, packet, ipLen, udpLen)
        packet[ipLen + 6] = (udpSum ushr 8).toByte()
        packet[ipLen + 7] = (udpSum and 0xFF).toByte()

        return packet
    }

    fun checksum(data: ByteArray, offset: Int, length: Int): Int {
        var sum = 0L
        var i = offset
        val end = offset + length
        while (i + 1 < end) {
            sum += ((data[i].toInt() and 0xFF) shl 8) or (data[i + 1].toInt() and 0xFF)
            i += 2
        }
        if (i < end) {
            sum += (data[i].toInt() and 0xFF) shl 8
        }
        while ((sum ushr 16) != 0L) {
            sum = (sum and 0xFFFFL) + (sum ushr 16)
        }
        return (sum.inv() and 0xFFFFL).toInt()
    }

    private fun transportChecksum(
        srcIp: ByteArray,
        dstIp: ByteArray,
        protocol: Int,
        packet: ByteArray,
        offset: Int,
        length: Int
    ): Int {
        val pseudo = ByteArray(12 + length)
        System.arraycopy(srcIp, 0, pseudo, 0, 4)
        System.arraycopy(dstIp, 0, pseudo, 4, 4)
        pseudo[8] = 0
        pseudo[9] = protocol.toByte()
        pseudo[10] = (length ushr 8).toByte()
        pseudo[11] = (length and 0xFF).toByte()
        System.arraycopy(packet, offset, pseudo, 12, length)
        return checksum(pseudo, 0, pseudo.size)
    }
}
