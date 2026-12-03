package dev.adamve.ynfo.app.di

import dev.adamve.ynfo.device.api.DeviceSource
import dev.adamve.ynfo.device.api.KeyReader
import dev.adamve.ynfo.device.ios.IosDeviceSource
import dev.adamve.ynfo.device.ios.IosKeyReader
import org.koin.core.module.Module
import org.koin.dsl.module

actual fun platformDeviceModule(): Module =
    module {
        single<DeviceSource> { IosDeviceSource() }
        single<KeyReader> { IosKeyReader() }
    }
