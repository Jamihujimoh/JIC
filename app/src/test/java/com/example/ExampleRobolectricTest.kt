package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.networking.NetworkMonitor
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = JicApplication::class)
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertTrue("Expected non-blank app_name", appName.isNotBlank())
  }

  @Test
  fun `network monitor and main view model initialize cleanly`() {
    val app = ApplicationProvider.getApplicationContext<JicApplication>()
    val monitor = NetworkMonitor(app)
    assertNotNull(monitor.networkState.value)
    val vm = MainViewModel(app)
    assertNotNull(vm.uiState.value)
  }
}
