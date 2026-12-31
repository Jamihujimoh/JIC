package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.JicUiState
import com.example.models.ConnectionState
import com.example.models.TransportPath
import com.example.ui.components.JicCard
import com.example.ui.components.JicConnectionOrb
import com.example.ui.components.JicTopHeader
import com.example.ui.components.MetricTile
import com.example.ui.components.PrivacyDisclosureCard
import com.example.ui.components.StatusPill
import com.example.ui.components.connectionStateColor
import com.example.ui.theme.JicBlue
import com.example.ui.theme.JicCrimson
import com.example.ui.theme.JicCyan
import com.example.ui.theme.JicEmerald
import com.example.utils.JicFormatUtils

@Composable
fun ConnectedScreen(
    state: JicUiState,
    onDisconnect: () -> Unit,
    onBack: () -> Unit
) {
    val isLive = state.connectionState == ConnectionState.CONNECTED ||
        state.connectionState == ConnectionState.RELAY_ACTIVE
    val orbColor = connectionStateColor(state.connectionState)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        JicTopHeader(
            title = if (isLive) "Tunnel Active" else state.connectionState.label,
            subtitle = "System-wide encrypted routing via VPNService",
            onBack = onBack
        )

        Spacer(modifier = Modifier.height(16.dp))

        JicConnectionOrb(active = isLive, accent = orbColor, size = 180.dp) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Filled.Shield,
                    contentDescription = null,
                    tint = orbColor,
                    modifier = Modifier.size(38.dp)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = JicFormatUtils.formatDuration(state.traffic.durationSeconds),
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = state.transportPath.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = orbColor
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusPill(label = state.connectionState.label, tone = orbColor, pulsing = isLive)
            StatusPill(
                label = when (state.transportPath) {
                    TransportPath.DIRECT -> "Direct P2P"
                    TransportPath.RELAY -> "Relay Encrypted"
                    TransportPath.NONE -> "No Tunnel"
                },
                tone = if (state.transportPath == TransportPath.DIRECT) JicEmerald else JicCyan
            )
        }

        Spacer(modifier = Modifier.height(18.dp))

        JicCard(highlighted = isLive) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Provider Device", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        state.connectedPeerName.ifBlank { "No active provider" },
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        state.connectedPeerCode.ifBlank { "—" },
                        style = MaterialTheme.typography.labelMedium,
                        color = JicCyan
                    )
                }
                Icon(Icons.Filled.Public, contentDescription = null, tint = orbColor, modifier = Modifier.size(28.dp))
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricTile(
                label = "Download Speed",
                value = JicFormatUtils.formatSpeedBps(state.traffic.downloadBps),
                icon = Icons.Filled.ArrowDownward,
                accent = JicEmerald,
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                label = "Upload Speed",
                value = JicFormatUtils.formatSpeedBps(state.traffic.uploadBps),
                icon = Icons.Filled.ArrowUpward,
                accent = JicCyan,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricTile(
                label = "Downloaded",
                value = JicFormatUtils.formatBytes(state.traffic.sessionBytesRx),
                icon = Icons.Filled.DataUsage,
                accent = JicBlue,
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                label = "Uploaded",
                value = JicFormatUtils.formatBytes(state.traffic.sessionBytesTx),
                icon = Icons.Filled.DataUsage,
                accent = JicCyan,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            MetricTile(
                label = "Active TCP Flows",
                value = "${state.traffic.activeTcpFlows}",
                icon = Icons.Filled.Hub,
                accent = JicEmerald,
                modifier = Modifier.weight(1f)
            )
            MetricTile(
                label = "Session Duration",
                value = JicFormatUtils.formatDuration(state.traffic.durationSeconds),
                icon = Icons.Filled.Schedule,
                accent = JicBlue,
                modifier = Modifier.weight(1f)
            )
        }

        Spacer(modifier = Modifier.height(14.dp))
        PrivacyDisclosureCard()
        Spacer(modifier = Modifier.height(18.dp))

        Button(
            onClick = onDisconnect,
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = JicCrimson, contentColor = Color.White),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("connected_disconnect_button")
        ) {
            Icon(Icons.Filled.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Disconnect Tunnel", style = MaterialTheme.typography.labelLarge)
        }
        Spacer(modifier = Modifier.height(20.dp))
    }
}
