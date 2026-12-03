package dev.adamve.ynfo.app.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable

/**
 * Padding that keeps content clear of system bars (status bar, navigation
 * bar, display cutout) so nothing draws over the clock or gesture areas.
 * Platforms without system bars report zero.
 */
@Composable
expect fun systemBarsPadding(): PaddingValues
