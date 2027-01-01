package com.example

import android.app.Application
import android.content.Intent
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.database.KnownDeviceEntity
import com.example.database.SessionHistoryEntity
import com.example.database.TrafficSampleEntity
import com.example.models.ActiveSessionInfo
import com.example.models.AppSettings
import com.example.models.ConnectionRequestItem
import com.example.models.ConnectionState
import com.example.models.DeviceInfo
import com.example.models.DnsPreset
import com.example.models.NetworkSnapshot
import com.example.models.OperatingMode
import com.example.models.ThemeMode
import com.example.models.TrafficSnapshot
import com.example.models.TransportPath
import com.example.models.TunnelInfo
import com.example.models.UserProfile
import com.example.networking.ApproveConnectionPayload
import com.example.networking.AuthLoginRequest
import com.example.networking.AuthRegisterRequest
import com.example.networking.ConnectionRequestPayload
import com.example.networking.DeviceRegisterRequest
import com.example.networking.DeviceSharingRequest
import com.example.networking.ForgotPasswordRequest
import com.example.networking.JicApiFactory
import com.example.networking.JicApiService
import com.example.networking.JicSignalingClient
import com.example.networking.LatencyResult
import com.example.networking.NetworkOptimizer
import com.example.networking.SignalingEvent
import com.example.networking.StunDiscoveryClient
import com.example.security.InputValidators
import com.example.security.TunnelCrypto
import com.example.services.JicRuntimeState
import com.example.services.ProviderGatewayService
import com.example.utils.JicFormatUtils
import com.example.utils.JicNotifications
import com.example.vpn.JicVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.security.SecureRandom

data class JicUiState(
    val initialized: Boolean = false,
    val settings: AppSettings = AppSettings(),
    val user: UserProfile? = null,
    val isAuthenticated: Boolean = false,
    val authBusy: Boolean = false,
    val authError: String? = null,
    val backendOnline: Boolean? = null,
    val backendCheckMessage: String? = null,
    val myDevice: DeviceInfo? = null,
    val keyFingerprint: String = "",
    val operatingMode: OperatingMode = OperatingMode.IDLE,
    val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
    val transportPath: TransportPath = TransportPath.NONE,
    val network: NetworkSnapshot = NetworkSnapshot(),
    val traffic: TrafficSnapshot = TrafficSnapshot(),
    val isSharingActive: Boolean = false,
    val incomingRequests: List<ConnectionRequestItem> = emptyList(),
    val activeSessions: List<ActiveSessionInfo> = emptyList(),
    val foundProvider: DeviceInfo? = null,
    val providerSearchInput: String = "",
    val providerLookupBusy: Boolean = false,
    val pendingRequestId: String? = null,
    val activeTunnel: TunnelInfo? = null,
    val connectedPeerName: String = "",
    val connectedPeerCode: String = "",
    val statusBanner: String? = null,
    val errorBanner: String? = null,
    val pendingVpnConsent: Boolean = false,
    val history: List<SessionHistoryEntity> = emptyList(),
    val knownDevices: List<KnownDeviceEntity> = emptyList(),
    val recentTrafficSamples: List<TrafficSampleEntity> = emptyList(),
    val totalRxBytes: Long = 0L,
    val totalTxBytes: Long = 0L,
    val latencyTesting: Boolean = false,
    val latencyResults: List<LatencyResult> = emptyList()
) {
    val isBackendConfigured: Boolean
        get() = settings.apiBaseUrl.isNotBlank()
}

sealed class JicUiEvent {
    data class Toast(val message: String) : JicUiEvent()
    data class RequestVpnPermission(val startIntent: Intent) : JicUiEvent()
    data object NavigateToConnected : JicUiEvent()
    data object NavigateToDashboard : JicUiEvent()
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as JicApplication).container
    private val creds = container.credentialStore
    private val settingsStore = container.settingsStore
    private val localRepo = container.localRepository
    private val networkMonitor = container.networkMonitor

    private val _uiState = MutableStateFlow(JicUiState())
    val uiState: StateFlow<JicUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<JicUiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<JicUiEvent> = _events.asSharedFlow()

    private val okHttpClient = JicApiFactory.createOkHttpClient(
        tokenProvider = { creds.authToken },
        timeoutSeconds = 20L
    )
    private var apiService: JicApiService? = null
    private val signalingClient = JicSignalingClient(okHttpClient, ::handleSignalingEvent)
    private var heartbeatJob: Job? = null
    private var pendingVpnIntent: Intent? = null
    private var lastSampleRx = 0L
    private var lastSampleTx = 0L
    private val random = SecureRandom()

    val settingsFlow = settingsStore.settingsFlow.stateIn(
        viewModelScope,
        SharingStarted.Eagerly,
        AppSettings()
    )

    init {
        ensureDeviceIdentityKeys()
        observeLocalData()
        observeServices()
        networkMonitor.start { snap ->
            _uiState.update { it.copy(network = snap) }
            if (snap.hasInternet && _uiState.value.isAuthenticated) {
                refreshBackendHealth()
            }
        }
        viewModelScope.launch {
            settingsStore.settingsFlow.collect { loaded ->
                apiService = JicApiFactory.createService(loaded.apiBaseUrl, okHttpClient)
                _uiState.update {
                    it.copy(
                        settings = loaded,
                        initialized = true
                    )
                }
                if (loaded.apiBaseUrl.isNotBlank() && _uiState.value.backendOnline == null) {
                    refreshBackendHealth()
                }
            }
        }
        restoreLocalSession()
        runStunDiscovery()
    }

    private fun ensureDeviceIdentityKeys() {
        var pub = creds.devicePublicKeyBase64
        var priv = creds.devicePrivateKeyBase64
        if (pub.isNullOrBlank() || priv.isNullOrBlank()) {
            runCatching {
                val kp = TunnelCrypto.generateEcdhKeyPair()
                pub = TunnelCrypto.encodePublicKey(kp.public)
                priv = android.util.Base64.encodeToString(kp.private.encoded, android.util.Base64.NO_WRAP)
                creds.devicePublicKeyBase64 = pub
                creds.devicePrivateKeyBase64 = priv
            }
        }
        val safePub = pub.orEmpty()
        val fp = if (safePub.isNotBlank()) {
            runCatching { TunnelCrypto.publicKeyFingerprint(safePub) }.getOrDefault("Unavailable")
        } else {
            "Unavailable"
        }
        val manufacturer = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
        val model = Build.MODEL.orEmpty()
        val localDevice = DeviceInfo(
            id = creds.deviceId.orEmpty(),
            deviceCode = creds.deviceCode.orEmpty(),
            deviceName = "$manufacturer $model".trim().ifBlank { "Android Device" },
            model = model,
            publicKey = safePub,
            keyFingerprint = fp,
            isOnline = false,
            isSharing = false
        )
        _uiState.update { it.copy(keyFingerprint = fp, myDevice = localDevice) }
    }

    private fun restoreLocalSession() {
        val token = creds.authToken
        val uid = creds.userId
        val email = creds.userEmail
        val name = creds.userName
        if (!token.isNullOrBlank() && !uid.isNullOrBlank() && !email.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    isAuthenticated = true,
                    user = UserProfile(id = uid, email = email, displayName = name ?: email)
                )
            }
        }
    }

    private fun observeLocalData() {
        viewModelScope.launch {
            localRepo.historyFlow.collect { list ->
                _uiState.update { it.copy(history = list) }
            }
        }
        viewModelScope.launch {
            localRepo.knownDevicesFlow.collect { list ->
                _uiState.update { it.copy(knownDevices = list) }
            }
        }
        viewModelScope.launch {
            localRepo.recentTrafficFlow.collect { list ->
                _uiState.update { it.copy(recentTrafficSamples = list) }
            }
        }
        viewModelScope.launch {
            localRepo.totalRxFlow.collect { rx ->
                _uiState.update { it.copy(totalRxBytes = rx) }
            }
        }
        viewModelScope.launch {
            localRepo.totalTxFlow.collect { tx ->
                _uiState.update { it.copy(totalTxBytes = tx) }
            }
        }
    }

    private fun observeServices() {
        viewModelScope.launch {
            JicRuntimeState.vpnState.collect { st ->
                _uiState.update { cur ->
                    val mode = when (st) {
                        ConnectionState.CONNECTED,
                        ConnectionState.RELAY_ACTIVE,
                        ConnectionState.CONNECTING,
                        ConnectionState.ESTABLISHING_TUNNEL -> OperatingMode.RECEIVER
                        else -> if (cur.isSharingActive) OperatingMode.PROVIDER else OperatingMode.IDLE
                    }
                    cur.copy(connectionState = st, operatingMode = mode)
                }
            }
        }
        viewModelScope.launch {
            JicRuntimeState.gatewayRunning.collect { running ->
                _uiState.update { cur ->
                    cur.copy(
                        isSharingActive = if (running) true else cur.isSharingActive,
                        operatingMode = when {
                            running -> OperatingMode.PROVIDER
                            cur.connectionState == ConnectionState.CONNECTED ||
                                cur.connectionState == ConnectionState.RELAY_ACTIVE -> OperatingMode.RECEIVER
                            else -> OperatingMode.IDLE
                        }
                    )
                }
            }
        }
        viewModelScope.launch {
            JicRuntimeState.transportPath.collect { path ->
                _uiState.update { it.copy(transportPath = path) }
            }
        }
        viewModelScope.launch {
            JicRuntimeState.statusMessage.collect { msg ->
                if (!msg.isNullOrBlank()) {
                    _uiState.update { it.copy(statusBanner = msg) }
                }
            }
        }
        viewModelScope.launch {
            JicRuntimeState.traffic.collect { snap ->
                _uiState.update { it.copy(traffic = snap) }
                val activeId = JicRuntimeState.activeSessionId.value
                val rxDelta = (snap.sessionBytesRx - lastSampleRx).coerceAtLeast(0L)
                val txDelta = (snap.sessionBytesTx - lastSampleTx).coerceAtLeast(0L)
                if (!activeId.isNullOrBlank() && (rxDelta > 0L || txDelta > 0L)) {
                    lastSampleRx = snap.sessionBytesRx
                    lastSampleTx = snap.sessionBytesTx
                    localRepo.recordTrafficSample(activeId, rxDelta, txDelta)
                    signalingClient.sendTrafficUpdate(activeId, snap.sessionBytesRx, snap.sessionBytesTx)
                }
            }
        }
    }

    fun runStunDiscovery() {
        viewModelScope.launch(Dispatchers.IO) {
            val s = _uiState.value.settings
            val res = StunDiscoveryClient.discover(s.stunHost, s.stunPort)
            networkMonitor.updateStunResult(res.endpointLabel, res.natNote)
            _uiState.update { it.copy(network = networkMonitor.networkState.value) }
        }
    }

    fun refreshBackendHealth() {
        val api = apiService
        if (api == null) {
            _uiState.update {
                it.copy(
                    backendOnline = false,
                    backendCheckMessage = "No backend URL configured"
                )
            }
            return
        }
        viewModelScope.launch {
            runCatching { api.health() }
                .onSuccess { resp ->
                    if (resp.isSuccessful) {
                        _uiState.update {
                            it.copy(
                                backendOnline = true,
                                backendCheckMessage = "Connected to JIC backend v${resp.body()?.version ?: "1.0"}"
                            )
                        }
                        if (_uiState.value.isAuthenticated) {
                            syncDeviceAndSignaling()
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                backendOnline = false,
                                backendCheckMessage = "Backend returned HTTP ${resp.code()}"
                            )
                        }
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            backendOnline = false,
                            backendCheckMessage = err.message ?: "Unable to reach backend server"
                        )
                    }
                }
        }
    }

    fun saveBackendConfig(apiBaseUrl: String, wsBaseUrl: String, stunHost: String, stunPort: Int) {
        val trimmedApi = apiBaseUrl.trim().trimEnd('/')
        if (!InputValidators.isValidBackendUrl(trimmedApi)) {
            _events.tryEmit(JicUiEvent.Toast("Use https:// for production servers (http allowed only for localhost/10.0.2.2)"))
            return
        }
        val derivedWs = wsBaseUrl.trim().ifBlank { JicFormatUtils.deriveWsUrlFromApi(trimmedApi) }
        viewModelScope.launch {
            settingsStore.update {
                it.copy(
                    apiBaseUrl = trimmedApi,
                    wsBaseUrl = derivedWs,
                    stunHost = stunHost.trim().ifBlank { "stun.l.google.com" },
                    stunPort = stunPort.coerceIn(1, 65535)
                )
            }
            _events.emit(JicUiEvent.Toast("Server configuration saved"))
            refreshBackendHealth()
            runStunDiscovery()
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { settingsStore.update(transform) }
    }

    fun setThemeMode(mode: ThemeMode) = updateSettings { it.copy(themeMode = mode) }
    fun setDnsPreset(preset: DnsPreset) = updateSettings { it.copy(dnsPreset = preset) }
    fun completeOnboarding() = updateSettings { it.copy(onboardingCompleted = true) }

    fun runLatencyTest() {
        if (_uiState.value.latencyTesting) return
        viewModelScope.launch {
            _uiState.update { it.copy(latencyTesting = true) }
            val results = NetworkOptimizer.measureAll(_uiState.value.settings.apiBaseUrl)
            _uiState.update { it.copy(latencyTesting = false, latencyResults = results) }
        }
    }

    fun selectFastestDns() {
        val fastest = _uiState.value.latencyResults
            .filter { it.preset != null && it.latencyMs != null }
            .minByOrNull { it.latencyMs!! }
            ?.preset
        if (fastest != null) {
            setDnsPreset(fastest)
            _events.tryEmit(JicUiEvent.Toast("Switched VPN DNS to ${fastest.label} (${fastest.primaryIp})"))
        } else {
            _events.tryEmit(JicUiEvent.Toast("Run the latency test first to find the fastest DNS"))
        }
    }

    fun clearBanners() {
        _uiState.update { it.copy(errorBanner = null, statusBanner = null, authError = null) }
    }

    // ---- AUTHENTICATION ----

    fun login(email: String, password: String) {
        val api = apiService
        if (api == null) {
            _uiState.update { it.copy(authError = "Configure your JIC backend server URL in Settings first.") }
            return
        }
        if (!InputValidators.isValidEmail(email)) {
            _uiState.update { it.copy(authError = "Enter a valid email address.") }
            return
        }
        if (!InputValidators.isValidPassword(password)) {
            _uiState.update { it.copy(authError = "Password must be at least 8 characters.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(authBusy = true, authError = null) }
            runCatching { api.login(AuthLoginRequest(email.trim(), password)) }
                .onSuccess { resp ->
                    val body = resp.body()
                    if (resp.isSuccessful && body != null) {
                        persistAuth(body.token, body.user, body.device)
                        syncDeviceAndSignaling()
                        _events.emit(JicUiEvent.NavigateToDashboard)
                    } else {
                        _uiState.update { it.copy(authError = "Sign in failed (HTTP ${resp.code()}). Check credentials.") }
                    }
                }
                .onFailure { e ->
                    _uiState.update { it.copy(authError = e.message ?: "Unable to connect to server") }
                }
            _uiState.update { it.copy(authBusy = false) }
        }
    }

    fun register(displayName: String, email: String, password: String) {
        val api = apiService
        if (api == null) {
            _uiState.update { it.copy(authError = "Configure your JIC backend server URL in Settings first.") }
            return
        }
        if (displayName.trim().length < 2) {
            _uiState.update { it.copy(authError = "Enter your name (at least 2 characters).") }
            return
        }
        if (!InputValidators.isValidEmail(email)) {
            _uiState.update { it.copy(authError = "Enter a valid email address.") }
            return
        }
        if (!InputValidators.isValidPassword(password)) {
            _uiState.update { it.copy(authError = "Password must be at least 8 characters.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(authBusy = true, authError = null) }
            runCatching { api.register(AuthRegisterRequest(email.trim(), password, displayName.trim())) }
                .onSuccess { resp ->
                    val body = resp.body()
                    if (resp.isSuccessful && body != null) {
                        persistAuth(body.token, body.user, body.device)
                        syncDeviceAndSignaling()
                        _events.emit(JicUiEvent.NavigateToDashboard)
                    } else {
                        _uiState.update { it.copy(authError = "Registration failed (HTTP ${resp.code()}).") }
                    }
                }
                .onFailure { e ->
                    _uiState.update { it.copy(authError = e.message ?: "Unable to connect to server") }
                }
            _uiState.update { it.copy(authBusy = false) }
        }
    }

    fun requestPasswordReset(email: String) {
        val api = apiService
        if (api == null) {
            _uiState.update { it.copy(authError = "Configure your JIC backend server URL in Settings first.") }
            return
        }
        if (!InputValidators.isValidEmail(email)) {
            _uiState.update { it.copy(authError = "Enter a valid email address.") }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(authBusy = true, authError = null) }
            runCatching { api.forgotPassword(ForgotPasswordRequest(email.trim())) }
                .onSuccess { resp ->
                    if (resp.isSuccessful) {
                        _events.emit(JicUiEvent.Toast(resp.body()?.message ?: "If registered, reset instructions were queued."))
                    } else {
                        _uiState.update { it.copy(authError = "Reset request failed (HTTP ${resp.code()})") }
                    }
                }
                .onFailure { e ->
                    _uiState.update { it.copy(authError = e.message ?: "Network error") }
                }
            _uiState.update { it.copy(authBusy = false) }
        }
    }

    fun logout() {
        stopSharing()
        disconnectTunnel()
        signalingClient.disconnect()
        heartbeatJob?.cancel()
        creds.clearSession()
        _uiState.update {
            it.copy(
                isAuthenticated = false,
                user = null,
                incomingRequests = emptyList(),
                activeSessions = emptyList()
            )
        }
        _events.tryEmit(JicUiEvent.Toast("Signed out"))
    }

    private fun persistAuth(token: String, user: UserProfile, device: DeviceInfo?) {
        creds.authToken = token
        creds.userId = user.id
        creds.userEmail = user.email
        creds.userName = user.displayName
        if (device != null) {
            creds.deviceId = device.id
            creds.deviceCode = device.deviceCode
        }
        _uiState.update {
            it.copy(
                isAuthenticated = true,
                user = user,
                myDevice = device ?: it.myDevice,
                authError = null
            )
        }
    }

    // ---- DEVICE REGISTRATION & SIGNALING ----

    private fun syncDeviceAndSignaling() {
        val api = apiService ?: return
        val token = creds.authToken ?: return
        viewModelScope.launch {
            val pub = creds.devicePublicKeyBase64.orEmpty()
            val fp = TunnelCrypto.publicKeyFingerprint(pub)
            val req = DeviceRegisterRequest(
                deviceName = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
                model = Build.MODEL,
                publicKey = pub,
                keyFingerprint = fp,
                osVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
            )
            runCatching { api.registerDevice(req) }
                .onSuccess { resp ->
                    val dev = resp.body()
                    if (resp.isSuccessful && dev != null) {
                        creds.deviceId = dev.id
                        creds.deviceCode = dev.deviceCode
                        _uiState.update { it.copy(myDevice = dev, keyFingerprint = fp) }
                        val wsUrl = _uiState.value.settings.wsBaseUrl
                            .ifBlank { JicFormatUtils.deriveWsUrlFromApi(_uiState.value.settings.apiBaseUrl) }
                        if (wsUrl.isNotBlank()) {
                            signalingClient.connect(wsUrl, token, dev.id)
                            startHeartbeatLoop(dev.id)
                        }
                        refreshActiveConnections()
                        refreshHistoryFromBackend()
                    }
                }
        }
    }

    private fun startHeartbeatLoop(deviceId: String) {
        heartbeatJob?.cancel()
        heartbeatJob = viewModelScope.launch {
            while (isActive) {
                delay(20_000L)
                signalingClient.sendHeartbeat(deviceId, JicRuntimeState.activeSessionId.value)
            }
        }
    }

    private fun handleSignalingEvent(event: SignalingEvent) {
        when (event) {
            SignalingEvent.Connected -> _uiState.update { it.copy(backendOnline = true) }
            is SignalingEvent.Disconnected -> { /* keeps honest status */ }
            is SignalingEvent.Error -> _uiState.update { it.copy(statusBanner = event.message) }
            is SignalingEvent.ConnectionRequest -> {
                val p = event.payload
                val item = ConnectionRequestItem(
                    id = p.optString("id"),
                    providerDeviceId = p.optString("providerDeviceId"),
                    receiverDeviceId = p.optString("receiverDeviceId"),
                    receiverDeviceCode = p.optString("receiverDeviceCode"),
                    receiverDeviceName = p.optString("receiverDeviceName", "Android Device"),
                    receiverPublicKey = p.optString("receiverPublicKey"),
                    status = "pending",
                    createdAt = p.optString("createdAt")
                )
                if (item.id.isNotBlank()) {
                    _uiState.update { cur ->
                        val dedup = (listOf(item) + cur.incomingRequests.filterNot { it.id == item.id })
                        cur.copy(incomingRequests = dedup)
                    }
                    if (_uiState.value.settings.notificationsEnabled) {
                        JicNotifications.postIncomingRequestNotification(
                            getApplication(),
                            item.receiverDeviceName,
                            item.receiverDeviceCode
                        )
                    }
                }
            }
            is SignalingEvent.ConnectionApproved -> handleConnectionApproved(event.payload)
            is SignalingEvent.ConnectionRejected -> {
                _uiState.update {
                    it.copy(
                        pendingRequestId = null,
                        connectionState = ConnectionState.ACCESS_DENIED,
                        errorBanner = event.reason
                    )
                }
            }
            is SignalingEvent.TunnelReady -> handleConnectionApproved(event.payload)
            is SignalingEvent.TunnelConnected -> {
                _uiState.update {
                    it.copy(
                        connectionState = if (event.mode == "direct") ConnectionState.CONNECTED else ConnectionState.RELAY_ACTIVE,
                        transportPath = if (event.mode == "direct") TransportPath.DIRECT else TransportPath.RELAY
                    )
                }
            }
            is SignalingEvent.TunnelDisconnected -> {
                JicVpnService.disconnect(getApplication())
                ProviderGatewayService.stop(getApplication())
                _uiState.update {
                    it.copy(
                        connectionState = ConnectionState.DISCONNECTED,
                        transportPath = TransportPath.NONE,
                        activeTunnel = null,
                        pendingRequestId = null,
                        statusBanner = event.reason
                    )
                }
                refreshActiveConnections()
                refreshHistoryFromBackend()
            }
            is SignalingEvent.ProviderUnavailable -> {
                _uiState.update {
                    it.copy(
                        connectionState = ConnectionState.PROVIDER_UNAVAILABLE,
                        errorBanner = event.reason
                    )
                }
            }
            else -> Unit
        }
    }

    private fun handleConnectionApproved(payload: JSONObject) {
        val sessionId = payload.optString("sessionId")
        val relayUrl = payload.optString("relayUrl")
        val relayToken = payload.optString("relayToken")
        val providerName = payload.optString("providerDeviceName", _uiState.value.foundProvider?.deviceName ?: "JIC Provider")
        val providerCode = payload.optString("providerDeviceCode", _uiState.value.foundProvider?.deviceCode.orEmpty())
        if (sessionId.isBlank() || relayUrl.isBlank() || relayToken.isBlank()) return

        val tunnel = TunnelInfo(
            sessionId = sessionId,
            relayUrl = relayUrl,
            relayToken = relayToken,
            localTunnelIp = payload.optString("localTunnelIp", "10.88.0.2"),
            gatewayTunnelIp = payload.optString("gatewayTunnelIp", "10.88.0.1"),
            mtu = payload.optInt("mtu", 1280),
            mode = payload.optString("mode", "relay")
        )
        lastSampleRx = 0L
        lastSampleTx = 0L
        _uiState.update {
            it.copy(
                connectionState = ConnectionState.REQUEST_APPROVED,
                activeTunnel = tunnel,
                connectedPeerName = providerName,
                connectedPeerCode = providerCode,
                pendingRequestId = null,
                pendingVpnConsent = true
            )
        }
        val settings = _uiState.value.settings
        val preferredDns = listOf(settings.dnsPreset.primaryIp, settings.dnsPreset.secondaryIp)
        val intent = JicVpnService.prepareStartIntent(
            context = getApplication(),
            sessionId = tunnel.sessionId,
            relayUrl = tunnel.relayUrl,
            relayToken = tunnel.relayToken,
            providerName = providerName,
            localIp = tunnel.localTunnelIp,
            dnsServers = preferredDns,
            mtu = tunnel.mtu,
            lowLatencyMode = settings.lowLatencyMode
        )
        pendingVpnIntent = intent
        _events.tryEmit(JicUiEvent.RequestVpnPermission(intent))
    }

    fun onVpnPermissionResult(granted: Boolean) {
        _uiState.update { it.copy(pendingVpnConsent = false) }
        val intent = pendingVpnIntent
        pendingVpnIntent = null
        if (granted && intent != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                getApplication<Application>().startForegroundService(intent)
            } else {
                getApplication<Application>().startService(intent)
            }
            _events.tryEmit(JicUiEvent.NavigateToConnected)
        } else {
            JicRuntimeState.updateVpnState(ConnectionState.ACCESS_DENIED, "VPN permission is required to route device traffic.")
            _uiState.update { it.copy(errorBanner = "VPN permission was declined.") }
        }
    }

    // ---- MODE A: PROVIDER (SHARE MY INTERNET) ----

    fun startSharing() {
        val api = apiService
        if (api == null) {
            _uiState.update { it.copy(errorBanner = "Configure your JIC backend URL in Settings before sharing.") }
            return
        }
        if (!_uiState.value.isAuthenticated) {
            _uiState.update { it.copy(errorBanner = "Sign in to register your device and generate a live connection ID.") }
            return
        }
        if (!_uiState.value.network.hasInternet) {
            _uiState.update { it.copy(errorBanner = "No active internet connection detected on this device.") }
            return
        }
        viewModelScope.launch {
            val res = api.updateSharing(
                DeviceSharingRequest(isSharing = true, stunEndpoint = _uiState.value.network.publicStunEndpoint)
            )
            if (res.isSuccessful && res.body() != null) {
                val dev = res.body()!!
                creds.deviceId = dev.id
                creds.deviceCode = dev.deviceCode
                _uiState.update {
                    it.copy(
                        myDevice = dev,
                        isSharingActive = true,
                        operatingMode = OperatingMode.PROVIDER,
                        statusBanner = "Device ready to accept requests as ${dev.deviceCode}"
                    )
                }
                syncDeviceAndSignaling()
            } else {
                _uiState.update { it.copy(errorBanner = "Could not enable sharing (HTTP ${res.code()})") }
            }
        }
    }

    fun stopSharing() {
        ProviderGatewayService.stop(getApplication())
        _uiState.update {
            it.copy(
                isSharingActive = false,
                incomingRequests = emptyList(),
                operatingMode = if (it.connectionState == ConnectionState.CONNECTED) OperatingMode.RECEIVER else OperatingMode.IDLE,
                statusBanner = "Sharing stopped"
            )
        }
        val api = apiService ?: return
        viewModelScope.launch {
            runCatching { api.updateSharing(DeviceSharingRequest(isSharing = false)) }
        }
    }

    fun approveRequest(request: ConnectionRequestItem) {
        val api = apiService ?: return
        val s = _uiState.value.settings
        viewModelScope.launch {
            val maxBytes = if (s.maxDataLimitMb > 0) s.maxDataLimitMb * 1024L * 1024L else 0L
            val maxSec = if (s.maxDurationMinutes > 0) s.maxDurationMinutes * 60 else 0
            runCatching {
                api.approveConnection(
                    request.id,
                    ApproveConnectionPayload(maxBytesLimit = maxBytes, maxDurationSeconds = maxSec)
                )
            }.onSuccess { resp ->
                val body = resp.body()
                val tunnel = body?.tunnel
                if (resp.isSuccessful && tunnel != null) {
                    lastSampleRx = 0L
                    lastSampleTx = 0L
                    _uiState.update { cur ->
                        cur.copy(
                            incomingRequests = cur.incomingRequests.filterNot { it.id == request.id },
                            activeTunnel = tunnel,
                            connectedPeerName = request.receiverDeviceName,
                            connectedPeerCode = request.receiverDeviceCode,
                            isSharingActive = true,
                            statusBanner = "Approved ${request.receiverDeviceName} — starting gateway"
                        )
                    }
                    localRepo.saveKnownDevice(
                        KnownDeviceEntity(
                            id = request.receiverDeviceId,
                            deviceCode = request.receiverDeviceCode,
                            deviceName = request.receiverDeviceName,
                            keyFingerprint = TunnelCrypto.publicKeyFingerprint(request.receiverPublicKey),
                            isTrusted = false,
                            isBlocked = false,
                            isRevoked = false,
                            totalBytesRx = 0L,
                            totalBytesTx = 0L,
                            lastConnectedMs = System.currentTimeMillis()
                        )
                    )
                    ProviderGatewayService.start(
                        context = getApplication(),
                        sessionId = tunnel.sessionId,
                        relayUrl = tunnel.relayUrl,
                        relayToken = tunnel.relayToken,
                        receiverName = request.receiverDeviceName,
                        maxBytesLimit = maxBytes,
                        maxDurationSeconds = maxSec
                    )
                    refreshActiveConnections()
                } else {
                    _uiState.update { it.copy(errorBanner = "Approval failed (HTTP ${resp.code()})") }
                }
            }.onFailure { e ->
                _uiState.update { it.copy(errorBanner = e.message ?: "Approval failed") }
            }
        }
    }

    fun rejectRequest(request: ConnectionRequestItem) {
        val api = apiService ?: return
        viewModelScope.launch {
            runCatching { api.rejectConnection(request.id) }
            _uiState.update { cur ->
                cur.copy(incomingRequests = cur.incomingRequests.filterNot { it.id == request.id })
            }
        }
    }

    // ---- MODE B: RECEIVER (CONNECT TO INTERNET) ----

    fun updateProviderSearchInput(value: String) {
        _uiState.update { it.copy(providerSearchInput = value.uppercase().take(24), errorBanner = null) }
    }

    fun findProvider(rawCode: String = _uiState.value.providerSearchInput) {
        val normalized = InputValidators.normalizeDeviceCode(rawCode)
        _uiState.update { it.copy(providerSearchInput = normalized) }
        if (!InputValidators.isValidDeviceCode(normalized)) {
            _uiState.update { it.copy(errorBanner = "Enter a valid ID format like JIC-ABCD-1234.") }
            return
        }
        val api = apiService
        if (api == null) {
            _uiState.update {
                it.copy(
                    connectionState = ConnectionState.CONNECTION_FAILED,
                    errorBanner = "Configure your JIC backend URL in Settings before searching."
                )
            }
            return
        }
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    providerLookupBusy = true,
                    foundProvider = null,
                    connectionState = ConnectionState.SEARCHING_PROVIDER,
                    errorBanner = null
                )
            }
            runCatching { api.getDeviceStatus(normalized) }
                .onSuccess { resp ->
                    val body = resp.body()
                    if (resp.isSuccessful && body != null) {
                        _uiState.update {
                            it.copy(
                                foundProvider = body.device,
                                connectionState = if (body.available) ConnectionState.PROVIDER_FOUND else ConnectionState.PROVIDER_UNAVAILABLE,
                                statusBanner = if (body.available) "Provider found & ready" else body.message.ifBlank { "Provider is currently offline or not sharing" }
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                connectionState = ConnectionState.PROVIDER_UNAVAILABLE,
                                errorBanner = "Provider $normalized not found or unavailable (HTTP ${resp.code()})"
                            )
                        }
                    }
                }
                .onFailure { e ->
                    _uiState.update {
                        it.copy(
                            connectionState = ConnectionState.CONNECTION_FAILED,
                            errorBanner = e.message ?: "Provider lookup failed"
                        )
                    }
                }
            _uiState.update { it.copy(providerLookupBusy = false) }
        }
    }

    fun sendConnectionRequest() {
        val api = apiService ?: run {
            _uiState.update { it.copy(errorBanner = "Backend URL not configured") }
            return
        }
        val provider = _uiState.value.foundProvider ?: run {
            _uiState.update { it.copy(errorBanner = "Find an available provider first") }
            return
        }
        val myId = creds.deviceId.orEmpty()
        if (myId.isBlank()) {
            _uiState.update { it.copy(errorBanner = "Sign in so your device can be registered with the backend.") }
            return
        }
        val nonceBytes = ByteArray(16).also { random.nextBytes(it) }
        val nonceHex = nonceBytes.joinToString("") { "%02x".format(it) }
        viewModelScope.launch {
            _uiState.update { it.copy(connectionState = ConnectionState.REQUEST_PENDING, errorBanner = null) }
            runCatching {
                api.requestConnection(
                    ConnectionRequestPayload(
                        providerDeviceCode = provider.deviceCode,
                        receiverDeviceId = myId,
                        receiverPublicKey = creds.devicePublicKeyBase64.orEmpty(),
                        nonce = nonceHex
                    )
                )
            }.onSuccess { resp ->
                val body = resp.body()
                if (resp.isSuccessful && body != null) {
                    _uiState.update {
                        it.copy(
                            pendingRequestId = body.request?.id,
                            connectionState = ConnectionState.REQUEST_PENDING,
                            statusBanner = "Waiting for ${provider.deviceName} to approve..."
                        )
                    }
                    if (body.tunnel != null) {
                        val json = JSONObject()
                            .put("sessionId", body.tunnel.sessionId)
                            .put("relayUrl", body.tunnel.relayUrl)
                            .put("relayToken", body.tunnel.relayToken)
                            .put("providerDeviceName", provider.deviceName)
                            .put("providerDeviceCode", provider.deviceCode)
                        handleConnectionApproved(json)
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            connectionState = ConnectionState.ACCESS_DENIED,
                            errorBanner = "Connection request rejected (HTTP ${resp.code()})"
                        )
                    }
                }
            }.onFailure { e ->
                _uiState.update {
                    it.copy(
                        connectionState = ConnectionState.CONNECTION_FAILED,
                        errorBanner = e.message ?: "Request failed"
                    )
                }
            }
        }
    }

    fun disconnectTunnel(sessionIdOverride: String? = null) {
        val sid = sessionIdOverride ?: JicRuntimeState.activeSessionId.value ?: _uiState.value.activeTunnel?.sessionId
        val snap = _uiState.value.traffic
        val peerName = _uiState.value.connectedPeerName
        val peerCode = _uiState.value.connectedPeerCode
        val role = if (_uiState.value.operatingMode == OperatingMode.PROVIDER) "provider" else "receiver"

        if (!sid.isNullOrBlank()) {
            val api = apiService
            viewModelScope.launch {
                localRepo.saveHistory(
                    SessionHistoryEntity(
                        id = sid,
                        role = role,
                        peerDeviceCode = peerCode.ifBlank { "—" },
                        peerDeviceName = peerName.ifBlank { "Peer Device" },
                        startedAtMs = System.currentTimeMillis() - (snap.durationSeconds * 1000L),
                        endedAtMs = System.currentTimeMillis(),
                        durationSeconds = snap.durationSeconds,
                        bytesReceived = snap.sessionBytesRx,
                        bytesSent = snap.sessionBytesTx,
                        transportMode = _uiState.value.transportPath.label,
                        status = "completed"
                    )
                )
                if (api != null) runCatching { api.disconnectSession(sid) }
            }
        }
        JicVpnService.disconnect(getApplication())
        ProviderGatewayService.stop(getApplication())
        JicRuntimeState.resetMetrics()
        _uiState.update {
            it.copy(
                connectionState = ConnectionState.DISCONNECTED,
                transportPath = TransportPath.NONE,
                activeTunnel = null,
                pendingRequestId = null,
                statusBanner = "Session disconnected"
            )
        }
    }

    fun refreshActiveConnections() {
        val api = apiService ?: return
        if (!_uiState.value.isAuthenticated) return
        viewModelScope.launch {
            runCatching { api.getActiveConnections() }
                .onSuccess { resp ->
                    val body = resp.body()
                    if (resp.isSuccessful && body != null) {
                        _uiState.update {
                            it.copy(
                                activeSessions = body.sessions,
                                incomingRequests = body.pendingRequests
                            )
                        }
                    }
                }
        }
    }

    fun refreshHistoryFromBackend() {
        val api = apiService ?: return
        if (!_uiState.value.isAuthenticated) return
        viewModelScope.launch {
            runCatching { api.getConnectionHistory() }
                .onSuccess { resp ->
                    val list = resp.body()?.history ?: return@onSuccess
                    val mapped = list.map { s ->
                        val isProvider = s.role == "provider"
                        SessionHistoryEntity(
                            id = s.id,
                            role = s.role,
                            peerDeviceCode = if (isProvider) s.receiverDeviceCode else s.providerDeviceCode,
                            peerDeviceName = if (isProvider) s.receiverDeviceName else s.providerDeviceName,
                            startedAtMs = s.startedAt,
                            endedAtMs = s.startedAt + (s.bytesReceived + s.bytesSent).coerceAtMost(0L),
                            durationSeconds = 0L,
                            bytesReceived = s.bytesReceived,
                            bytesSent = s.bytesSent,
                            transportMode = s.transportMode,
                            status = s.status
                        )
                    }
                    localRepo.saveHistoryBatch(mapped)
                }
        }
    }

    // ---- DEVICE MANAGEMENT ----

    fun toggleDeviceTrusted(device: KnownDeviceEntity) {
        viewModelScope.launch { localRepo.setDeviceTrusted(device.id, !device.isTrusted) }
    }

    fun toggleDeviceBlocked(device: KnownDeviceEntity) {
        viewModelScope.launch { localRepo.setDeviceBlocked(device.id, !device.isBlocked) }
    }

    fun revokeDevice(device: KnownDeviceEntity) {
        viewModelScope.launch {
            localRepo.setDeviceRevoked(device.id, true)
            apiService?.let { api -> runCatching { api.revokeDevice(device.id) } }
            _events.emit(JicUiEvent.Toast("Access revoked for ${device.deviceName}"))
        }
    }

    override fun onCleared() {
        super.onCleared()
        networkMonitor.stop()
        signalingClient.disconnect()
        heartbeatJob?.cancel()
    }
}
