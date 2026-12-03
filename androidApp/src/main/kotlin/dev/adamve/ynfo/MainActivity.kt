package dev.adamve.ynfo

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.adamve.ynfo.app.YnfoApplication
import dev.adamve.ynfo.app.di.initKoin
import dev.adamve.ynfo.device.android.AndroidDeviceSource
import org.koin.core.context.GlobalContext
import org.koin.dsl.module

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        if (GlobalContext.getOrNull() == null) {
            initKoin(
                additionalModules = listOf(module { single { this@MainActivity.applicationContext } }),
            )
        }
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent {
            YnfoApplication()
        }
        // USB discovery is process-wide and guarded against double starts.
        deviceSource()?.startUsbDiscovery()
    }

    override fun onResume() {
        super.onResume()
        // NFC reader mode only dispatches tags while the activity is foregrounded.
        deviceSource()?.startNfcDiscovery(this)
    }

    override fun onPause() {
        super.onPause()
        deviceSource()?.stopNfcDiscovery(this)
    }

    private fun deviceSource(): AndroidDeviceSource? =
        runCatching {
            GlobalContext.get().get<AndroidDeviceSource>()
        }.getOrNull()
}
