package dev.adamve.ynfo.app.di

import dev.adamve.ynfo.device.android.AndroidDeviceSource
import dev.adamve.ynfo.device.api.DeviceSource
import dev.adamve.ynfo.device.api.KeyReader
import dev.adamve.ynfo.device.jvm.JvmKeyReader
import org.koin.core.module.Module
import org.koin.dsl.module

actual fun platformDeviceModule(): Module =
    module {
        single { AndroidDeviceSource(get()) }
        single<DeviceSource> { get<AndroidDeviceSource>() }
        single<KeyReader> { JvmKeyReader(get<AndroidDeviceSource>().lookup) }
    }
