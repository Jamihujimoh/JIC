package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.JicUiState
import com.example.models.ConnectionRequestItem
import com.example.ui.components.BackendSetupNoticeBanner
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.JicCard
import com.example.ui.components.JicTopHeader
import com.example.ui.components.PrivacyDisclosureCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.JicCrimson
import com.example.ui.theme.JicCyan
import com.example.ui.theme.JicEmerald
import com.example.utils.JicFormatUtils

@Composable
fun ShareInternetScreen(
    state: JicUiState,
    onStartSharing: () -> Unit,
    onStopSharing: () -> Unit,
    onApproveRequest: (ConnectionRequestItem) -> Unit,
    onRejectRequest: (ConnectionRequestItem) -> Unit,
    onDisconnectSession: (String) -> Unit,
    onUpdateDataLimitMb: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAuth: () -> Unit
) {
    val context = LocalContext.current
    val deviceCode = state.myDevice?.deviceCode.orEmpty()
    val qrBitmap = remember(deviceCode) {
        if (deviceCode.isNotBlank()) {
            JicFormatUtils.generateQrBitmap(JicFormatUtils.buildQrPayload(deviceCode), 480)
        } else null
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
                title = "Share My Internet",
                subtitle = "Mode A • Turn this phone into a remote gateway",
                trailing = {
                    StatusPill(
                        label = if (state.isSharingActive) "Sharing" else "Standby",
                        tone = if (state.isSharingActive) JicEmerald else Color(0xFF8CA0BF),
                        pulsing = state.isSharingActive
                    )
                }
            )
        }

        if (!state.isBackendConfigured) {
            item { BackendSetupNoticeBanner(onConfigure = onOpenSettings) }
        } else if (!state.isAuthenticated) {
            item {
                JicCard(highlighted = true) {
                    Text("Sign in required for a live ID", style = MaterialTheme.typography.titleLarge)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "Register this phone with your JIC backend so remote devices can discover it securely.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(onClick = onOpenAuth, shape = RoundedCornerShape(12.dp)) {
                        Text("Sign In / Register")
                    }
                }
            }
        }

        // Device ID & QR Card
        item {
            JicCard(highlighted = state.isSharingActive) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "YOUR UNIQUE DEVICE ID",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (deviceCode.isNotBlank()) deviceCode else "Awaiting registration",
                        style = MaterialTheme.typography.displaySmall.copy(
                            color = if (deviceCode.isNotBlank()) JicCyan else MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Key Fingerprint: ${state.keyFingerprint}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Spacer(modifier = Modifier.height(16.dp))

                    Surface(
                        modifier = Modifier.size(196.dp),
                        shape = RoundedCornerShape(20.dp),
                        color = if (qrBitmap != null) Color.White else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(12.dp)) {
                            if (qrBitmap != null) {
                                Image(
                                    bitmap = qrBitmap.asImageBitmap(),
                                    contentDescription = "Connection QR code for $deviceCode",
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(
                                        Icons.Filled.QrCode2,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(56.dp)
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        "QR appears after backend registration",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (deviceCode.isNotBlank()) {
                                    JicFormatUtils.copyToClipboard(context, "JIC Device ID", deviceCode)
                                }
                            },
                            enabled = deviceCode.isNotBlank(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("share_copy_id_button")
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Copy ID")
                        }
                        OutlinedButton(
                            onClick = {
                                if (deviceCode.isNotBlank()) {
                                    JicFormatUtils.shareText(
                                        context,
                                        "Jimskay Internet Connection ID",
                                        "Connect to my phone on Jimskay Internet Connection using ID: $deviceCode"
                                    )
                                }
                            },
                            enabled = deviceCode.isNotBlank(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("share_send_id_button")
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Share ID")
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Button(
                        onClick = if (state.isSharingActive) onStopSharing else onStartSharing,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.isSharingActive) JicCrimson else JicEmerald,
                            contentColor = if (state.isSharingActive) Color.White else Color(0xFF041410)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("share_toggle_button")
                    ) {
                        Icon(Icons.Filled.PowerSettingsNew, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (state.isSharingActive) "Stop Sharing" else "Start Sharing Internet")
                    }
                }
            }
        }

        // Optional Data Allowance
        item {
            JicCard {
                Text("Session Data Allowance", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    "Automatically close the gateway if a connected device hits this cap.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0L to "Unlimited", 250L to "250 MB", 500L to "500 MB", 1024L to "1 GB").forEach { (mb, label) ->
                        FilterChip(
                            selected = state.settings.maxDataLimitMb == mb,
                            onClick = { onUpdateDataLimitMb(mb) },
                            label = { Text(label) }
                        )
                    }
                }
            }
        }

        // Incoming Connection Requests
        item {
            Text(
                text = "Incoming Requests (${state.incomingRequests.size})",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        if (state.incomingRequests.isEmpty()) {
            item {
                JicCard {
                    Text(
                        text = if (state.isSharingActive) "Waiting for incoming requests..." else "Start sharing to receive requests",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Every device must be explicitly approved here before tunnel credentials are issued.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(state.incomingRequests, key = { it.id }) { req ->
                JicCard(highlighted = true) {
                    Text(req.receiverDeviceName, style = MaterialTheme.typography.titleLarge)
                    Text(
                        "ID: ${req.receiverDeviceCode.ifBlank { req.receiverDeviceId }}",
                        style = MaterialTheme.typography.labelMedium,
                        color = JicCyan
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { onApproveRequest(req) },
                            colors = ButtonDefaults.buttonColors(containerColor = JicEmerald, contentColor = Color(0xFF041410)),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("approve_request_${req.id}")
                        ) {
                            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Approve")
                        }
                        OutlinedButton(
                            onClick = { onRejectRequest(req) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("reject_request_${req.id}")
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Reject")
                        }
                    }
                }
            }
        }

        // Connected Devices
        item {
            Text(
                text = "Connected Devices (${state.activeSessions.size})",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        if (state.activeSessions.isEmpty()) {
            item {
                EmptyStatePanel(
                    icon = Icons.Filled.Devices,
                    title = "No active receivers",
                    description = "Approved phones using your gateway will appear here with measured traffic usage."
                )
            }
        } else {
            items(state.activeSessions, key = { it.id }) { session ->
                JicCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(session.receiverDeviceName, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${session.receiverDeviceCode} • ${JicFormatUtils.formatBytes(session.bytesReceived + session.bytesSent)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        OutlinedButton(
                            onClick = { onDisconnectSession(session.id) },
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("Disconnect", color = JicCrimson)
                        }
                    }
                }
            }
        }

        item { PrivacyDisclosureCard() }
        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}
