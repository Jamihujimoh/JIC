package com.example

import com.example.networking.TunnelFraming
import com.example.security.InputValidators
import com.example.utils.JicFormatUtils
import com.example.vpn.Ipv4PacketParser
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JicCoreUnitTest {

    @Test
    fun tunnelFraming_roundTripTcpAndUdp() {
        val ip = byteArrayOf(1, 1, 1, 1)
        val openPayload = TunnelFraming.encodeEndpoint(ip, 443)
        val encoded = TunnelFraming.encode(TunnelFraming.TYPE_TCP_OPEN, 42, openPayload)
        val decoded = TunnelFraming.decode(encoded)
        assertNotNull(decoded)
        assertEquals(TunnelFraming.TYPE_TCP_OPEN, decoded!!.type)
        assertEquals(42, decoded.flowId)
        val ep = TunnelFraming.decodeEndpoint(decoded.payload)
        assertNotNull(ep)
        assertArrayEquals(ip, ep!!.first)
        assertEquals(443, ep.second)

        val udpData = "dns-query".toByteArray()
        val udpPayload = TunnelFraming.encodeUdpPayload(ip, 53, 51234, udpData)
        val udpDecoded = TunnelFraming.decodeUdpPayload(udpPayload)
        assertNotNull(udpDecoded)
        assertEquals(53, udpDecoded!!.remotePort)
        assertEquals(51234, udpDecoded.localPort)
        assertArrayEquals(udpData, udpDecoded.data)
    }

    @Test
    fun destinationGuard_blocksPrivateAndAllowsPublic() {
        assertTrue(TunnelFraming.isDisallowedDestination(byteArrayOf(127, 0, 0, 1)))
        assertTrue(TunnelFraming.isDisallowedDestination(byteArrayOf(10, 0, 0, 5)))
        assertTrue(TunnelFraming.isDisallowedDestination(byteArrayOf(192.toByte(), 168.toByte(), 1, 10)))
        assertTrue(TunnelFraming.isDisallowedDestination(byteArrayOf(169.toByte(), 254.toByte(), 169.toByte(), 254.toByte())))
        assertFalse(TunnelFraming.isDisallowedDestination(byteArrayOf(1, 1, 1, 1)))
        assertFalse(TunnelFraming.isDisallowedDestination(byteArrayOf(8, 8, 8, 8)))
    }

    @Test
    fun ipv4PacketParser_buildsAndParsesTcpAndUdpPackets() {
        val src = byteArrayOf(10, 88, 0, 2)
        val dst = byteArrayOf(93.toByte(), 184.toByte(), 216.toByte(), 34)
        val body = "hello".toByteArray()

        val tcpRaw = Ipv4PacketParser.buildTcpPacket(
            srcIp = src,
            dstIp = dst,
            srcPort = 54321,
            dstPort = 443,
            seq = 100L,
            ack = 200L,
            flags = Ipv4PacketParser.TCP_PSH or Ipv4PacketParser.TCP_ACK,
            payload = body
        )
        val tcpParsed = Ipv4PacketParser.parse(tcpRaw, tcpRaw.size)
        assertNotNull(tcpParsed)
        assertEquals(Ipv4PacketParser.PROTO_TCP, tcpParsed!!.protocol)
        val tcp = tcpParsed.tcp!!
        assertEquals(54321, tcp.srcPort)
        assertEquals(443, tcp.dstPort)
        assertEquals(100L, tcp.seq)
        assertEquals(200L, tcp.ack)
        assertTrue(tcp.isPsh && tcp.isAck)
        assertArrayEquals(body, tcpParsed.payload)

        val udpRaw = Ipv4PacketParser.buildUdpPacket(src, dst, 40000, 53, body)
        val udpParsed = Ipv4PacketParser.parse(udpRaw, udpRaw.size)
        assertNotNull(udpParsed)
        assertEquals(Ipv4PacketParser.PROTO_UDP, udpParsed!!.protocol)
        assertEquals(53, udpParsed.udp!!.dstPort)
        assertArrayEquals(body, udpParsed.payload)
    }

    @Test
    fun validatorsAndFormatters_workAccurately() {
        assertTrue(InputValidators.isValidDeviceCode("JIC-AB12-CD34"))
        assertTrue(InputValidators.isValidDeviceCode("jic://jic-ab12-cd34"))
        assertFalse(InputValidators.isValidDeviceCode("1234"))
        assertTrue(InputValidators.isValidBackendUrl("https://jic.example.com"))
        assertFalse(InputValidators.isValidBackendUrl("http://public.example.com"))
        assertEquals("0 B", JicFormatUtils.formatBytes(0))
        assertEquals("1.00 KB", JicFormatUtils.formatBytes(1024))
        assertEquals("01:05", JicFormatUtils.formatDuration(65))
        assertEquals("wss://jic.example.com", JicFormatUtils.deriveWsUrlFromApi("https://jic.example.com/"))
    }
}
