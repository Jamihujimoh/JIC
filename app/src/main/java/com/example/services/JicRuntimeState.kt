package com.example.services

import com.example.models.ConnectionState
import com.example.models.TrafficSnapshot
import com.example.models.TransportPath
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * In-process live runtime state shared strictly between the real Android services
 * (JicVpnService / ProviderGatewayService) and the Compose ViewModel.
 * All counters start at zero and reflect only real packets read/written.
 */
object JicRuntimeState {
    private val _vpnState = MutableStateFlow(ConnectionState.DISCONNECTED)
    val vpnState: StateFlow<ConnectionState> = _vpnState.asStateFlow()

    private val _gatewayRunning = MutableStateFlow(false)
    val gatewayRunning: StateFlow<Boolean> = _gatewayRunning.asStateFlow()

    private val _transportPath = MutableStateFlow(TransportPath.NONE)
    val transportPath: StateFlow<TransportPath> = _transportPath.asStateFlow()

    private val _traffic = MutableStateFlow(TrafficSnapshot())
    val traffic: StateFlow<TrafficSnapshot> = _traffic.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _activeSessionId = MutableStateFlow<String?>(null)
    val activeSessionId: StateFlow<String?> = _activeSessionId.asStateFlow()

    fun updateVpnState(state: ConnectionState, message: String? = null) {
        _vpnState.value = state
        if (message != null) _statusMessage.value = message
    }

    fun updateGatewayRunning(running: Boolean, message: String? = null) {
        _gatewayRunning.value = running
        if (message != null) _statusMessage.value = message
    }

    fun updateTransportPath(path: TransportPath) {
        _transportPath.value = path
    }

    fun updateTraffic(snapshot: TrafficSnapshot) {
        _traffic.value = snapshot
    }

    fun setActiveSessionId(id: String?) {
        _activeSessionId.value = id
    }

    fun resetMetrics() {
        _traffic.value = TrafficSnapshot()
        _transportPath.value = TransportPath.NONE
        _activeSessionId.value = null
    }
}
