package com.transformer.anyformat.ui

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import com.transformer.anyformat.core.Vault

/** While Private is open, nobody takes pictures of the screen: neither the user by accident nor Android for its list of open apps. */
@Composable fun PrivateWindow() {
    val window = LocalActivity.current?.window ?: return
    if (Vault.isOpen) DisposableEffect(window) {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}
