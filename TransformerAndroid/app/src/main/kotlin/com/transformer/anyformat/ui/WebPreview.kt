package com.transformer.anyformat.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color as Paint
import android.graphics.Typeface
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.transformer.anyformat.core.App
import java.io.File

/** What to show in a web view: finished HTML, or a page on the phone with whatever lies next to it. */
sealed interface WebPageOf { data class Text(val html: String, /** Transparent, for pictures. */ val isClear: Boolean = false) : WebPageOf; data class Local(val file: File) : WebPageOf }

/** Documents as pages. Without scripts and without the internet: a file shouldn't tell anybody that it was opened. */
@SuppressLint("SetJavaScriptEnabled") @Composable fun WebPreview(page: WebPageOf, finder: Finder, room: PaddingValues) {
    val context = LocalContext.current
    val web = remember(page) {
        WebView(context).apply {
            settings.apply {
                javaScriptEnabled = false
                blockNetworkLoads = true
                allowContentAccess = false
                // Only for pages that have their pictures next to them.
                allowFileAccess = page is WebPageOf.Local
                builtInZoomControls = true
                displayZoomControls = false
                useWideViewPort = true
                loadWithOverviewMode = true
                textZoom = (100 * context.resources.configuration.fontScale).toInt()
            }
            setBackgroundColor(if (page is WebPageOf.Text && page.isClear) Paint.TRANSPARENT else Paint.WHITE)
            webViewClient = object : WebViewClient() {
                /** Links open in the phone's browser instead of replacing the document. */
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (request.url.scheme in setOf("http", "https", "mailto", "tel")) outside(request.url)
                    return true
                }
            }
            setFindListener { at, count, _ -> finder.count = count; if (count > 0) finder.at = at }
            when (page) { is WebPageOf.Text -> loadDataWithBaseURL(null, page.html, "text/html", "utf-8", null); is WebPageOf.Local -> loadUrl(Uri.fromFile(page.file).toString()) }
        }
    }
    DisposableEffect(web) { onDispose { web.stopLoading(); web.destroy() } }
    LaunchedEffect(web, finder.words) { if (finder.words.isEmpty()) { web.clearMatches(); finder.count = 0 } else web.findAllAsync(finder.words) }
    var shown by remember(web) { mutableIntStateOf(0) }
    LaunchedEffect(web, finder.at) { if (finder.count > 0 && finder.at != shown) { web.findNext(finder.at == (shown + 1) % finder.count); shown = finder.at } }
    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height(room.calculateTopPadding() + if (finder.isOpen) 56.dp else 0.dp))
        AndroidView({ web }, Modifier.weight(1f).fillMaxWidth())
        // White paper doesn't go under the bars: their glass would be hard to read.
        Spacer(Modifier.height((room.calculateBottomPadding() - 16.dp).coerceAtLeast(0.dp)))
    }
    FindBar(finder, "Find in this document", room)
}
internal fun outside(link: Uri) { runCatching { App.context.startActivity(Intent(Intent.ACTION_VIEW, link).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { Library.fail("There's no app on this phone for this link.") } }

/** All the letters of a font, and how they look in a text. A file can have several of them. */
@Composable fun FontPreview(faces: List<Typeface>, name: String, room: PaddingValues) = SelectionContainer {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(room.with(22.dp, top = 8.dp)), Arrangement.spacedBy(44.dp), Alignment.CenterHorizontally) {
        for ((n, face) in faces.withIndex()) Column(Modifier.widthIn(max = 720.dp).fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
            val family = remember(face) { FontFamily(face) }
            @Composable fun Line(text: String, size: Int) = Text(text, style = TextStyle(fontFamily = family, fontSize = size.sp, lineHeight = (size * 1.4f).sp))
            Text(if (faces.size == 1) name else "$name, ${n + 1} of ${faces.size}", style = Type.footnote, color = Theme.second)
            Line("Aa Bb Cc", 66)
            Line("ABCDEFGHIJKLM\nNOPQRSTUVWXYZ\nabcdefghijklm\nnopqrstuvwxyz\n0123456789 !?&@#%()", 26)
            for (size in listOf(12, 16, 20, 28, 40)) Line("The quick brown fox jumps over the lazy dog", size)
        }
    }
}
