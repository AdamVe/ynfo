package dev.adamve.ynfo.app.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable

/** Desktop windows have no system bars. */
@Composable
actual fun systemBarsPadding(): PaddingValues = PaddingValues.Zero
