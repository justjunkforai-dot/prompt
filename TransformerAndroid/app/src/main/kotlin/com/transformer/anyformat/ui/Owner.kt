package com.transformer.anyformat.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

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
