package com.example.models

import com.squareup.moshi.JsonClass

enum class OperatingMode {
    IDLE,
    PROVIDER,
    RECEIVER
}

/**
 * Every state corresponds strictly to a real backend, signaling, or networking event.
 */
enum class ConnectionState(val label: String) {
    DISCONNECTED("Disconnected"),
    SEARCHING_PROVIDER("Searching for provider"),
    PROVIDER_FOUND("Provider found"),
    REQUEST_PENDING("Request pending"),
    REQUEST_APPROVED("Request approved"),
    ESTABLISHING_TUNNEL("Establishing tunnel"),
    CONNECTING("Connecting"),
    CONNECTED("Connected"),
    RECONNECTING("Reconnecting"),
    RELAY_ACTIVE("Relay connection active"),
    CONNECTION_FAILED("Connection failed"),
    PROVIDER_UNAVAILABLE("Provider unavailable"),
    ACCESS_DENIED("Access denied"),
    SESSION_EXPIRED("Session expired")
}

enum class TransportPath(val label: String) {
    NONE("Inactive"),
    DIRECT("Direct P2P"),
    RELAY("Encrypted Relay")
}

enum class ThemeMode(val label: String) {
    DARK("Dark Navy"),
    LIGHT("Clean Light"),
    SYSTEM("System Default")
}

enum class DnsPreset(val label: String, val primaryIp: String, val secondaryIp: String) {
    CLOUDFLARE("Cloudflare", "1.1.1.1", "1.0.0.1"),
    GOOGLE("Google DNS", "8.8.8.8", "8.8.4.4"),
    QUAD9("Quad9", "9.9.9.9", "149.112.112.112")
}

@JsonClass(generateAdapter = true)
data class UserProfile(
    val id: String,
    val email: String,
    val displayName: String,
    val createdAt: String = ""
)

@JsonClass(generateAdapter = true)
data class DeviceInfo(
    val id: String,
    val deviceCode: String,
    val deviceName: String,
    val model: String = "",
    val publicKey: String = "",
    val keyFingerprint: String = "",
    val isOnline: Boolean = false,
    val isSharing: Boolean = false,
    val isRevoked: Boolean = false,
    val isTrusted: Boolean = false,
    val isBlocked: Boolean = false,
    val lastSeenAt: String = ""
)

@JsonClass(generateAdapter = true)
data class ConnectionRequestItem(
    val id: String,
    val providerDeviceId: String,
    val providerDeviceCode: String = "",
    val receiverDeviceId: String,
    val receiverDeviceCode: String = "",
    val receiverDeviceName: String = "Unknown Android Device",
    val receiverPublicKey: String = "",
    val status: String = "pending",
    val createdAt: String = "",
    val expiresAt: String = ""
)

@JsonClass(generateAdapter = true)
data class TunnelInfo(
    val sessionId: String,
    val relayUrl: String = "",
    val relayToken: String = "",
    val peerPublicKey: String = "",
    val peerStunEndpoint: String = "",
    val localTunnelIp: String = "10.88.0.2",
    val gatewayTunnelIp: String = "10.88.0.1",
    val dnsServers: List<String> = listOf("1.1.1.1", "8.8.8.8"),
    val mtu: Int = 1280,
    val expiresAt: String = "",
    val mode: String = "relay"
)

@JsonClass(generateAdapter = true)
data class ActiveSessionInfo(
    val id: String,
    val role: String = "receiver",
    val providerDeviceId: String,
    val providerDeviceCode: String,
    val providerDeviceName: String,
    val receiverDeviceId: String,
    val receiverDeviceCode: String,
    val receiverDeviceName: String,
    val status: String = "connecting",
    val transportMode: String = "relay",
    val bytesReceived: Long = 0L,
    val bytesSent: Long = 0L,
    val startedAt: Long = 0L,
    val maxBytesLimit: Long = 0L,
    val maxDurationSeconds: Int = 0
)

@JsonClass(generateAdapter = true)
data class TrafficSnapshot(
    val sessionBytesRx: Long = 0L,
    val sessionBytesTx: Long = 0L,
    val downloadBps: Long = 0L,
    val uploadBps: Long = 0L,
    val durationSeconds: Long = 0L,
    val activeTcpFlows: Int = 0,
    val activeUdpFlows: Int = 0,
    val lastPacketAtMs: Long = 0L
)

@JsonClass(generateAdapter = true)
data class NetworkSnapshot(
    val hasInternet: Boolean = false,
    val isValidated: Boolean = false,
    val transportType: String = "None",
    val isMetered: Boolean = false,
    val publicStunEndpoint: String? = null,
    val natType: String = "Unknown"
)

@JsonClass(generateAdapter = true)
data class UsageSummary(
    val totalBytesRx: Long = 0L,
    val totalBytesTx: Long = 0L,
    val sessionCount: Int = 0,
    val periodDays: Int = 30
)

@JsonClass(generateAdapter = true)
data class SessionHistoryRecord(
    val id: String,
    val role: String,
    val peerDeviceCode: String,
    val peerDeviceName: String,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val durationSeconds: Long,
    val bytesReceived: Long,
    val bytesSent: Long,
    val transportMode: String,
    val status: String
)

data class AppSettings(
    val apiBaseUrl: String = "",
    val wsBaseUrl: String = "",
    val stunHost: String = "stun.l.google.com",
    val stunPort: Int = 19302,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val notificationsEnabled: Boolean = true,
    val autoReconnect: Boolean = true,
    val connectionTimeoutSeconds: Int = 30,
    val maxDataLimitMb: Long = 0L,
    val maxDurationMinutes: Int = 0,
    val allowTrustedAutoApprove: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val dnsPreset: DnsPreset = DnsPreset.CLOUDFLARE,
    val lowLatencyMode: Boolean = true
)
