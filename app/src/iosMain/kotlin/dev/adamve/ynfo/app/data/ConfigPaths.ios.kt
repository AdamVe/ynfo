package dev.adamve.ynfo.app.data

import platform.Foundation.NSHomeDirectory

actual fun defaultConfigDir(): String = NSHomeDirectory() + "/Documents"
