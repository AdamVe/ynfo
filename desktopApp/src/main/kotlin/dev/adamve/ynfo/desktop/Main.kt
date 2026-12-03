// Desktop entry point: window hosting the shared Compose UI.
package dev.adamve.ynfo.desktop

import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import dev.adamve.ynfo.app.YnfoApplication
import dev.adamve.ynfo.app.di.initKoin

fun main() {
    initKoin()
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "ynfo // security key overview",
            state = rememberWindowState(width = 1180.dp, height = 780.dp),
        ) {
            YnfoApplication()
        }
    }
}
