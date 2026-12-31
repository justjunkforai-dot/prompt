@file:Suppress("unused")
package androidx.compose.ui.platform

import android.content.Context
import android.content.res.Configuration
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf

val LocalContext = staticCompositionLocalOf<Context> { com.transformer.anyformat.core.App.context }
val LocalView = staticCompositionLocalOf { View() }
/** How large the window is. Set by the window. */
val LocalConfiguration = compositionLocalOf { Configuration(1280, 800) }
