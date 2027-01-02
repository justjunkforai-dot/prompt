package com.transformer.anyformat.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.View
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.NoAccounts
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.transformer.anyformat.core.Browser

/** A small browser for signing in, and for pages whose video only shows up once it plays. It fills whatever it's put into. */
@Composable fun BrowserScreen(start: String, done: () -> Unit, download: ((url: String, media: List<String>, title: String?) -> Unit)? = null) {
    val context = LocalContext.current
    val model = remember { BrowserModel(context) }
    DisposableEffect(model) { onDispose { model.end() } }
    LaunchedEffect(model) { model.go(start) }
    BackHandler { if (model.film != null) model.leaveFilm() else if (model.canGoBack) model.web.goBack() else done() }

    Column(Modifier.named().fillMaxSize().background(Theme.ink).windowInsetsPadding(WindowInsets.safeDrawing)) {
        AddressRow(model, done)
        Box(Modifier.fillMaxWidth().height(2.dp).drawBehind { if (model.isLoading) drawRect(Color.White.copy(0.85f), size = Size(size.width * model.part, size.height)) })
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView({ model.web }, Modifier.fillMaxSize())
            model.problem?.let { Notice(Icons.Rounded.WifiOff, it, Modifier.background(Theme.ink), "This page didn't open") { GlassButton("Try again") { model.go(model.wanted) } } }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).glass(30.dp, smoked = true).padding(8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
            IconTap(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = if (model.canGoBack) Color.White else Theme.third, enabled = model.canGoBack) { model.web.goBack() }
            IconTap(Icons.AutoMirrored.Rounded.ArrowForward, "Forward", tint = if (model.canGoForward) Color.White else Theme.third, enabled = model.canGoForward) { model.web.goForward() }
            if (download != null) SilverButton(if (model.media.isEmpty()) "Download" else "Download (${model.media.size} found)", Modifier.weight(1f).semantics { contentDescription = "Download" }, Icons.Rounded.Download) { model.page().let { download(it.first, it.second, it.third) } }
            else SilverButton("Done", Modifier.weight(1f), onTap = done)
        }
    }
    // A video that asked for the whole screen.
    model.film?.let { film -> AndroidView({ film }, Modifier.fillMaxSize().background(Color.Black)) }
}

@Composable private fun AddressRow(model: BrowserModel, done: () -> Unit) = Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
    val focus = LocalFocusManager.current
    var field by remember { mutableStateOf(TextFieldValue()) }
    var isTyping by remember { mutableStateOf(false) }
    LaunchedEffect(model.address, isTyping) { if (!isTyping) field = TextFieldValue(model.address) }
    IconTap(Icons.Rounded.Close, "Close the browser", onTap = done)
    BasicTextField(field, { field = it }, Modifier.weight(1f).testTag("address").onFocusChanged {
        // Tapping the address selects it, so that typing replaces it.
        if (it.isFocused && !isTyping) field = field.copy(selection = TextRange(0, field.text.length))
        isTyping = it.isFocused
    }, textStyle = Type.subheadline.copy(color = Color.White), cursorBrush = SolidColor(Color.White), singleLine = true,
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, false, KeyboardType.Uri, ImeAction.Go), keyboardActions = KeyboardActions(onGo = { val text = field.text; focus.clearFocus(); model.go(text) })) { inner ->
        Box(Modifier.pane(21.dp).heightIn(min = 42.dp).padding(horizontal = 15.dp, vertical = 8.dp), Alignment.CenterStart) {
            if (field.text.isEmpty()) Text("Address or search", style = Type.subheadline, color = Theme.third, maxLines = 1)
            inner()
        }
    }
    IconTap(if (model.isLoading) Icons.Rounded.Close else Icons.Rounded.Refresh, if (model.isLoading) "Stop" else "Reload") { if (model.isLoading) model.web.stopLoading() else model.web.reload() }
    Box {
        var isOpen by remember { mutableStateOf(false) }
        IconTap(Icons.Rounded.MoreHoriz, "More") { isOpen = true }
        GlassMenu(isOpen, { isOpen = false }) { MenuItem("Sign out everywhere", Icons.Rounded.NoAccounts, danger = true) { isOpen = false; Browser.signOutEverywhere(); model.web.reload() } }
    }
}

/** Where typed text leads: to an address, or to a search. */
fun addressOf(text: String): String {
    val words = text.trim()
    return if ("://" in words) words else if ("." in words && " " !in words) "https://$words" else "https://duckduckgo.com/?q=" + Uri.encode(words)
}

@SuppressLint("SetJavaScriptEnabled") @Stable class BrowserModel(context: Context) {
    var address by mutableStateOf("")
        private set
    var part by mutableFloatStateOf(0f)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var canGoBack by mutableStateOf(false)
        private set
    var canGoForward by mutableStateOf(false)
        private set
    /** Sound and video files the page has loaded so far. */
    val media = mutableStateListOf<String>()
    var problem by mutableStateOf<String?>(null)
        private set
    /** The view of a video that fills the screen. */
    var film by mutableStateOf<View?>(null)
        private set
    private var filmEnds: WebChromeClient.CustomViewCallback? = null
    /** The last address asked for, which is all there is when it didn't open. */
    var wanted = ""
        private set
    private var hasFailed = false

    val web = WebView(context).apply {
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            userAgentString = Browser.agent
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            allowFileAccess = false
            allowContentAccess = false
        }
        setBackgroundColor(android.graphics.Color.WHITE)
        CookieManager.getInstance().let { it.setAcceptCookie(true); it.setAcceptThirdPartyCookies(this, true) }
        // Only what the page itself says is a download; most of it is a file the downloader fetches better.
        setDownloadListener { url, _, _, _, _ -> tell(url) }
    }

    init {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addWebMessageListener(web, "transformerMedia", setOf("*")) { _, message, _, _, _ -> message.data?.let(::tell) }
            WebViewCompat.addDocumentStartJavaScript(web, WATCHER, setOf("*"))
        }
        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String, icon: Bitmap?) { media.clear(); hasFailed = false; problem = null; isLoading = true; note(url); look() }
            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) { note(url); look() }
            override fun onPageFinished(view: WebView, url: String) {
                isLoading = false
                look()
                CookieManager.getInstance().flush()
                // Old web views can't put scripts into frames before they start.
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) view.evaluateJavascript(ONCE) { found -> links.findAll(found.orEmpty().replace("\\/", "/").replace("\\u0026", "&")).forEach { tell(it.value) } }
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (!request.isForMainFrame) return
                hasFailed = true
                problem = when (error.errorCode) {
                    ERROR_HOST_LOOKUP -> "There's nothing at this address, or this phone has no internet right now."
                    ERROR_CONNECT, ERROR_TIMEOUT -> "The site doesn't answer."
                    else -> error.description?.toString() ?: "There's nothing at this address, or it isn't allowed to open."
                }
            }
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                if (request.url.scheme?.startsWith("http") == true) {
                    // Another name can only be told before a page is asked for.
                    if (!request.isForMainFrame || view.settings.userAgentString == Browser.agentFor(request.url.toString())) return false
                    load(request.url.toString(), mapOf("Referer" to (view.url ?: "")).filterValues { it.startsWith("http") })
                    return true
                }
                // Addresses for apps. Pages often name a page for those who don't have the app.
                val instead = runCatching { Intent.parseUri(request.url.toString(), Intent.URI_INTENT_SCHEME).getStringExtra("browser_fallback_url") }.getOrNull()
                if (request.isForMainFrame && instead?.startsWith("http") == true) load(instead)
                return true
            }
            /** Not on the main thread. Sign-ins often live on other hosts than the page, so every frame counts. */
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url
                val isFrame = request.isForMainFrame || request.requestHeaders["Accept"]?.startsWith("text/html") == true
                if (isFrame || isMedia(url.toString())) view.post { if (isFrame) url.host?.let(Browser::visited); if (isMedia(url.toString())) tell(url.toString()) }
                return null
            }
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { problem = "This page used up all memory."; return true }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, percent: Int) { part = percent / 100f; isLoading = percent < 100 }
            /** Links that want a new window open here instead. */
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, result: Message): Boolean {
                // An empty window, which some pages fill in later, would only wipe out the page you're on: a helper finds out where it leads.
                val helper = WebView(view.context)
                helper.settings.userAgentString = Browser.agent
                helper.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(small: WebView, request: WebResourceRequest): Boolean {
                        if (request.url.scheme?.startsWith("http") == true) load(request.url.toString())
                        small.post { small.destroy() }
                        return true
                    }
                }
                (result.obj as WebView.WebViewTransport).webView = helper
                result.sendToTarget()
                return true
            }
            override fun onShowCustomView(view: View, callback: CustomViewCallback) { film = view; filmEnds = callback }
            override fun onHideCustomView() { film = null; filmEnds = null }
            override fun onShowFileChooser(view: WebView, answer: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                Pick.files(params.acceptTypes.filter { '/' in it }.toTypedArray().ifEmpty { arrayOf("*/*") }) { answer.onReceiveValue(it.toTypedArray()) }
                return true
            }
        }
    }

    private fun tell(url: String) { if (url.startsWith("http") && url !in media && media.size < 200) media += url }
    private fun note(url: String) {
        if (url.startsWith("http")) { address = url; Uri.parse(url).host?.let(Browser::visited) }
    }
    private fun look() { canGoBack = web.canGoBack(); canGoForward = web.canGoForward() }

    fun go(text: String) {
        if (text.isBlank()) return
        wanted = addressOf(text)
        problem = null
        address = wanted
        load(wanted)
    }
    private fun load(url: String, headers: Map<String, String> = emptyMap()) {
        Browser.agentFor(url).let { if (web.settings.userAgentString != it) web.settings.userAgentString = it }
        web.loadUrl(url, headers)
    }
    fun leaveFilm() { filmEnds?.onCustomViewHidden(); film = null }
    /** (address, media the page loaded, page title) */
    fun page(): Triple<String, List<String>, String?> {
        val url = web.url
        return if (!hasFailed && url?.startsWith("http") == true) Triple(url, media.toList(), web.title) else Triple(wanted, emptyList(), null)
    }
    fun end() { CookieManager.getInstance().flush(); leaveFilm(); web.stopLoading(); web.destroy() }

    companion object {
        private val kinds = Regex("\\.(m3u8|mpd|mp4|m4v|webm|mov|mp3|m4a)(\\?|#|$)", RegexOption.IGNORE_CASE)
        private val links = Regex("https?://[^\"\\\\\\s,]+")
        fun isMedia(url: String) = kinds.containsMatchIn(url)

        /** Reports sound and video files as pages load them, in every frame. */
        private const val WATCHER = """
            (() => {
              const kinds = /\.(m3u8|mpd|mp4|m4v|webm|mov|mp3|m4a)(\?|#|$)/i, sent = new Set();
              const tell = url => { if (url && /^https?:/.test(url) && !sent.has(url)) { sent.add(url); transformerMedia.postMessage(url); } };
              new PerformanceObserver(list => list.getEntries().forEach(e => { if (kinds.test(e.name)) tell(e.name); })).observe({ type: 'resource', buffered: true });
              const look = () => document.querySelectorAll('video, audio, source').forEach(v => tell(v.currentSrc || v.src));
              document.addEventListener('play', look, true);
              setInterval(look, 2000);
            })();
        """
        private const val ONCE = "[...document.querySelectorAll('video, audio, source')].map(v => v.currentSrc || v.src).filter(u => /^https?:/.test(u)).join(' ')"
    }
}
