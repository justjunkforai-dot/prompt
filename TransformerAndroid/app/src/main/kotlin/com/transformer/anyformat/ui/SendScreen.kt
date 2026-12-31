package com.transformer.anyformat.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.transformer.anyformat.core.App
import com.transformer.anyformat.core.Dots
import com.transformer.anyformat.core.Paths
import com.transformer.anyformat.core.WebDesk
import java.net.InetAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Runs the web server for as long as its screen is open, and knows what goes on there. */
@Stable class DeskModel {
    var address by mutableStateOf<InetAddress?>(null); private set
    var port by mutableStateOf<Int?>(null); private set
    var code by mutableStateOf(""); private set
    val moves = mutableStateListOf<WebDesk.Move>()
    var arrived by mutableIntStateOf(0); private set
    var isJoined by mutableStateOf(false); private set
    /** How many wrong codes are still allowed, once there was one. */
    var left by mutableStateOf<Int?>(null); private set
    var problem by mutableStateOf<String?>(null); private set
    private var desk: WebDesk? = null
    private var isResting = false

    val link: String? get() = address?.let { host -> port?.let { "http://${host.hostAddress}:$it" } }

    /** With a new code. Browsers that knew the old one have to ask again. */
    fun start() {
        desk?.let(::shut)
        left = null; problem = null; port = null; isJoined = false
        moves.clear()
        lateinit var new: WebDesk
        new = WebDesk(Paths.documents) { event -> App.scope.launch(Dispatchers.Main) { if (desk === new) heard(event) } }
        desk = new
        code = new.code
        open()
    }
    fun stop() { desk?.let(::shut); desk = null }
    /** Nobody should have to remember that something is still open behind the other apps. */
    fun pause() { isResting = true; desk?.let(::shut) }
    fun resume() { isResting = false; open() }

    /** The Wi-Fi can come and go, and give the phone another address. */
    suspend fun look() {
        val now = withContext(Dispatchers.IO) { find() }
        if (now == address) return
        address = now
        port = null
        desk?.let(::shut)
        open()
    }
    private fun open() {
        val desk = desk ?: return
        val host = address ?: return
        if (!isResting && left != 0) App.scope.launch(line) { desk.open(host) }
    }
    private fun shut(desk: WebDesk) { App.scope.launch(line) { desk.close() } }

    private fun heard(event: WebDesk.Event) { when (event) {
        is WebDesk.Event.Ready -> { port = event.port; problem = null }
        is WebDesk.Event.Failed -> problem = event.text
        WebDesk.Event.Joined -> { isJoined = true; left = null }
        is WebDesk.Event.WrongCode -> left = event.left
        is WebDesk.Event.Moving -> moves.indexOfFirst { it.id == event.move.id }.let { if (it >= 0) moves[it] = event.move else moves += event.move }
        is WebDesk.Event.Moved -> moves.removeAll { it.id == event.id }
        is WebDesk.Event.Arrived -> { arrived++; Library.arrived(event.file) }
    } }

    companion object {
        /** Closing and opening have to stay in order. */
        private val line = Dispatchers.IO.limitedParallelism(1)
        /** Tests have no Wi-Fi. */
        internal var stub: (() -> InetAddress?)? = null
        private fun find() = stub.let { if (it != null) it() else WebDesk.address() }
    }
}

/** Shows where a computer in the same Wi-Fi finds the files. */
@Composable fun SendScreen(leave: () -> Unit) {
    val model = remember { DeskModel() }
    DisposableEffect(Unit) { model.start(); Awake.set("desk", true); onDispose { model.stop(); Awake.set("desk", false) } }
    LifecycleStartEffect(Unit) { model.resume(); onStopOrDispose { model.pause() } }
    LaunchedEffect(Unit) { while (true) { model.look(); delay(2000) } }
    Frame("Send to a computer", leave, word = "Done") { room ->
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val lies = maxHeight < 520.dp && maxWidth > 600.dp
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(room.with(20.dp, top = 8.dp)), Arrangement.spacedBy(18.dp), Alignment.CenterHorizontally) {
                val link = model.link
                val problem = model.problem
                when {
                    problem != null -> DeskNotice(Icons.Rounded.WifiOff, problem, "Try again", model::start)
                    model.left == 0 -> DeskNotice(Icons.Rounded.Lock, "Somebody entered too many wrong codes, so the connection was closed.", "Start again", model::start)
                    link != null -> if (lies) Row(Modifier.widthIn(max = 900.dp).fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { Address(link, Modifier.weight(1f)); Code(model, Modifier.weight(1f)) }
                        else Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), Arrangement.spacedBy(18.dp)) { Address(link, Modifier.fillMaxWidth()); Code(model, Modifier.fillMaxWidth()) }
                    model.address == null -> DeskNotice(Icons.Rounded.WifiOff, "Connect this phone to the same Wi-Fi as your computer.", null) {}
                    else -> CircularProgressIndicator(Modifier.padding(top = 80.dp).size(30.dp), Color.White, 2.5.dp, Color.White.copy(0.12f))
                }
                Moves(model)
                Text("It works as long as this screen is open. The computer sees what's in the Files tab, but never what's in Private. What's sent isn't encrypted on its way, so only use it in a Wi-Fi you trust.",
                    Modifier.widthIn(max = 560.dp), style = Type.footnote, color = Theme.second, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable private fun Address(link: String, modifier: Modifier) = Column(modifier.pane(24.dp).padding(18.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
    var isCopied by remember { mutableStateOf(false) }
    LaunchedEffect(isCopied) { if (isCopied) { delay(1200); isCopied = false } }
    Text("Open this address in the browser of your computer", style = Type.subheadline, color = Theme.second, textAlign = TextAlign.Center)
    val style = Type.title2.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
    Box(Modifier.fillMaxWidth().tap { App.context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Address", link)); Feel.tick(); isCopied = true }.testTag("desk-address").heightIn(min = 44.dp), Alignment.Center) {
        Text(if (isCopied) "Copied" else link, style = style, maxLines = 1, autoSize = fitting(style))
    }
    val dots = remember(link) { Dots.code(link) }
    Canvas(Modifier.background(Color.White, RoundedCornerShape(22.dp)).padding(18.dp).size(160.dp).semantics { contentDescription = "QR code with the address" }) {
        val step = size.width / dots.size
        // A little larger than they are, or thin lines would shine through between them.
        for ((y, row) in dots.withIndex()) for (x in row.indices) if (row[x]) drawRect(Color.Black, Offset(x * step, y * step), Size(step + 0.6f, step + 0.6f))
    }
}

@Composable private fun Code(model: DeskModel, modifier: Modifier) = Column(modifier.pane(24.dp).padding(18.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
    Text("and enter this code there", style = Type.subheadline, color = Theme.second)
    val style = Type.title2.copy(fontSize = 44.sp, lineHeight = 52.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
    Text("${model.code.take(3)} ${model.code.drop(3)}", Modifier.testTag("desk-code").semantics { contentDescription = model.code.toList().joinToString(" ") }, style = style, maxLines = 1, autoSize = fitting(style))
    model.left?.let { Text(if (it == 1) "That wasn't right. One more try is left." else "That wasn't right. $it more tries are left.", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Type.footnote, color = Theme.second, textAlign = TextAlign.Center) }
    if (model.isJoined) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Rounded.CheckCircle, null, Modifier.size(20.dp), Color.White)
        Text("A computer is connected", style = Type.subheadline.copy(fontWeight = FontWeight.Medium))
    }
}

@Composable private fun Moves(model: DeskModel) {
    if (model.moves.isEmpty() && model.arrived == 0) return
    Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().animateContentSize(Motion.snappy()).pane(18.dp).padding(16.dp), Arrangement.spacedBy(12.dp)) {
        for (move in model.moves) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (move.isComing) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward, if (move.isComing) "Coming" else "Going", Modifier.size(18.dp), Color.White)
                Text(move.name, style = Type.subheadline, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            }
            LinearProgressIndicator({ move.part.toFloat().coerceIn(0f, 1f) }, Modifier.fillMaxWidth().height(4.dp), Color.White, Color.White.copy(0.18f), gapSize = 0.dp, drawStopIndicator = {})
        }
        if (model.arrived > 0) Text(if (model.arrived == 1) "1 file has arrived" else "${model.arrived} files have arrived", style = Type.subheadline.copy(fontWeight = FontWeight.Medium))
    }
}

@Composable private fun DeskNotice(icon: ImageVector, text: String, button: String?, onTap: () -> Unit) = Column(Modifier.widthIn(max = 420.dp).padding(vertical = 40.dp), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
    Box(Modifier.size(96.dp).pane(28.dp), Alignment.Center) { SilverIcon(icon, 40.dp) }
    Text(text, style = Type.body, textAlign = TextAlign.Center)
    button?.let { SilverButton(it, onTap = onTap) }
}
