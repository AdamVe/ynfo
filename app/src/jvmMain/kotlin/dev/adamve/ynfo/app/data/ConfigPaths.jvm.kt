package dev.adamve.ynfo.app.data

actual fun defaultConfigDir(): String {
    val xdg = System.getenv("XDG_CONFIG_HOME")
    val base = if (!xdg.isNullOrBlank()) xdg else System.getProperty("user.home") + "/.config"
    return base
}
