package dev.adamve.ynfo.app.di

import dev.adamve.ynfo.device.api.DeviceSource
import dev.adamve.ynfo.device.api.KeyReader
import dev.adamve.ynfo.device.desktop.DesktopDeviceSource
import dev.adamve.ynfo.device.desktop.prepareDesktopEnvironment
import dev.adamve.ynfo.device.jvm.JvmKeyReader
import org.koin.core.module.Module
import org.koin.dsl.module

actual fun platformDeviceModule(): Module =
    module {
        single {
            prepareDesktopEnvironment()
            DesktopDeviceSource()
        }
        single<DeviceSource> { get<DesktopDeviceSource>() }
        single<KeyReader> { JvmKeyReader(get<DesktopDeviceSource>().lookup) }
    }
