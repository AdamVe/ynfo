package dev.adamve.ynfo.app.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable

// UIKit safe areas (notch / home indicator) are applied by the SwiftUI host,
// so reporting zero padding here keeps the intended layout; revisit only if
// the host ever stops injecting safe-area insets itself.
@Composable
actual fun systemBarsPadding(): PaddingValues = PaddingValues.Zero
