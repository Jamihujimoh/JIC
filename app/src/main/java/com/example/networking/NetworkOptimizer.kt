package com.example.networking

import com.example.models.DnsPreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI

data class LatencyResult(
    val label: String,
    val host: String,
    val latencyMs: Long?,
    val preset: DnsPreset? = null
)

/**
 * Measures real TCP handshake latency (in milliseconds) to public DNS resolvers
 * and the configured JIC backend server. Uses minimal data and never fabricates speeds.
 */
object NetworkOptimizer {

    suspend fun measureAll(apiBaseUrl: String): List<LatencyResult> = withContext(Dispatchers.IO) {
        val targets = mutableListOf<Triple<String, String, Pair<Int, DnsPreset?>>>()
        DnsPreset.entries.forEach { preset ->
            targets.add(Triple(preset.label, preset.primaryIp, 443 to preset))
        }
        extractHostAndPort(apiBaseUrl)?.let { (host, port) ->
            targets.add(Triple("JIC Backend", host, port to null))
        }

        targets.map { (label, host, portAndPreset) ->
            val (port, preset) = portAndPreset
            LatencyResult(
                label = label,
                host = host,
                latencyMs = measureTcpLatencyMs(host, port, timeoutMs = 2500),
                preset = preset
            )
        }
    }

    private fun measureTcpLatencyMs(host: String, port: Int, timeoutMs: Int): Long? {
        return runCatching {
            Socket().use { socket ->
                val startNs = System.nanoTime()
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
                elapsedMs.coerceAtLeast(1L)
            }
        }.getOrNull()
    }

    private fun extractHostAndPort(url: String): Pair<String, Int>? {
        if (url.isBlank()) return null
        return runCatching {
            val uri = URI(url.trim())
            val host = uri.host ?: return null
            val port = when {
                uri.port > 0 -> uri.port
                uri.scheme.equals("https", ignoreCase = true) -> 443
                else -> 80
            }
            host to port
        }.getOrNull()
    }
}
