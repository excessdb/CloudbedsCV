package com.example.ui.state

import androidx.compose.runtime.staticCompositionLocalOf

internal val LocalRecompositionTracker = staticCompositionLocalOf<((String) -> Unit)?> { null }
