package pt.aguiarvieira.sigil.core.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.staticCompositionLocalOf

/** The app-wide snackbar host, so any screen (or shared helper) can show a message. */
val LocalSnackbar = staticCompositionLocalOf { SnackbarHostState() }
