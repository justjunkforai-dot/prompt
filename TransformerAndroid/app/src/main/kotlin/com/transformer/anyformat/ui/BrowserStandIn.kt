package com.transformer.anyformat.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/** STAND-IN for the built-in browser (helper B). Delete this file as soon as the real one is here. */
@Composable fun BrowserScreen(start: String, done: () -> Unit, download: ((String, List<String>, String?) -> Unit)? = null) =
    Box(Modifier.fillMaxSize().background(Theme.ink), Alignment.Center) { GlassButton("Done", onTap = done) }
