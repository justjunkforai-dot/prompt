package com.transformer.anyformat.ui

import android.graphics.Bitmap
import java.io.File

/** Apps for phones hide their pictures in a format of their own. */
internal fun appIcon(file: File, side: Int): Bitmap? = null
/** While Private is open, nobody takes pictures of the window. */
@androidx.compose.runtime.Composable fun PrivateWindow() = com.transformer.anyformat.pc.Desk.hides(com.transformer.anyformat.core.Vault.isOpen)
