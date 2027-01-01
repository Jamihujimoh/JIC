package com.example.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.BatterySaver
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.JicUiState
import com.example.R
import com.example.database.KnownDeviceEntity
import com.example.models.DnsPreset
import com.example.models.ThemeMode
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.JicCard
import com.example.ui.components.JicTopHeader
import com.example.ui.components.MetricTile
import com.example.ui.components.StatusPill
import com.example.ui.theme.JicAmber
import com.example.ui.theme.JicBlue
import com.example.ui.theme.JicCrimson
import com.example.ui.theme.JicCyan
import com.example.ui.theme.JicEmerald
import com.example.utils.JicFormatUtils

@Composable
fun DeviceManagementScreen(
    state: JicUiState,
    onToggleTrusted: (KnownDeviceEntity) -> Unit,
    onToggleBlocked: (KnownDeviceEntity) -> Unit,
    onRevokeDevice: (KnownDeviceEntity) -> Unit,
    onBack: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(modifier = Modifier.height(4.dp)) }
        item {
            JicTopHeader(
                title = "Device Management",
                subtitle = "Review, trust, block, or revoke paired peers",
                onBack = onBack
            )
        }

        if (state.knownDevices.isEmpty()) {
            item {
                EmptyStatePanel(
                    icon = Icons.Filled.Devices,
                    title = "No paired devices yet",
                    description = "Devices you approve or connect to will be listed here for access control and revocation."
                )
            }
        } else {
            items(state.knownDevices, key = { it.id }) { dev ->
                JicCard(highlighted = !dev.isBlocked && !dev.isRevoked && dev.isTrusted) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(dev.deviceName, style = MaterialTheme.typography.titleLarge)
                            Text(dev.deviceCode, style = MaterialTheme.typography.labelMedium, color = JicCyan)
                            Text(
                                "FP: ${dev.keyFingerprint} • ${JicFormatUtils.formatBytes(dev.totalBytesRx + dev.totalBytesTx)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(
                            label = when {
                                dev.isRevoked -> "Revoked"
                                dev.isBlocked -> "Blocked"
                                dev.isTrusted -> "Trusted"
                                else -> "Standard"
                            },
                            tone = when {
                                dev.isRevoked || dev.isBlocked -> JicCrimson
                                dev.isTrusted -> JicEmerald
                                else -> JicCyan
                            }
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onToggleTrusted(dev) },
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (dev.isTrusted) "Untrust" else "Trust")
                        }
                        OutlinedButton(
                            onClick = { onToggleBlocked(dev) },
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Filled.Block, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (dev.isBlocked) "Unblock" else "Block")
                        }
                        OutlinedButton(
                            onClick = { onRevokeDevice(dev) },
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Text("Revoke", color = JicCrimson)
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
fun DataUsageScreen(
    state: JicUiState,
    onUpdateMaxDataMb: (Long) -> Unit,
    onUpdateMaxDurationMin: (Int) -> Unit
) {
    val samples = remember(state.recentTrafficSamples) {
        state.recentTrafficSamples.take(20).reversed()
    }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { Spacer(modifier = Modifier.height(4.dp)) }
        item {
            JicTopHeader(
                title = "Data & Bandwidth",
                subtitle = "Measured tunnel usage & allowance limits"
            )
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                MetricTile(
                    label = "Total Received",
                    value = JicFormatUtils.formatBytes(state.totalRxBytes),
                    icon = Icons.Filled.ArrowDownward,
                    accent = JicEmerald,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Total Sent",
                    value = JicFormatUtils.formatBytes(state.totalTxBytes),
                    icon = Icons.Filled.ArrowUpward,
                    accent = JicCyan,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            JicCard {
                Text("Current Session Usage", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    JicFormatUtils.formatBytes(state.traffic.sessionBytesRx + state.traffic.sessionBytesTx),
                    style = MaterialTheme.typography.displaySmall,
                    color = JicCyan
                )
                Text(
                    "RX ${JicFormatUtils.formatBytes(state.traffic.sessionBytesRx)} • TX ${JicFormatUtils.formatBytes(state.traffic.sessionBytesTx)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            JicCard {
                Text("Measured Traffic Samples", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                if (samples.isEmpty()) {
                    Text(
                        "No packets measured yet. Real bars will plot here as traffic crosses the encrypted JIC tunnel.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    val maxVal = samples.maxOf { (it.bytesRxDelta + it.bytesTxDelta).coerceAtLeast(1L) }.toFloat()
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .padding(vertical = 8.dp)
                    ) {
                        val barCount = samples.size
                        val spacing = 6.dp.toPx()
                        val barWidth = ((size.width - spacing * (barCount - 1)) / barCount).coerceAtLeast(4f)
                        samples.forEachIndexed { idx, s ->
                            val rxH = (s.bytesRxDelta.toFloat() / maxVal) * size.height
                            val txH = (s.bytesTxDelta.toFloat() / maxVal) * size.height
                            val x = idx * (barWidth + spacing)
                            drawRoundRect(
                                color = JicEmerald,
                                topLeft = Offset(x, size.height - rxH),
                                size = Size(barWidth, rxH.coerceAtLeast(2f)),
                                cornerRadius = CornerRadius(4f, 4f)
                            )
                            drawRoundRect(
                                color = JicCyan.copy(alpha = 0.85f),
                                topLeft = Offset(x, (size.height - rxH - txH).coerceAtLeast(0f)),
                                size = Size(barWidth, txH.coerceAtLeast(2f)),
                                cornerRadius = CornerRadius(4f, 4f)
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        StatusPill("Received", JicEmerald)
                        StatusPill("Transmitted", JicCyan)
                    }
                }
            }
        }

        item {
            JicCard {
                Text("Max Data Allowance", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0L to "Unlimited", 250L to "250 MB", 500L to "500 MB", 2048L to "2 GB").forEach { (mb, label) ->
                        FilterChip(
                            selected = state.settings.maxDataLimitMb == mb,
                            onClick = { onUpdateMaxDataMb(mb) },
                            label = { Text(label) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text("Max Session Duration", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "No limit", 30 to "30 min", 60 to "1 hr", 180 to "3 hr").forEach { (mins, label) ->
                        FilterChip(
                            selected = state.settings.maxDurationMinutes == mins,
                            onClick = { onUpdateMaxDurationMin(mins) },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
fun ConnectionHistoryScreen(
    state: JicUiState,
    onRefresh: () -> Unit,
    onBack: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(modifier = Modifier.height(4.dp)) }
        item {
            JicTopHeader(
                title = "Connection History",
                subtitle = "Completed & past remote tunnel sessions",
                onBack = onBack,
                trailing = {
                    OutlinedButton(onClick = onRefresh, modifier = Modifier.height(48.dp)) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh history", modifier = Modifier.size(18.dp))
                    }
                }
            )
        }

        if (state.history.isEmpty()) {
            item {
                EmptyStatePanel(
                    icon = Icons.Filled.History,
                    title = "No session history yet",
                    description = "Every completed sharing or receiving session is saved here with real byte totals and duration."
                )
            }
        } else {
            items(state.history, key = { it.id }) { item ->
                JicCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.peerDeviceName, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${item.role.replaceFirstChar { it.uppercase() }} • ${item.peerDeviceCode}",
                                style = MaterialTheme.typography.labelMedium,
                                color = JicCyan
                            )
                            Text(
                                "${JicFormatUtils.formatTimestamp(item.startedAtMs)} • ${JicFormatUtils.formatDuration(item.durationSeconds)} • ${item.transportMode}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                JicFormatUtils.formatBytes(item.bytesReceived + item.bytesSent),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = JicEmerald
                            )
                            Text(
                                item.status.replaceFirstChar { it.uppercase() },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
fun SettingsScreen(
    state: JicUiState,
    onSaveServerConfig: (String, String, String, Int) -> Unit,
    onCheckBackend: () -> Unit,
    onSetTheme: (ThemeMode) -> Unit,
    onToggleNotifications: (Boolean) -> Unit,
    onToggleAutoReconnect: (Boolean) -> Unit,
    onToggleTrustedAutoApprove: (Boolean) -> Unit,
    onSelectDnsPreset: (DnsPreset) -> Unit,
    onToggleLowLatencyMode: (Boolean) -> Unit,
    onRunLatencyTest: () -> Unit,
    onUseFastestDns: () -> Unit,
    onOpenDevices: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenAuth: () -> Unit,
    onLogout: () -> Unit
) {
    val context = LocalContext.current
    var apiUrl by remember(state.settings.apiBaseUrl) { mutableStateOf(state.settings.apiBaseUrl) }
    var wsUrl by remember(state.settings.wsBaseUrl) { mutableStateOf(state.settings.wsBaseUrl) }
    var stunHost by remember(state.settings.stunHost) { mutableStateOf(state.settings.stunHost) }
    var stunPort by remember(state.settings.stunPort) { mutableStateOf(state.settings.stunPort.toString()) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { Spacer(modifier = Modifier.height(4.dp)) }
        item {
            JicTopHeader(
                title = "Settings",
                subtitle = "Server endpoints, security, appearance & preferences"
            )
        }

        // Backend Infrastructure Config
        item {
            JicCard(highlighted = !state.isBackendConfigured) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Dns, contentDescription = null, tint = JicCyan)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Backend & Relay Server", style = MaterialTheme.typography.titleLarge)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    state.backendCheckMessage ?: "Point JIC to your deployed HTTPS backend API and WebSocket relay.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = when (state.backendOnline) {
                        true -> JicEmerald
                        false -> JicAmber
                        null -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = apiUrl,
                    onValueChange = { apiUrl = it },
                    label = { Text("API Base URL (e.g. https://jic.example.com)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("settings_api_url_input")
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = wsUrl,
                    onValueChange = { wsUrl = it },
                    label = { Text("WebSocket URL (optional, auto-derived)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = stunHost,
                        onValueChange = { stunHost = it },
                        label = { Text("STUN Host") },
                        singleLine = true,
                        modifier = Modifier.weight(1.7f)
                    )
                    OutlinedTextField(
                        value = stunPort,
                        onValueChange = { stunPort = it.filter { ch -> ch.isDigit() }.take(5) },
                        label = { Text("Port") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            onSaveServerConfig(apiUrl, wsUrl, stunHost, stunPort.toIntOrNull() ?: 19302)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(48.dp).testTag("settings_save_server_button")
                    ) {
                        Text("Save & Test")
                    }
                    OutlinedButton(
                        onClick = onCheckBackend,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.height(48.dp)
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = "Ping backend", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        // Performance & DNS Optimizer (real latency & tunnel tuning — no fake multipliers)
        item {
            JicCard(highlighted = state.settings.lowLatencyMode) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Speed, contentDescription = null, tint = JicEmerald)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.optimizer_title), style = MaterialTheme.typography.titleLarge)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    stringResource(R.string.optimizer_honest_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(stringResource(R.string.optimizer_dns_label), style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DnsPreset.entries.forEach { preset ->
                        FilterChip(
                            selected = state.settings.dnsPreset == preset,
                            onClick = { onSelectDnsPreset(preset) },
                            label = { Text(preset.label) },
                            modifier = Modifier.testTag("dns_preset_${preset.name.lowercase()}")
                        )
                    }
                }
                Text(
                    "Active DNS: ${state.settings.dnsPreset.primaryIp} / ${state.settings.dnsPreset.secondaryIp}",
                    style = MaterialTheme.typography.labelSmall,
                    color = JicCyan
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                SettingToggleRow(
                    title = stringResource(R.string.optimizer_low_latency_title),
                    subtitle = stringResource(R.string.optimizer_low_latency_desc),
                    checked = state.settings.lowLatencyMode,
                    onChange = onToggleLowLatencyMode
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onRunLatencyTest,
                        enabled = !state.latencyTesting,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(48.dp).testTag("settings_test_latency_button")
                    ) {
                        if (state.latencyTesting) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.optimizer_testing))
                        } else {
                            Text(stringResource(R.string.optimizer_test_ping))
                        }
                    }
                    if (state.latencyResults.any { it.preset != null && it.latencyMs != null }) {
                        OutlinedButton(
                            onClick = onUseFastestDns,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.height(48.dp).testTag("settings_use_fastest_dns_button")
                        ) {
                            Text(stringResource(R.string.optimizer_use_fastest))
                        }
                    }
                }
                if (state.latencyResults.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    val fastestMs = state.latencyResults
                        .filter { it.preset != null && it.latencyMs != null }
                        .minOfOrNull { it.latencyMs ?: Long.MAX_VALUE }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        state.latencyResults.forEach { res ->
                            val isFastest = res.preset != null && res.latencyMs != null && res.latencyMs == fastestMs
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${res.label} (${res.host})",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (isFastest) JicEmerald else MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    res.latencyMs?.let { "${it} ms" } ?: "Unreachable",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = when {
                                        res.latencyMs == null -> JicCrimson
                                        isFastest -> JicEmerald
                                        res.latencyMs < 120L -> JicCyan
                                        else -> JicAmber
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Theme Picker
        item {
            JicCard {
                Text("Appearance", style = MaterialTheme.typography.titleLarge)
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.settings.themeMode == mode,
                            onClick = { onSetTheme(mode) },
                            label = { Text(mode.label) }
                        )
                    }
                }
            }
        }

        // Reliability & Security Toggles
        item {
            JicCard {
                Text("Connection & Security", style = MaterialTheme.typography.titleLarge)
                Spacer(modifier = Modifier.height(8.dp))
                SettingToggleRow(
                    title = "Notifications",
                    subtitle = "Incoming requests & active tunnel alerts",
                    checked = state.settings.notificationsEnabled,
                    onChange = onToggleNotifications
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                SettingToggleRow(
                    title = "Auto-reconnect",
                    subtitle = "Attempt recovery on Wi-Fi / mobile switches",
                    checked = state.settings.autoReconnect,
                    onChange = onToggleAutoReconnect
                )
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                SettingToggleRow(
                    title = "Trusted-device auto-approve",
                    subtitle = "Off by default. Skip prompts only for devices you explicitly marked Trusted.",
                    checked = state.settings.allowTrustedAutoApprove,
                    onChange = onToggleTrustedAutoApprove
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { JicFormatUtils.openBatteryOptimizationSettings(context) },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Filled.BatterySaver, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Battery Optimization Settings")
                }
            }
        }

        // Cryptographic Identity & Account
        item {
            JicCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Security, contentDescription = null, tint = JicEmerald)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Device Identity & Account", style = MaterialTheme.typography.titleLarge)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "ECDH P-256 Fingerprint",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(state.keyFingerprint, style = MaterialTheme.typography.labelMedium, color = JicCyan)
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onOpenDevices, modifier = Modifier.weight(1f).height(48.dp)) {
                        Text("Devices")
                    }
                    OutlinedButton(onClick = onOpenHistory, modifier = Modifier.weight(1f).height(48.dp)) {
                        Text("History")
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                if (state.isAuthenticated) {
                    OutlinedButton(
                        onClick = onLogout,
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, modifier = Modifier.size(18.dp), tint = JicCrimson)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Sign Out (${state.user?.email})", color = JicCrimson)
                    }
                } else {
                    Button(
                        onClick = onOpenAuth,
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Text("Sign In / Register")
                    }
                }
            }
        }

        // Honest Architecture & About JIC
        item {
            JicCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Info, contentDescription = null, tint = JicBlue)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("About Jimskay Internet Connection", style = MaterialTheme.typography.titleMedium)
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Version 1.0.0 • Android API 24+ (ARM64 & ARMv7 compatible)\n\n" +
                        "Architecture: Receiver runs Android VPNService with a userspace IPv4 TCP/UDP stack and protected relay socket. " +
                        "Provider runs a userspace gateway service forwarding TCP/UDP streams over its upstream network without requiring root. " +
                        "End-to-end internet sharing requires deploying the included JIC Node.js backend, PostgreSQL, Redis, and relay server.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
