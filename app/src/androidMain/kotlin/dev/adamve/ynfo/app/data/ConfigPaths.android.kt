package dev.adamve.ynfo.app.data

import android.content.Context
import org.koin.mp.KoinPlatform

actual fun defaultConfigDir(): String =
    KoinPlatform
        .getKoin()
        .get<Context>()
        .filesDir.path
