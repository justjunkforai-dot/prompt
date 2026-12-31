package com.transformer.anyformat.ui

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One sheet. The first row is the header. */
class Grid(val name: String, val rows: List<Array<String>>, val isCut: Boolean = false) {
    val columns: Int = rows.maxOfOrNull { it.size } ?: 0
    /** The longest text of every column, in letters. The beginning tells enough. */
    val letters = IntArray(columns).also { most -> for (row in rows.subList(0, min(rows.size, 400))) for ((n, cell) in row.withIndex()) most[n] = max(most[n], cell.lineSequence().maxOfOrNull { it.length } ?: 0) }
    /** Numbers stand on the right, below each other. */
    val isNumber = BooleanArray(columns) { n ->
        var numbers = 0
        var others = 0
        for (row in rows.subList(min(1, rows.size), min(rows.size, 200))) { val cell = row.getOrNull(n)?.trim().orEmpty(); if (cell.isNotEmpty()) if (looksLikeNumber(cell)) numbers++ else others++ }
        numbers > 0 && numbers >= others * 4
    }

    companion object {
        private const val MOST = 2_000_000
        private fun looksLikeNumber(cell: String) = cell.any(Char::isDigit) && cell.length < 24 && cell.all { it.isDigit() || it in " .,-+%€$£()\u00A0eE" }

        /** Whatever separates the first line best is what separates all of them. */
        fun separator(text: String): Char {
            val line = text.lineSequence().firstOrNull().orEmpty()
            return listOf(',', ';', '\t', '|').maxBy { sign -> line.count { it == sign } }
        }
        fun parse(name: String, text: String, separator: Char = separator(text)): Grid {
            val rows = ArrayList<Array<String>>()
            var row = ArrayList<String>()
            val cell = StringBuilder()
            var isQuoted = false
            var cells = 0
            var at = 0
            fun endCell() { row.add(cell.toString()); cell.setLength(0); cells++ }
            fun endRow() { endCell(); if (row.size > 1 || row[0].isNotEmpty()) rows.add(row.toTypedArray()); row = ArrayList(row.size) }
            while (at < text.length && cells < MOST) {
                val c = text[at++]
                when {
                    isQuoted -> if (c != '"') cell.append(c) else if (at < text.length && text[at] == '"') { cell.append('"'); at++ } else isQuoted = false
                    c == '"' && cell.isEmpty() -> isQuoted = true
                    c == separator -> endCell()
                    c == '\n' -> endRow()
                    c != '\r' -> cell.append(c)
                }
            }
            if (cell.isNotEmpty() || row.isNotEmpty()) endRow()
            return Grid(name, rows, at < text.length)
        }
    }
}

/** How far a table is moved sideways, for all of its rows. */
@Stable private class Sideways {
    var x by mutableFloatStateOf(0f)
    var most by mutableFloatStateOf(0f)
    val scroll = ScrollableState { by -> val before = x; x = (x - by).coerceIn(0f, most); before - x }
}

@Composable fun TablePreview(sheets: List<Grid>, finder: Finder, room: PaddingValues) {
    var chosen by remember(sheets) { mutableIntStateOf(0) }
    val top = if (finder.isOpen) 62.dp else 0.dp
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(top = room.calculateTopPadding() + top)) {
            if (sheets.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(room.with(14.dp).let { PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 8.dp) }), Arrangement.spacedBy(8.dp)) {
                for ((n, sheet) in sheets.withIndex()) Chip(sheet.name, n == chosen) { chosen = n }
            }
            val sheet = sheets[chosen.coerceAtMost(sheets.lastIndex)]
            if (sheet.rows.isEmpty()) Notice(Icons.Rounded.TableChart, "This table is empty") else GridView(sheet, finder, PaddingValues(bottom = room.calculateBottomPadding()))
        }
        FindBar(finder, "Find in this table", room)
    }
}

@Composable private fun GridView(sheet: Grid, finder: Finder, room: PaddingValues) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(512)
    val style = Type.footnote.copy(color = Color(0xFFE6E6E6))
    val strong = style.copy(fontWeight = FontWeight.SemiBold, color = Color.White)
    val faint = Type.caption.copy(color = Theme.third)
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val side = remember(sheet) { Sideways() }
    val pad = with(density) { 10.dp.toPx() }
    val letter = remember(density) { measurer.measure("0123456789abcdefghij", strong).size.width / 20f }
    val gutter = remember(sheet, density) { measurer.measure("${sheet.rows.size}", faint).size.width + pad * 2 }
    // Where every column begins, and where the last one ends.
    val edges = remember(sheet, density) { FloatArray(sheet.columns + 1).also { for (n in 0 until sheet.columns) it[n + 1] = it[n] + (sheet.letters[n] * letter * 1.04f + pad * 2).coerceIn(56 * density.density, 260 * density.density) } }
    val width = with(density) { maxWidth.toPx() }
    LaunchedEffect(edges, width) { side.most = max(0f, edges.last() + gutter - width + pad); side.x = min(side.x, side.most) }
    val high = with(density) { (Type.footnote.lineHeight.toPx() + 18.dp.toPx()).roundToInt().toDp() }
    var open by remember(sheet) { mutableStateOf<Pair<Int, Int>?>(null) }

    val hits by produceState(emptyList<Pair<Int, Int>>(), sheet, finder.words) {
        value = emptyList()
        finder.count = 0
        if (finder.words.isNotEmpty()) {
            delay(120)
            val words = finder.words
            value = withContext(Dispatchers.Default) { sheet.rows.asSequence().flatMapIndexed { r, row -> row.asSequence().mapIndexedNotNull { c, cell -> if (cell.contains(words, true)) r to c else null } }.take(20_000).toList() }
            finder.count = value.size
            finder.at = 0
        }
    }
    val hit = hits.getOrNull(finder.at)
    LaunchedEffect(hit) {
        val (row, column) = hit ?: return@LaunchedEffect
        if (row > 0 && list.layoutInfo.visibleItemsInfo.none { it.index == row - 1 && it.offset < list.layoutInfo.viewportEndOffset * 2 / 3 }) list.animateScrollToItem(row - 1, -200)
        val left = edges[column]
        val right = edges[column + 1]
        if (left < side.x || right > side.x + width - gutter) side.scroll.animateScrollBy(max(0f, left - pad * 2) - side.x)
    }

    @Composable fun Line(n: Int, isHead: Boolean) {
        val cells = sheet.rows[n]
        val texts = remember(sheet, n, density) { arrayOfNulls<TextLayoutResult>(cells.size) }
        val number = remember(sheet, n, density) { if (isHead) null else measurer.measure("$n", faint) }
        val marks = remember(hits, n) { if (hits.isEmpty()) emptyList() else hits.binarySearch { it.first.compareTo(n) }.let { at -> if (at < 0) emptyList() else { var from = at; while (from > 0 && hits[from - 1].first == n) from--; hits.subList(from, hits.size).takeWhile { it.first == n }.map { it.second } } } }
        Spacer(Modifier.fillMaxWidth().height(high)
            .semantics { contentDescription = cells.joinToString(", ").take(400); onClick("Read") { open = n to 0; true } }
            .pointerInput(sheet, n) { detectTapGestures { at -> if (at.x > gutter) { val x = at.x - gutter + side.x; val column = edges.indexOfLast { it <= x }; if (column in cells.indices && cells[column].isNotEmpty()) open = n to column } } }
            .drawBehind {
                if (isHead) drawRect(Color(0xFF1D1F23)) else if (n % 2 == 0) drawRect(Color.White.copy(0.028f))
                clipRect(left = gutter) {
                    var column = edges.binarySearch(side.x).let { if (it >= 0) it else -it - 2 }.coerceAtLeast(0)
                    while (column < cells.size) {
                        val left = gutter + edges[column] - side.x
                        if (left > size.width) break
                        val wide = edges[column + 1] - edges[column]
                        if (column in marks) drawRect(Color.White.copy(if (hit?.first == n && hit.second == column) 0.42f else 0.16f), Offset(left, 0f), Size(wide, size.height))
                        if (cells[column].isNotEmpty()) {
                            val text = texts[column] ?: measurer.measure(cells[column].take(300).replace('\n', ' '), if (isHead) strong else style, TextOverflow.Ellipsis, softWrap = false, maxLines = 1, constraints = Constraints(maxWidth = (wide - pad * 2).toInt().coerceAtLeast(1))).also { texts[column] = it }
                            drawText(text, topLeft = Offset(if (sheet.isNumber[column]) left + wide - pad - text.size.width else left + pad, (size.height - text.size.height) / 2))
                        }
                        drawRect(Color.White.copy(0.07f), Offset(left + wide - 1, 0f), Size(1f, size.height))
                        column++
                    }
                }
                // The numbers of the rows stay where they are.
                drawRect(if (isHead) Color(0xFF1D1F23) else Color(0xFF141518), size = Size(gutter, size.height))
                number?.let { drawText(it, topLeft = Offset(gutter - pad - it.size.width, (size.height - it.size.height) / 2)) }
                drawRect(Color.White.copy(0.13f), Offset(gutter - 1, 0f), Size(1f, size.height))
                if (isHead) drawRect(Color.White.copy(0.16f), Offset(0f, size.height - 1), Size(size.width, 1f))
            })
    }
    Column(Modifier.fillMaxSize().scrollable(side.scroll, Orientation.Horizontal)) {
        Line(0, true)
        LazyColumn(Modifier.fillMaxSize(), list, room) {
            items(sheet.rows.size - 1, contentType = { "row" }) { Line(it + 1, false) }
            item("end", "note") { Text(if (sheet.isCut) "Showing the first ${sheet.rows.size - 1} rows" else if (sheet.rows.size == 2) "1 row" else "${sheet.rows.size - 1} rows", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = Type.footnote, color = Theme.second) }
        }
    }
    if (sheet.rows.size > 200) Scrubber({ list.firstVisibleItemIndex / (sheet.rows.size - 1f) }, { list.isScrollInProgress }, PaddingValues(top = high, bottom = room.calculateBottomPadding()), { "Row ${list.firstVisibleItemIndex + 1}" }) { part -> scope.launch { list.scrollToItem((part * (sheet.rows.size - 2)).toInt()) } }

    open?.let { (row, column) ->
        val clipboard = LocalClipboard.current
        val text = sheet.rows[row].getOrElse(column) { "" }
        val name = sheet.rows[0].getOrNull(column)?.takeIf { row > 0 && it.isNotBlank() }
        Alert(name ?: "Row $row", if (name != null) "Row $row" else null, { open = null }, {
            SelectionContainer { Text(text, Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState()).padding(vertical = 6.dp), style = Type.body) }
        }, listOf(AlertButton("Copy", strong = true) { scope.launch { clipboard.setClipEntry(androidx.compose.ui.platform.ClipEntry(ClipData.newPlainText(name, text))) }; Feel.tick() }, AlertButton("Close")))
    }
}
