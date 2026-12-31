package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import com.example.JicUiState
import com.example.models.ConnectionState
import com.example.ui.components.BackendSetupNoticeBanner
import com.example.ui.components.JicCard
import com.example.ui.components.JicTopHeader
import com.example.ui.components.PrivacyDisclosureCard
import com.example.ui.components.StatusPill
import com.example.ui.components.connectionStateColor
import com.example.ui.theme.JicCrimson
import com.example.ui.theme.JicCyan
import com.example.ui.theme.JicEmerald
import com.example.utils.JicFormatUtils
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors

@Composable
fun ConnectInternetScreen(
    state: JicUiState,
    onInputChange: (String) -> Unit,
    onFindProvider: (String) -> Unit,
    onRequestConnection: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAuth: () -> Unit,
    onOpenConnected: () -> Unit
) {
    val context = LocalContext.current
    var showQrScanner by remember { mutableStateOf(false) }
    var scanError by remember { mutableStateOf<String?>(null) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            scanError = null
            showQrScanner = true
        } else {
            scanError = "Camera permission denied. You can still enter the ID manually or import a QR image."
        }
    }

    // Zero-permission Photo Picker for importing QR code screenshots
    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }?.let { bitmap ->
                    val decoded = JicFormatUtils.decodeQrFromBitmap(bitmap)
                    val parsed = decoded?.let { JicFormatUtils.parseQrPayload(it) }
                    if (!parsed.isNullOrBlank()) {
                        scanError = null
                        onInputChange(parsed)
                        onFindProvider(parsed)
                    } else {
                        scanError = "No valid JIC QR code found in selected image."
                    }
                }
            }.onFailure {
                scanError = "Could not read selected image."
            }
        }
    }

    if (showQrScanner) {
        QrCameraScannerDialog(
            onDismiss = { showQrScanner = false },
            onQrDetected = { raw ->
                val parsed = JicFormatUtils.parseQrPayload(raw)
                if (!parsed.isNullOrBlank()) {
                    showQrScanner = false
                    onInputChange(parsed)
                    onFindProvider(parsed)
                }
            }
        )
    }

    val progressSteps = listOf(
        "Find provider" to (state.foundProvider != null || state.connectionState.ordinal >= ConnectionState.PROVIDER_FOUND.ordinal),
        "Send request" to (state.pendingRequestId != null || state.connectionState.ordinal >= ConnectionState.REQUEST_PENDING.ordinal),
        "Provider approval" to (state.connectionState == ConnectionState.REQUEST_APPROVED || state.connectionState == ConnectionState.ESTABLISHING_TUNNEL || state.connectionState == ConnectionState.CONNECTING || state.connectionState == ConnectionState.CONNECTED || state.connectionState == ConnectionState.RELAY_ACTIVE),
        "Encrypted tunnel & VPN" to (state.connectionState == ConnectionState.CONNECTED || state.connectionState == ConnectionState.RELAY_ACTIVE)
    )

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
                title = "Connect to Internet",
                subtitle = "Mode B • Route this phone through a provider",
                trailing = {
                    StatusPill(
                        label = state.connectionState.label,
                        tone = connectionStateColor(state.connectionState),
                        pulsing = state.connectionState == ConnectionState.SEARCHING_PROVIDER ||
                            state.connectionState == ConnectionState.REQUEST_PENDING ||
                            state.connectionState == ConnectionState.CONNECTING
                    )
                }
            )
        }

        if (!state.isBackendConfigured) {
            item { BackendSetupNoticeBanner(onConfigure = onOpenSettings) }
        } else if (!state.isAuthenticated) {
            item {
                JicCard(highlighted = true) {
                    Text("Sign in to request access", style = MaterialTheme.typography.titleLarge)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        "Providers verify your authenticated device identity before approving internet sharing.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(onClick = onOpenAuth, shape = RoundedCornerShape(12.dp)) {
                        Text("Sign In / Register")
                    }
                }
            }
        }

        // Provider ID Input Card
        item {
            JicCard {
                Text("Enter Provider Connection ID", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = state.providerSearchInput,
                    onValueChange = onInputChange,
                    label = { Text("JIC-ABCD-1234") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("connect_provider_id_input")
                )
                Spacer(modifier = Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.CAMERA
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) showQrScanner = true
                            else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("connect_scan_qr_button")
                    ) {
                        Icon(Icons.Filled.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Scan QR")
                    }
                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("connect_import_qr_button")
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Import QR")
                    }
                }

                if (!scanError.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(scanError!!, style = MaterialTheme.typography.bodyMedium, color = JicCrimson)
                }

                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = { onFindProvider(state.providerSearchInput) },
                    enabled = !state.providerLookupBusy,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("connect_find_provider_button")
                ) {
                    if (state.providerLookupBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    } else {
                        Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text("Find Provider")
                }
            }
        }

        // Error Banner
        if (!state.errorBanner.isNullOrBlank()) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = JicCrimson.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, JicCrimson.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = JicCrimson)
                        Text(
                            state.errorBanner,
                            style = MaterialTheme.typography.bodyMedium,
                            color = JicCrimson
                        )
                    }
                }
            }
        }

        // Found Provider Card
        state.foundProvider?.let { provider ->
            item {
                JicCard(highlighted = true) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(provider.deviceName, style = MaterialTheme.typography.titleLarge)
                            Text(
                                "ID: ${provider.deviceCode}",
                                style = MaterialTheme.typography.labelMedium,
                                color = JicCyan
                            )
                            Text(
                                "Fingerprint: ${provider.keyFingerprint.ifBlank { "Verified by server" }}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(
                            label = if (provider.isSharing) "Ready" else "Unavailable",
                            tone = if (provider.isSharing) JicEmerald else JicCrimson
                        )
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Button(
                        onClick = onRequestConnection,
                        enabled = provider.isSharing && state.pendingRequestId == null,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("connect_request_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            if (state.pendingRequestId != null) "Waiting for Provider Approval..."
                            else "Request Connection"
                        )
                    }
                }
            }
        }

        // Connection Progress Timeline
        item {
            JicCard {
                Text("Tunnel Activation Status", style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(12.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    progressSteps.forEach { (label, completed) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                modifier = Modifier.size(22.dp),
                                shape = CircleShape,
                                color = if (completed) JicEmerald.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceContainerLow
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (completed) {
                                        Icon(
                                            Icons.Filled.CheckCircle,
                                            contentDescription = null,
                                            tint = JicEmerald,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    } else {
                                        Icon(
                                            Icons.Filled.VpnKey,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (completed) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (state.connectionState == ConnectionState.CONNECTED || state.connectionState == ConnectionState.RELAY_ACTIVE) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Button(
                        onClick = onOpenConnected,
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Text("Open Live Tunnel View")
                    }
                }
            }
        }

        item { PrivacyDisclosureCard() }
        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun QrCameraScannerDialog(
    onDismiss: () -> Unit,
    onQrDetected: (String) -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val reader = remember { MultiFormatReader() }

    DisposableEffect(Unit) {
        onDispose { executor.shutdown() }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Scan Provider QR", style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Close scanner")
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .background(Color.Black, RoundedCornerShape(16.dp))
                ) {
                    AndroidView(
                        factory = { ctx ->
                            val previewView = PreviewView(ctx)
                            val future = ProcessCameraProvider.getInstance(ctx)
                            future.addListener({
                                val provider = future.get()
                                val preview = Preview.Builder().build().also {
                                    it.setSurfaceProvider(previewView.surfaceProvider)
                                }
                                val analysis = ImageAnalysis.Builder()
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .build()
                                    .also { ia ->
                                        ia.setAnalyzer(executor) { image ->
                                            try {
                                                val plane = image.planes[0]
                                                val bytes = ByteArray(plane.buffer.remaining())
                                                plane.buffer.get(bytes)
                                                val source = PlanarYUVLuminanceSource(
                                                    bytes,
                                                    image.width,
                                                    image.height,
                                                    0,
                                                    0,
                                                    image.width,
                                                    image.height,
                                                    false
                                                )
                                                val bitmap = BinaryBitmap(HybridBinarizer(source))
                                                val result = reader.decodeWithState(bitmap)
                                                if (!result.text.isNullOrBlank()) {
                                                    previewView.post { onQrDetected(result.text) }
                                                }
                                            } catch (_: Exception) {
                                                // No QR in this frame
                                            } finally {
                                                reader.reset()
                                                image.close()
                                            }
                                        }
                                    }
                                runCatching {
                                    provider.unbindAll()
                                    provider.bindToLifecycle(
                                        lifecycleOwner,
                                        CameraSelector.DEFAULT_BACK_CAMERA,
                                        preview,
                                        analysis
                                    )
                                }
                            }, ContextCompat.getMainExecutor(ctx))
                            previewView
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    "Point your camera at the QR code shown on Phone A's Share My Internet screen.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
