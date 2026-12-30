package com.transformer.anyformat.core

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.Printed
import android.view.View
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import java.io.File
import java.util.Base64
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** The phone's web engine, without a screen: it prints pages and draws SVG. Nothing comes from the internet, no scripts run. */
object WebRenderer {
    /** Some phones have none, and it's gone for a moment while it gets an update. */
    val isThere: Boolean get() = App.hasPhone && runCatching { WebView.getCurrentWebViewPackage() != null }.getOrDefault(false)

    private suspend fun <T> opened(width: Int, height: Int, folder: File?, start: (WebView) -> Unit, body: suspend (WebView) -> T): T = withContext(Dispatchers.Main) {
        val finished = CompletableDeferred<Unit>()
        val web = try { WebView(App.context) } catch (_: RuntimeException) { throw AppError("This needs “Android System WebView”, which isn't installed on this phone.") }
        try {
            web.settings.apply { javaScriptEnabled = false; blockNetworkLoads = true; allowFileAccess = folder != null; allowContentAccess = false; useWideViewPort = true; loadWithOverviewMode = true }
            web.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) { finished.complete(Unit) }
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { finished.completeExceptionally(AppError("This document is too large to open on this phone.")); return true }
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                /** Only the page itself and what lies next to it. */
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val url = request.url
                    val isFine = url.scheme == "data" || url.scheme == "about" || url.scheme == "file" && folder != null && File(url.path ?: "").canonicalPath.startsWith(folder.canonicalPath + "/")
                    return if (isFine) null else WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
            }
            web.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            web.setBackgroundColor(Color.TRANSPARENT)
            web.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            web.layout(0, 0, width, height)
            start(web)
            try { withTimeout(90_000) { finished.await() } } catch (_: TimeoutCancellationException) { throw AppError("Opening this document took too long.") }
            // "Finished" means loaded. Until it's drawn, too, takes a moment longer.
            val drawn = CompletableDeferred<Unit>()
            web.postVisualStateCallback(1, object : WebView.VisualStateCallback() { override fun onComplete(id: Long) { drawn.complete(Unit) } })
            withTimeoutOrNull(1500) { drawn.await() }
            delay(200)
            body(web)
        } finally { web.stopLoading(); web.destroy() }
    }

    suspend fun pdf(file: File, target: File) {
        val folder = file.absoluteFile.parentFile!!
        opened(1000, 1414, folder, { it.loadUrl(Uri.fromFile(file).toString()) }) { print(it, target) }
    }

    private suspend fun print(web: WebView, target: File) {
        val failure = AppError("This document couldn't be drawn.")
        val adapter = web.createPrintDocumentAdapter("document")
        val look = PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).setResolution(PrintAttributes.Resolution("pdf", "pdf", 600, 600)).setMinMargins(PrintAttributes.Margins(390, 390, 390, 390)).setColorMode(PrintAttributes.COLOR_MODE_COLOR).build()
        val signal = CancellationSignal()
        val descriptor = withContext(Dispatchers.IO) { ParcelFileDescriptor.open(target, ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE) }
        try {
            adapter.onStart()
            val laid = CompletableDeferred<Boolean>()
            val written = CompletableDeferred<Boolean>()
            withTimeout(120_000) {
                adapter.onLayout(null, look, signal, Printed.laidOut(laid::complete), null)
                if (!laid.await()) throw failure
                adapter.onWrite(arrayOf(PageRange.ALL_PAGES), descriptor, signal, Printed.written(written::complete))
                if (!written.await()) throw failure
            }
        } catch (_: TimeoutCancellationException) { throw failure } catch (_: LinkageError) { throw failure } finally { signal.cancel(); runCatching { adapter.onFinish() }; descriptor.close() }
        if (target.length() < 500) throw failure
    }

    suspend fun svg(file: File): Bitmap {
        val data = file.readBytes().let { if (it.size > 2 && it[0] == 0x1F.toByte() && it[1] == 0x8B.toByte()) java.util.zip.GZIPInputStream(it.inputStream()).readBytes() else it }
        val root = XNode.parse(data)
        if (root?.name != "svg") throw AppError("This SVG drawing is damaged.")
        if (!isThere) throw AppError("This needs “Android System WebView”, which isn't installed on this phone.")
        fun number(s: String?) = if (s == null || '%' in s) null else s.trim().takeWhile { it.isDigit() || it == '.' }.toDoubleOrNull()
        val box = root["viewBox"].orEmpty().split(' ', ',').mapNotNull { it.toDoubleOrNull() }
        val width = number(root["width"]) ?: box.getOrNull(2) ?: 300.0
        val height = number(root["height"]) ?: box.getOrNull(3) ?: 300.0
        if (width <= 0 || height <= 0) throw AppError("This SVG drawing is empty.")
        val scale = 2048 / maxOf(width, height)
        val w = maxOf(1, ceil(width * scale).roundToInt())
        val h = maxOf(1, ceil(height * scale).roundToInt())
        val html = "<html><head><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"/><style>html,body{margin:0;background:transparent}img{display:block;width:100vw;height:100vh}</style></head><body><img src=\"data:image/svg+xml;base64,${Base64.getEncoder().encodeToString(data)}\"/></body></html>"
        return opened(w, h, null, { it.loadDataWithBaseURL(null, html, "text/html", "utf-8", null) }) { web ->
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            // The first look can come too early and find nothing.
            for (turn in 1..8) { web.draw(Canvas(bitmap)); if (!isEmpty(bitmap)) break; delay(150L * turn) }
            bitmap
        }
    }
    private fun isEmpty(bitmap: Bitmap): Boolean { val small = Bitmap.createScaledBitmap(bitmap, 64, 64, true); val p = IntArray(64 * 64); small.getPixels(p, 0, 64, 0, 0, 64, 64); return p.all { it == 0 } }
}
