// Desktop entry point: window hosting the shared Compose UI.
package dev.adamve.ynfo.desktop

import dev.adamve.ynfo.app.YnfoApplication
import dev.adamve.ynfo.app.di.initKoin
import dev.nucleusframework.application.Window
import dev.nucleusframework.application.nucleusApplication

fun main(args: Array<String>) {
    initKoin()
    nucleusApplication(args) {
        Window(
            onCloseRequest = ::exitApplication,
            title = "ynfo // security key overview",
        ) {
            YnfoApplication()
        }
    }
}
