package com.example

import android.app.Application
import com.example.database.JicDatabase
import com.example.database.JicLocalRepository
import com.example.database.SettingsStore
import com.example.networking.NetworkMonitor
import com.example.security.SecureCredentialStore
import com.example.utils.JicNotifications

class JicAppContainer(val app: Application) {
    val credentialStore: SecureCredentialStore by lazy { SecureCredentialStore(app) }
    val settingsStore: SettingsStore by lazy { SettingsStore(app) }
    val database: JicDatabase by lazy { JicDatabase.getInstance(app) }
    val localRepository: JicLocalRepository by lazy { JicLocalRepository(database) }
    val networkMonitor: NetworkMonitor by lazy { NetworkMonitor(app) }
}

class JicApplication : Application() {
    lateinit var container: JicAppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        JicNotifications.ensureChannels(this)
        container = JicAppContainer(this)
    }
}
