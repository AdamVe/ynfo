package dev.adamve.ynfo.app.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable

@Composable
actual fun systemBarsPadding(): PaddingValues =
    // Reading the inset holder inside composition observes updates, so
    // rotation / nav-mode changes re-pad automatically.
    WindowInsets.safeDrawing.asPaddingValues()
