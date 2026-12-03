// iOS entry point exposed through the YnfoKit framework.
package dev.adamve.ynfo.app

import androidx.compose.ui.window.ComposeUIViewController
import platform.UIKit.UIViewController

fun mainViewController(): UIViewController =
    ComposeUIViewController {
        YnfoApplication()
    }
