package com.example

import android.Manifest
import android.app.Activity
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.models.ThemeMode
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.ConnectInternetScreen
import com.example.ui.screens.ConnectedScreen
import com.example.ui.screens.ConnectionHistoryScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.DataUsageScreen
import com.example.ui.screens.DeviceManagementScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.ShareInternetScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.theme.JicTheme

private enum class JicScreen {
    SPLASH,
    ONBOARDING,
    AUTH,
    DASHBOARD,
    SHARE,
    CONNECT,
    CONNECTED,
    DEVICES,
    USAGE,
    SETTINGS,
    HISTORY
}

private data class NavTab(
    val screen: JicScreen,
    val label: String,
    val activeIcon: ImageVector,
    val inactiveIcon: ImageVector
)

private val primaryTabs = listOf(
    NavTab(JicScreen.DASHBOARD, "Home", Icons.Filled.Home, Icons.Outlined.Home),
    NavTab(JicScreen.SHARE, "Share", Icons.Filled.Share, Icons.Outlined.Share),
    NavTab(JicScreen.CONNECT, "Connect", Icons.Filled.Link, Icons.Outlined.Link),
    NavTab(JicScreen.USAGE, "Usage", Icons.Filled.DataUsage, Icons.Outlined.DataUsage),
    NavTab(JicScreen.SETTINGS, "Settings", Icons.Filled.Settings, Icons.Outlined.Settings)
)

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val darkTheme = when (state.settings.themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            JicTheme(darkTheme = darkTheme) {
                JicAppRoot(viewModel = viewModel, state = state)
            }
        }
    }
}

@Composable
private fun JicAppRoot(
    viewModel: MainViewModel,
    state: JicUiState
) {
    val context = LocalContext.current
    var currentScreen by rememberSaveable { mutableStateOf(JicScreen.SPLASH) }

    val vpnPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        viewModel.onVpnPermissionResult(result.resultCode == Activity.RESULT_OK)
    }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        viewModel.events.collect { ev ->
            when (ev) {
                is JicUiEvent.Toast -> Toast.makeText(context, ev.message, Toast.LENGTH_LONG).show()
                is JicUiEvent.RequestVpnPermission -> {
                    val prep = VpnService.prepare(context)
                    if (prep != null) {
                        vpnPermissionLauncher.launch(prep)
                    } else {
                        viewModel.onVpnPermissionResult(true)
                    }
                }
                JicUiEvent.NavigateToConnected -> currentScreen = JicScreen.CONNECTED
                JicUiEvent.NavigateToDashboard -> currentScreen = JicScreen.DASHBOARD
            }
        }
    }

    // Handle Android Back button cleanly across all secondary screens
    val isTopLevel = currentScreen in listOf(JicScreen.DASHBOARD, JicScreen.SPLASH, JicScreen.ONBOARDING)
    BackHandler(enabled = !isTopLevel) {
        currentScreen = when (currentScreen) {
            JicScreen.DEVICES, JicScreen.HISTORY -> JicScreen.SETTINGS
            JicScreen.CONNECTED -> JicScreen.CONNECT
            else -> JicScreen.DASHBOARD
        }
    }

    val showChrome = currentScreen in primaryTabs.map { it.screen }

    if (currentScreen == JicScreen.SPLASH) {
        SplashScreen(
            initialized = state.initialized,
            onFinish = {
                currentScreen = if (state.settings.onboardingCompleted) {
                    JicScreen.DASHBOARD
                } else {
                    JicScreen.ONBOARDING
                }
            }
        )
        return
    }

    if (currentScreen == JicScreen.ONBOARDING) {
        OnboardingScreen(
            onComplete = {
                viewModel.completeOnboarding()
                currentScreen = JicScreen.DASHBOARD
            }
        )
        return
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp && showChrome
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (showChrome && !useRail) {
                    NavigationBar {
                        primaryTabs.forEach { tab ->
                            val selected = currentScreen == tab.screen
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentScreen = tab.screen },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.activeIcon else tab.inactiveIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail {
                        primaryTabs.forEach { tab ->
                            val selected = currentScreen == tab.screen
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentScreen = tab.screen },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.activeIcon else tab.inactiveIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) }
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    when (currentScreen) {
                        JicScreen.AUTH -> AuthScreen(
                            state = state,
                            onLogin = viewModel::login,
                            onRegister = viewModel::register,
                            onForgotPassword = viewModel::requestPasswordReset,
                            onOpenSettings = { currentScreen = JicScreen.SETTINGS },
                            onBack = { currentScreen = JicScreen.DASHBOARD }
                        )
                        JicScreen.DASHBOARD -> DashboardScreen(
                            state = state,
                            onOpenShare = { currentScreen = JicScreen.SHARE },
                            onOpenConnect = { currentScreen = JicScreen.CONNECT },
                            onOpenConnected = { currentScreen = JicScreen.CONNECTED },
                            onOpenDevices = { currentScreen = JicScreen.DEVICES },
                            onOpenHistory = { currentScreen = JicScreen.HISTORY },
                            onOpenAuth = { currentScreen = JicScreen.AUTH },
                            onOpenSettings = { currentScreen = JicScreen.SETTINGS },
                            onRefreshNetwork = {
                                viewModel.runStunDiscovery()
                                viewModel.refreshBackendHealth()
                            }
                        )
                        JicScreen.SHARE -> ShareInternetScreen(
                            state = state,
                            onStartSharing = viewModel::startSharing,
                            onStopSharing = viewModel::stopSharing,
                            onApproveRequest = viewModel::approveRequest,
                            onRejectRequest = viewModel::rejectRequest,
                            onDisconnectSession = { viewModel.disconnectTunnel(it) },
                            onUpdateDataLimitMb = { mb -> viewModel.updateSettings { it.copy(maxDataLimitMb = mb) } },
                            onOpenSettings = { currentScreen = JicScreen.SETTINGS },
                            onOpenAuth = { currentScreen = JicScreen.AUTH }
                        )
                        JicScreen.CONNECT -> ConnectInternetScreen(
                            state = state,
                            onInputChange = viewModel::updateProviderSearchInput,
                            onFindProvider = viewModel::findProvider,
                            onRequestConnection = viewModel::sendConnectionRequest,
                            onOpenSettings = { currentScreen = JicScreen.SETTINGS },
                            onOpenAuth = { currentScreen = JicScreen.AUTH },
                            onOpenConnected = { currentScreen = JicScreen.CONNECTED }
                        )
                        JicScreen.CONNECTED -> ConnectedScreen(
                            state = state,
                            onDisconnect = {
                                viewModel.disconnectTunnel()
                                currentScreen = JicScreen.DASHBOARD
                            },
                            onBack = { currentScreen = JicScreen.DASHBOARD }
                        )
                        JicScreen.DEVICES -> DeviceManagementScreen(
                            state = state,
                            onToggleTrusted = viewModel::toggleDeviceTrusted,
                            onToggleBlocked = viewModel::toggleDeviceBlocked,
                            onRevokeDevice = viewModel::revokeDevice,
                            onBack = { currentScreen = JicScreen.SETTINGS }
                        )
                        JicScreen.USAGE -> DataUsageScreen(
                            state = state,
                            onUpdateMaxDataMb = { mb -> viewModel.updateSettings { it.copy(maxDataLimitMb = mb) } },
                            onUpdateMaxDurationMin = { mins -> viewModel.updateSettings { it.copy(maxDurationMinutes = mins) } }
                        )
                        JicScreen.HISTORY -> ConnectionHistoryScreen(
                            state = state,
                            onRefresh = viewModel::refreshHistoryFromBackend,
                            onBack = { currentScreen = JicScreen.SETTINGS }
                        )
                        JicScreen.SETTINGS -> SettingsScreen(
                            state = state,
                            onSaveServerConfig = viewModel::saveBackendConfig,
                            onCheckBackend = viewModel::refreshBackendHealth,
                            onSetTheme = viewModel::setThemeMode,
                            onToggleNotifications = { en -> viewModel.updateSettings { it.copy(notificationsEnabled = en) } },
                            onToggleAutoReconnect = { en -> viewModel.updateSettings { it.copy(autoReconnect = en) } },
                            onToggleTrustedAutoApprove = { en -> viewModel.updateSettings { it.copy(allowTrustedAutoApprove = en) } },
                            onSelectDnsPreset = viewModel::setDnsPreset,
                            onToggleLowLatencyMode = { en -> viewModel.updateSettings { it.copy(lowLatencyMode = en) } },
                            onRunLatencyTest = viewModel::runLatencyTest,
                            onUseFastestDns = viewModel::selectFastestDns,
                            onOpenDevices = { currentScreen = JicScreen.DEVICES },
                            onOpenHistory = { currentScreen = JicScreen.HISTORY },
                            onOpenAuth = { currentScreen = JicScreen.AUTH },
                            onLogout = viewModel::logout
                        )
                        else -> Unit
                    }
                }
            }
        }
    }
}
