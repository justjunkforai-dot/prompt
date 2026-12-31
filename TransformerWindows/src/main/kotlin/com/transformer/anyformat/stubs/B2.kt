package com.transformer.anyformat.ui
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
@Composable fun BrowserScreen(start: String, done: () -> Unit, download: ((url: String, media: List<String>, title: String?) -> Unit)? = null) {}
fun addressOf(text: String): String = text
@Composable fun WebPreview(page: WebPageOf, finder: Finder, room: PaddingValues) {}
internal fun outside(link: android.net.Uri) {}
