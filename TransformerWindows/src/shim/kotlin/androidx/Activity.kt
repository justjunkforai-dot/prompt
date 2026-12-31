package androidx.activity.compose

import androidx.activity.BackEventCompat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.transformer.anyformat.pc.Back
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

val LocalActivity = androidx.compose.runtime.staticCompositionLocalOf<android.app.Activity?> { android.app.Activity() }

/** Escape and the mouse's button for "back" do here what the gesture does on a phone. The last one to come is asked first. */
@Composable fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val now by rememberUpdatedState(onBack)
    val step = remember { Back.Step { now() } }
    step.isOn = enabled
    DisposableEffect(step) { Back.steps += step; onDispose { Back.steps -= step } }
}
/** There's no gesture to follow, so it's over right away. */
@Composable fun PredictiveBackHandler(enabled: Boolean = true, onBack: suspend (Flow<BackEventCompat>) -> Unit) {
    val scope = rememberCoroutineScope()
    BackHandler(enabled) { scope.launch { onBack(emptyFlow()) } }
}
