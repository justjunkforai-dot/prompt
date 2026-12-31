package com.transformer.anyformat.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.transformer.anyformat.core.Vault
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

/** Only the owner of the phone gets past this. */
@Composable fun PrivateGate(isWanted: () -> Boolean = { Library.path.lastOrNull()?.let(Vault::holds) == true }, content: @Composable () -> Unit) {
    if (Vault.isOpen) return content()
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    var isAsking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf("") }
    fun ask() {
        if (isAsking || activity == null) return
        isAsking = true
        scope.launch { try { problem = Owner.prove(activity) ?: "".also { Vault.open() } } finally { isAsking = false } }
    }
    val life = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(Unit) {
        // Not in the background, and not while the closed folder is sliding out of the screen.
        life.currentStateFlow.first { it == Lifecycle.State.RESUMED }
        if (isWanted()) ask()
    }
    Page("Private") { room ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val side = if (maxHeight < 520.dp) 68.dp else 112.dp
            Column(Modifier.verticalScroll(rememberScrollState()).heightIn(min = maxHeight).fillMaxWidth().padding(room.with(32.dp, top = 8.dp)), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Box(Modifier.padding(bottom = 10.dp).size(side).pane(side * 0.285f), Alignment.Center) { SilverIcon(Icons.Rounded.Lock, side * 0.4f) }
                Text("Only for you", style = Type.title2, textAlign = TextAlign.Center)
                Text(problem.ifEmpty { "Files in here can't be seen by other apps, and it closes when you leave the app. They stay on this phone: its backups don't contain them." }, Modifier.widthIn(max = 420.dp), style = Type.subheadline, color = Theme.second, textAlign = TextAlign.Center)
                SilverButton("Open", Modifier.padding(top = 14.dp).widthIn(min = 220.dp).testTag("open-private"), onTap = ::ask)
            }
        }
    }
}

/** While Private is open, nobody takes pictures of the screen: neither the user by accident nor Android for its list of open apps. */
@Composable fun PrivateWindow() {
    val window = LocalActivity.current?.window ?: return
    if (Vault.isOpen) DisposableEffect(window) {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

/** Asks the phone whether its owner is there: finger, face, or the code of the lock screen. */
object Owner {
    /** Set by the activity: up to Android 10 the lock screen is a window of its own, with an answer. */
    internal var launch: ((Intent) -> Unit)? = null
    private var waiting: CancellableContinuation<String?>? = null
    internal fun answered(result: Int) { waiting?.takeIf { it.isActive }?.resume(if (result == Activity.RESULT_OK) null else ""); waiting = null }
    /** Tests have no finger. */
    internal var stub: (() -> String?)? = null

    /** Nothing when it's the owner, otherwise what to say, which is "" when they changed their mind. */
    suspend fun prove(activity: Activity): String? {
        stub?.let { return it() }
        val guard = activity.getSystemService(KeyguardManager::class.java)
        if (!guard.isDeviceSecure) return "Private opens with your finger, your face or the code of your phone. Set one of them up in the phone's settings first."
        return suspendCancellableCoroutine { answer ->
            if (Build.VERSION.SDK_INT < 30) {
                @Suppress("DEPRECATION") val question = guard.createConfirmDeviceCredentialIntent("Private", "Opens your private folder.")
                val launch = launch
                if (question == null || launch == null) { answer.resume(""); return@suspendCancellableCoroutine }
                waiting = answer
                launch(question)
                return@suspendCancellableCoroutine
            }
            val stop = CancellationSignal()
            answer.invokeOnCancellation { stop.cancel() }
            BiometricPrompt.Builder(activity).setTitle("Private").setSubtitle("Opens your private folder.").setAllowedAuthenticators(Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL).build()
                .authenticate(stop, activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { if (answer.isActive) answer.resume(null) }
                    override fun onAuthenticationError(code: Int, text: CharSequence) {
                        val isQuiet = code == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED || code == BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                        if (answer.isActive) answer.resume(if (isQuiet) "" else text.toString())
                    }
                })
        }
    }
}
