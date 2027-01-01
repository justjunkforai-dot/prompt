package com.transformer.anyformat.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.transformer.anyformat.core.Converter
import com.transformer.anyformat.core.FileKind
import com.transformer.anyformat.core.decodeText
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A text cut into lines without copying it: only what's on screen becomes a string of its own. */
class Lines(val text: String, val isCut: Boolean = false) {
    private var starts = IntArray(1024)
    var count = 0; private set
    /** In letters. */
    var longest = 0; private set

    init {
        var from = 0
        while (true) {
            if (count == starts.size) starts = starts.copyOf(count * 2)
            starts[count++] = from
            val end = text.indexOf('\n', from).let { if (it < 0) text.length else it }
            // A whole program in one line would take forever to lay out.
            var next = if (end - from > PIECE) from + PIECE else end + 1
            if (next < text.length && next <= end && text[next].isLowSurrogate()) next++
            longest = max(longest, min(end, next) - from)
            if (next > text.length || next == text.length && end == text.length) break
            from = next
        }
    }
    private fun end(n: Int): Int {
        var end = if (n + 1 < count) starts[n + 1] else text.length
        if (end > starts[n] && text[end - 1] == '\n') end--
        if (end > starts[n] && text[end - 1] == '\r') end--
        return end
    }
    operator fun get(n: Int): String = text.substring(starts[n], end(n))
    fun lineAt(place: Int): Int { val n = starts.binarySearch(place, 0, count); return if (n >= 0) n else -n - 2 }
    fun begins(n: Int) = starts[n]

    /** Where [words] are. */
    fun find(words: String): IntArray {
        if (words.isEmpty()) return IntArray(0)
        var found = IntArray(64)
        var used = 0
        var at = text.indexOf(words, 0, true)
        while (at >= 0 && used < 20_000) {
            if (used == found.size) found = found.copyOf(used * 2)
            found[used++] = at
            at = text.indexOf(words, at + words.length, true)
        }
        return found.copyOf(used)
    }

    companion object {
        private const val PIECE = 2000
        const val LIMIT = 24 shl 20
        /** Not on the main thread. */
        fun read(file: File): Lines {
            val size = file.length()
            var data = FileKind.readHead(file, min(size, LIMIT.toLong()).toInt().coerceAtLeast(1))
            // Don't cut a UTF-8 character in half.
            if (size > data.size) { var n = data.size; while (n > 0 && data[n - 1].toInt() and 0xC0 == 0x80) n--; if (n > 0 && data[n - 1].toInt() and 0xC0 == 0xC0) n--; data = data.copyOf(n) }
            return Lines(decodeText(data), size > LIMIT)
        }
    }
}

private val plain = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp, color = Color(0xFFE6E6E6),
    // Every line is a text of its own, and they should lie as far apart as the ones within.
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None))

/** Text of any length. [wraps]: long lines go on below, otherwise everything can be moved sideways. */
@Composable fun TextPreview(lines: Lines, finder: Finder, wraps: Boolean, room: PaddingValues) = Box(Modifier.fillMaxSize()) {
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val hits by produceState(IntArray(0), lines, finder.words) { value = IntArray(0); finder.count = 0; if (finder.words.isNotEmpty()) { delay(120); value = withContext(Dispatchers.Default) { lines.find(finder.words) }; finder.count = value.size; finder.at = 0 } }
    LaunchedEffect(hits, finder.at) { hits.getOrNull(finder.at)?.let { place -> val line = lines.lineAt(place); if (state.layoutInfo.visibleItemsInfo.none { it.index == line && it.offset > 0 && it.offset < state.layoutInfo.viewportEndOffset * 2 / 3 }) state.animateScrollToItem(line, -300) } }
    val inner = room.with(14.dp, top = if (finder.isOpen) 62.dp else 6.dp, bottom = 30.dp)
    SelectionContainer {
        if (wraps) TextLines(lines, state, finder, hits, inner, Modifier.fillMaxSize()) else BoxWithConstraints {
            val window = maxWidth
            val letter = rememberTextMeasurer().measure("0000000000", plain).size.width / 10f
            val wide = with(LocalDensity.current) { (letter * lines.longest).toDp() } + 60.dp
            Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) { TextLines(lines, state, finder, hits, inner, Modifier.width(maxOf(window, wide))) }
        }
    }
    FindBar(finder, "Find in this text", room)
    if (lines.count > 200) Scrubber({ state.firstVisibleItemIndex / (lines.count - 1f) }, { state.isScrollInProgress }, room, { "Line ${state.firstVisibleItemIndex + 1}" }) { part -> scope.launch { state.scrollToItem((part * (lines.count - 1)).toInt()) } }
}

@Composable private fun TextLines(lines: Lines, state: LazyListState, finder: Finder, hits: IntArray, room: PaddingValues, modifier: Modifier) = LazyColumn(modifier, state, room) {
    if (lines.isCut) item("cut", "note") { Text("Showing the first ${Lines.LIMIT shr 20} MB", Modifier.padding(bottom = 10.dp), style = Type.footnote, color = Theme.second) }
    items(lines.count, contentType = { "line" }) { n ->
        val words = finder.words
        val chosen = hits.getOrNull(finder.at)?.takeIf { lines.lineAt(it) == n }?.minus(lines.begins(n)) ?: -1
        val text = remember(lines, n, words, chosen) { marked(lines[n], words, chosen) }
        // An empty line can't be chosen, but it still has to be as high as the others.
        Text(text, Modifier.fillMaxWidth(), style = plain)
    }
}

/** Marks what was searched for; [chosen] is where the current one begins. */
fun marked(line: String, words: String, chosen: Int = -1): AnnotatedString {
    if (words.isEmpty() || !line.contains(words, true)) return AnnotatedString(line)
    return buildAnnotatedString {
        var from = 0
        while (true) {
            val at = line.indexOf(words, from, true)
            if (at < 0) break
            append(line, from, at)
            withStyle(if (at == chosen) SpanStyle(Color.Black, background = Color.White) else SpanStyle(Color.White, background = Color.White.copy(0.26f))) { append(line, at, at + words.length) }
            from = at + words.length
        }
        append(line, from, line.length)
    }
}

/** Any file as bytes, however big: only the pieces around the screen are read. */
@Composable fun HexPreview(file: File, room: PaddingValues) {
    val size = remember(file) { file.length() }
    if (size == 0L) return Notice(Thumbs.symbol(FileKind.OTHER), "This file is empty", Modifier.padding(room))
    var isClosed by remember(file) { mutableStateOf(false) }
    if (isClosed) return Notice(Thumbs.symbol(FileKind.OTHER), "This file couldn't be read.", Modifier.padding(room))
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val state = rememberLazyListState()
        val scope = rememberCoroutineScope()
        val width = if (maxWidth > 640.dp) 16 else 8
        val inner = room.with(14.dp, top = 6.dp)
        val rows = min((size + width - 1) / width, Int.MAX_VALUE.toLong()).toInt()
        val blocks = remember(file) { mutableStateMapOf<Int, ByteArray>() }
        LaunchedEffect(file, width) {
            // Not everything that can be seen can be opened.
            val bytes = try { RandomAccessFile(file, "r") } catch (_: IOException) { isClosed = true; return@LaunchedEffect }
            bytes.use { source ->
                snapshotFlow { state.firstVisibleItemIndex.toLong() * width / BLOCK }.collect { first ->
                    val near = (first - 1..first + 1).filter { it >= 0 && it * BLOCK < size }.map { it.toInt() }
                    blocks.keys.filter { it !in near }.forEach { blocks.remove(it) }
                    for (n in near.sortedByDescending { it == first.toInt() }) if (n !in blocks) blocks[n] = withContext(Dispatchers.IO) { ByteArray(min(BLOCK.toLong(), size - n.toLong() * BLOCK).toInt()).also { source.seek(n.toLong() * BLOCK); runCatching { source.readFully(it) } } }
                }
            }
        }
        // 43 or 75 letters have to fit next to each other, also with very large letters.
        val letter = rememberTextMeasurer().measure("0000000000", plain).size.width / 10f
        val space = with(LocalDensity.current) { (maxWidth - 28.dp).toPx() }
        val fit = min(1f, space / (letter * (12 + width * 4)))
        val style = plain.copy(fontSize = plain.fontSize * fit, lineHeight = plain.lineHeight * fit)
        SelectionContainer {
            LazyColumn(Modifier.fillMaxSize(), state, inner, horizontalAlignment = Alignment.CenterHorizontally) {
                items(rows, contentType = { "row" }) { n ->
                    val at = n.toLong() * width
                    val block = blocks[(at / BLOCK).toInt()]
                    val text = remember(block, n, width) {
                        val row = if (block == null) " ".repeat(11 + width * 4) else (at % BLOCK).toInt().let { from -> Converter.hexRow(block.copyOfRange(from, min(from + width, block.size)), at, width) }
                        buildAnnotatedString { withStyle(SpanStyle(Theme.third)) { append(row, 0, min(8, row.length)) }; append(row, 8, 11 + width * 3); withStyle(SpanStyle(Color(0xFFA9B4C6))) { append(row, 11 + width * 3, row.length) } }
                    }
                    Text(text, style = style, maxLines = 1, softWrap = false)
                }
            }
        }
        if (rows > 200) Scrubber({ state.firstVisibleItemIndex / (rows - 1f) }, { state.isScrollInProgress }, room, { (state.firstVisibleItemIndex.toLong() * width).toString(16).padStart(8, '0') }) { part -> scope.launch { state.scrollToItem((part.toDouble() * (rows - 1)).toInt()) } }
    }
}
private const val BLOCK = 65536
