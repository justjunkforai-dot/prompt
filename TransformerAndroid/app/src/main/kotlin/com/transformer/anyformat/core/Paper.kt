package com.transformer.anyformat.core

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import com.transformer.anyformat.core.RichDoc.Block
import com.transformer.anyformat.core.RichDoc.Run
import java.io.File
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Sets documents, tables and slides on pages, and writes them as PDF. */
object Paper {
    /** Where pages are drawn. Sizes are in points. */
    interface Sheets : AutoCloseable { fun begin(width: Int, height: Int): Canvas; fun end(); fun finish() }
    /** Tests put something else here, because Android's PDF writer only exists on phones. */
    internal var sheets: (File) -> Sheets = ::PdfSheets

    private class PdfSheets(val target: File) : Sheets {
        private val doc = PdfDocument()
        private var page: PdfDocument.Page? = null
        private var count = 0
        override fun begin(width: Int, height: Int): Canvas = doc.startPage(PdfDocument.PageInfo.Builder(width, height, ++count).create()).also { page = it }.canvas
        override fun end() { doc.finishPage(page) }
        override fun finish() = target.outputStream().buffered().use(doc::writeTo)
        override fun close() = doc.close()
    }

    suspend fun write(doc: RichDoc, target: File) = sheets(target).use { sheets -> Setter(sheets, doc).run(); sheets.finish() }
    suspend fun write(show: SlideShow, target: File) = sheets(target).use { sheets ->
        for (slide in show.slides) { currentCoroutineContext().ensureActive(); Slide(sheets.begin(show.width.roundToInt().coerceIn(50, 5000), show.height.roundToInt().coerceIn(50, 5000)), show).draw(slide); sheets.end() }
        sheets.finish()
    }

    // MARK: Text

    /** Android rounds the places of letters to whole pixels, so everything is set four times as large. */
    internal const val FINE = 4
    internal fun paint(size: Double, color: Int = INK) = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply { textSize = (size * FINE).toFloat(); this.color = color; typeface = Typeface.DEFAULT; hinting = Paint.HINTING_OFF }
    private const val INK = 0xFF1B1B1F.toInt()
    private const val FAINT = 0xFFC9C9D2.toInt()
    private const val PALE = 0xFFF4F4F7.toInt()
    private const val LINK = 0xFF0563C1.toInt()

    internal fun spanned(runs: List<Run>, looks: List<SlideShow.Look> = emptyList(), by: Double = 1.0): CharSequence {
        val out = SpannableStringBuilder()
        for ((i, run) in runs.withIndex()) {
            val start = out.length
            out.append(run.text)
            fun span(what: Any) = out.setSpan(what, start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (out.length == start) continue
            if (run.bold || run.italic) span(StyleSpan(if (run.bold && run.italic) Typeface.BOLD_ITALIC else if (run.bold) Typeface.BOLD else Typeface.ITALIC))
            if (run.underline || run.link != null) span(UnderlineSpan())
            if (run.link != null) span(ForegroundColorSpan(LINK))
            if (run.strike) span(StrikethroughSpan())
            if (run.code) { span(TypefaceSpan("monospace")); span(BackgroundColorSpan(PALE)) }
            looks.getOrNull(i)?.let { look -> if (look.size > 0) span(AbsoluteSizeSpan((look.size * by * FINE).roundToInt())); look.color?.let { span(ForegroundColorSpan(it)) } }
        }
        return out
    }
    /** [width] in points. */
    internal fun layout(text: CharSequence, paint: TextPaint, width: Double, align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL, spacing: Float = 1f): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, maxOf(1, (width * FINE).toInt())).setAlignment(align).setLineSpacing(0f, spacing).setIncludePad(false).setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE).build()
    internal val StaticLayout.points get() = height.toDouble() / FINE

    /** Draws some lines of it, the first one at [y]. */
    internal fun Canvas.draw(layout: StaticLayout, x: Double, y: Double, from: Int = 0, to: Int = layout.lineCount) {
        save()
        translate(x.toFloat(), y.toFloat())
        scale(1f / FINE, 1f / FINE)
        val top = layout.getLineTop(from)
        translate(0f, -top.toFloat())
        // A little less at both ends, or the neighbours would be drawn, too.
        if (from > 0 || to < layout.lineCount) clipRect(-40 * FINE, top + 1, layout.width + 40 * FINE, layout.getLineTop(to) - 1)
        layout.draw(this)
        restore()
    }
    internal fun Canvas.picture(picture: Block.Picture, box: RectF, crop: List<Double>? = null) {
        // Three pixels per point are sharp on paper, too.
        val bitmap = Images.decode(picture.data, (maxOf(box.width(), box.height()) * 3).toInt().coerceIn(16, 4000)) ?: return
        val cut = if (crop == null) null else Rect((crop[0] * bitmap.width).toInt(), (crop[1] * bitmap.height).toInt(), ((1 - crop[2]) * bitmap.width).toInt(), ((1 - crop[3]) * bitmap.height).toInt())
        drawBitmap(bitmap, cut, box, Paint(Paint.FILTER_BITMAP_FLAG))
        bitmap.recycle()
    }

    // MARK: Documents

    private class Setter(val sheets: Sheets, val doc: RichDoc) {
        private val margin = 45.0
        private var pageWidth = 595
        private var pageHeight = 842
        private val width get() = pageWidth - 2 * margin
        private val bottom get() = pageHeight - margin
        private var canvas: Canvas? = null
        private var y = margin
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

        private fun page(): Canvas = canvas ?: sheets.begin(pageWidth, pageHeight).also { canvas = it; y = margin }
        private fun next() { if (canvas != null) sheets.end(); canvas = null; y = margin }
        /** A new page unless there's room for this much. */
        private fun need(height: Double) { if (canvas != null && y + height > bottom && y > margin) next() }
        private fun space(height: Double) { if (y > margin) y += height }

        suspend fun run() {
            val numbers = Writers.numbers(doc.blocks)
            for ((i, block) in doc.blocks.withIndex()) {
                currentCoroutineContext().ensureActive()
                when (block) {
                    is Block.Heading -> {
                        val size = doubleArrayOf(22.0, 18.0, 15.0, 13.0, 12.0, 11.0)[block.level.coerceIn(1, 6) - 1]
                        space(size * 0.7)
                        // A heading never stands alone at the end of a page.
                        text(layout(spanned(block.runs.map { it.copy(bold = true) }), paint(size), width), margin, keep = 40.0)
                        y += size * 0.35
                    }
                    is Block.Paragraph -> { text(layout(spanned(block.runs), paint(11.0), width, spacing = 1.2f), margin); y += if (doc.blocks.getOrNull(i + 1) is Block.Paragraph && block.runs.isEmpty()) 0.0 else 5.0 }
                    is Block.Quote -> { text(layout(spanned(block.runs), paint(11.0, 0xFF55555F.toInt()), width - 14, spacing = 1.2f), margin + 14, bar = true); y += 5 }
                    is Block.Item -> {
                        val x = margin + 16 + block.level * 16
                        val body = layout(spanned(block.runs), paint(11.0), pageWidth - margin - x, spacing = 1.2f)
                        need(body.getLineBottom(0).toDouble() / FINE)
                        val mark = layout(if (block.ordered) "${numbers[block]}." else if (block.level % 2 == 0) "•" else "◦", paint(11.0), 26.0, Layout.Alignment.ALIGN_OPPOSITE, 1.2f)
                        page().draw(mark, x - 31, y)
                        text(body, x)
                        y += 2.5
                    }
                    is Block.Code -> code(block.text)
                    is Block.Table -> { space(4.0); table(block.rows); y += 8 }
                    is Block.Picture -> {
                        val by = minOf(0.75, width / block.width, (pageHeight - 2 * margin) / block.height)
                        need(block.height * by)
                        page().picture(block, RectF(margin.toFloat(), y.toFloat(), (margin + block.width * by).toFloat(), (y + block.height * by).toFloat()))
                        y += block.height * by + 8
                    }
                    is Block.Rule -> { need(20.0); space(8.0); fill.color = FAINT; page().drawRect(margin.toFloat(), y.toFloat(), (pageWidth - margin).toFloat(), (y + 0.7).toFloat(), fill); y += 9 }
                }
            }
            // An empty document is an empty page.
            if (canvas == null && y == margin) page()
            if (canvas != null) sheets.end()
        }

        /** Line by line, over as many pages as it takes. */
        private fun text(layout: StaticLayout, x: Double, keep: Double = 0.0, bar: Boolean = false, ground: Boolean = false) {
            if (keep > 0) need(layout.points + keep)
            var from = 0
            while (from < layout.lineCount) {
                page()
                val top = layout.getLineTop(from)
                var to = from
                while (to < layout.lineCount && y + (layout.getLineTop(to + 1) - top) / FINE.toDouble() <= bottom) to++
                if (to == from) { if (y > margin) { next(); continue }; to++ }
                val height = (layout.getLineTop(to) - top) / FINE.toDouble()
                if (bar) { fill.color = FAINT; page().drawRect((x - 14).toFloat(), y.toFloat(), (x - 11.5).toFloat(), (y + height).toFloat(), fill) }
                if (ground) { fill.color = PALE; page().drawRect((x - 8).toFloat(), y.toFloat(), (pageWidth - margin).toFloat(), (y + height).toFloat(), fill) }
                page().draw(layout, x, y, from, to)
                y += height
                from = to
                if (from < layout.lineCount) next()
            }
        }

        private suspend fun code(text: String) {
            space(3.0)
            // A long program as one text would take a lot of memory.
            for (part in text.split('\n').chunked(300)) {
                currentCoroutineContext().ensureActive()
                text(layout(part.joinToString("\n") { it.replace("\t", "    ") }.ifEmpty { " " }, paint(8.5).apply { typeface = Typeface.MONOSPACE }, width - 16, spacing = 1.2f), margin + 8, ground = true)
            }
            y += 8
        }

        // MARK: Tables

        private suspend fun table(rows: List<List<String>>) {
            val columns = rows.maxOfOrNull { it.size } ?: return
            if (columns == 0) return
            val pad = 4.0
            // What the columns want, and what they need at least, judged by the first rows.
            val sample = rows.take(1000)
            fun measured(paint: TextPaint): Pair<DoubleArray, DoubleArray> {
                val want = DoubleArray(columns)
                val least = DoubleArray(columns)
                for (row in sample) for ((c, cell) in row.withIndex()) for (line in cell.take(400).split('\n')) {
                    want[c] = maxOf(want[c], paint.measureText(line).toDouble() / FINE + 2 * pad)
                    for (word in line.split(' ')) least[c] = maxOf(least[c], minOf(110.0, paint.measureText(word).toDouble() / FINE + 2 * pad))
                }
                for (c in 0 until columns) { want[c] = maxOf(want[c], 14.0); least[c] = maxOf(least[c], 14.0) }
                return want to least
            }
            var size = 9.0
            var (want, least) = measured(paint(size))
            // Too wide: first the sheet is turned, then the letters get smaller, then the columns go one after the other.
            val turned = pageWidth < pageHeight && least.sum() > width
            if (turned) { if (canvas != null) next(); pageWidth = 842; pageHeight = 595 }
            while (least.sum() > width && size > 5.5) { size -= 0.5; val m = measured(paint(size)); want = m.first; least = m.second }
            var first = 0
            while (first < columns) {
                var last = first + 1
                var sum = least[first]
                while (last < columns && sum + least[last] <= width) sum += least[last++]
                if (first > 0) y += 12
                part(rows, first, last, widths(want, least, first, last), size, pad)
                first = last
            }
            if (turned) { next(); pageWidth = 595; pageHeight = 842 }
        }
        private fun widths(want: DoubleArray, least: DoubleArray, first: Int, last: Int): DoubleArray {
            val w = want.copyOfRange(first, last)
            val l = least.copyOfRange(first, last)
            if (w.sum() <= width) return w
            val more = (width - l.sum()).coerceAtLeast(0.0)
            val wish = (w.sum() - l.sum()).coerceAtLeast(0.001)
            return DoubleArray(w.size) { l[it] + (w[it] - l[it]) * more / wish }
        }

        private suspend fun part(rows: List<List<String>>, first: Int, last: Int, widths: DoubleArray, size: Double, pad: Double) {
            val paint = paint(size)
            val line = Paint().apply { color = FAINT; strokeWidth = 0.6f }
            val metrics = paint.fontMetrics
            val lineHeight = (metrics.descent - metrics.ascent).toDouble() / FINE
            val edges = DoubleArray(widths.size + 1)
            for (i in widths.indices) edges[i + 1] = edges[i] + widths[i]
            for ((n, row) in rows.withIndex()) {
                if (n % 64 == 0) currentCoroutineContext().ensureActive()
                // Short cells are most of them, and don't need a layout of their own.
                val cells = List(last - first) { i -> row.getOrElse(first + i) { "" } }
                val layouts = cells.mapIndexed { i, cell -> if (cell.isEmpty() || cell.length < 200 && '\n' !in cell && paint.measureText(cell) / FINE <= widths[i] - 2 * pad) null else layout(cell, paint, widths[i] - 2 * pad) }
                val height = maxOf(lineHeight, layouts.maxOfOrNull { it?.points ?: 0.0 } ?: 0.0) + 2 * pad
                if (height <= bottom - margin) need(height)
                var done = 0.0
                while (done < height - 2 * pad - 0.01) {
                    if (bottom - y < lineHeight + 2 * pad) next()
                    val canvas = page()
                    // A cell that's longer than a page goes on where it was, between two lines.
                    val here = minOf(height - 2 * pad - done, floor((bottom - y - 2 * pad) / lineHeight) * lineHeight)
                    for ((i, cell) in cells.withIndex()) {
                        if (cell.isEmpty()) continue
                        val x = margin + edges[i] + pad
                        val layout = layouts[i]
                        if (layout == null) { if (done == 0.0) { canvas.save(); canvas.translate(x.toFloat(), (y + pad).toFloat()); canvas.scale(1f / FINE, 1f / FINE); canvas.drawText(cell, 0f, -metrics.ascent, paint); canvas.restore() }; continue }
                        val from = (0 until layout.lineCount).firstOrNull { layout.getLineTop(it) >= (done - 0.01) * FINE } ?: continue
                        val to = (from until layout.lineCount).lastOrNull { layout.getLineBottom(it) <= (done + here + 0.3) * FINE }?.plus(1) ?: continue
                        canvas.draw(layout, x, y + pad, from, to)
                    }
                    val top = y.toFloat()
                    val end = (y + here + 2 * pad).toFloat()
                    canvas.drawLine(margin.toFloat(), top, (margin + edges.last()).toFloat(), top, line)
                    canvas.drawLine(margin.toFloat(), end, (margin + edges.last()).toFloat(), end, line)
                    for (e in edges) canvas.drawLine((margin + e).toFloat(), top, (margin + e).toFloat(), end, line)
                    y += here + 2 * pad
                    done += here
                    if (done < height - 2 * pad - 0.01) next()
                }
            }
        }
    }

    // MARK: Slides

    private class Slide(val canvas: Canvas, val show: SlideShow) {
        /** Where things without a place go: below each other. */
        private var free = show.height * 0.08

        fun draw(slide: SlideShow.Slide) {
            canvas.drawColor(slide.color)
            slide.picture?.let { canvas.picture(it, RectF(0f, 0f, show.width.toFloat(), show.height.toFloat())) }
            for (shape in slide.decoration + slide.shapes) shape(shape)
        }

        private fun shape(shape: SlideShow.Shape) {
            val box = shape.box ?: SlideShow.Box(show.width * 0.06, free, show.width * 0.88, if (shape.picture != null) show.height * 0.6 else if (shape.isTitle) show.height * 0.16 else maxOf(30.0, shape.lines.size * 24.0)).also { free += it.h + 6 }
            canvas.save()
            canvas.translate(box.x.toFloat(), box.y.toFloat())
            if (box.turn != 0.0) canvas.rotate(box.turn.toFloat(), (box.w / 2).toFloat(), (box.h / 2).toFloat())
            val w = box.w.toFloat()
            val h = box.h.toFloat()
            shape.picture?.let { p -> val by = if (shape.box != null) null else minOf(w / p.width, h / p.height); canvas.picture(p, if (by == null) RectF(0f, 0f, w, h) else RectF(0f, 0f, p.width * by, p.height * by), shape.crop) }
            if (shape.fill != null || shape.edge != null) {
                val path = path(shape, w, h)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                if (shape.fill != null && !shape.form.startsWith("line")) { paint.color = shape.fill; canvas.drawPath(path, paint) }
                if (shape.edge != null) { paint.style = Paint.Style.STROKE; paint.color = shape.edge; paint.strokeWidth = maxOf(0.5, shape.edgeWidth).toFloat(); canvas.drawPath(path, paint) }
            }
            if (shape.lines.any { it.runs.isNotEmpty() }) {
                // Round and pointed shapes have less room for words.
                val area = areas[shape.form].takeIf { shape.path == null }
                if (area == null) lines(shape.lines, shape.inset, box.w, box.h, shape.anchor)
                else { canvas.translate((area[0] * box.w).toFloat(), (area[1] * box.h).toFloat()); lines(shape.lines, shape.inset, box.w * (1 - area[0] - area[2]), box.h * (1 - area[1] - area[3]), shape.anchor) }
            }
            shape.table?.let { table(it, box) }
            canvas.restore()
        }

        private val areas = mapOf("ellipse" to listOf(0.146, 0.146, 0.146, 0.146), "triangle" to listOf(0.25, 0.5, 0.25, 0.0), "rtTriangle" to listOf(0.08, 0.58, 0.42, 0.08), "diamond" to listOf(0.25, 0.25, 0.25, 0.25), "parallelogram" to listOf(0.2, 0.05, 0.2, 0.05),
            "hexagon" to listOf(0.1, 0.1, 0.1, 0.1), "homePlate" to listOf(0.0, 0.0, 0.1, 0.0), "chevron" to listOf(0.2, 0.0, 0.2, 0.0), "rightArrow" to listOf(0.0, 0.25, 0.17, 0.25), "leftArrow" to listOf(0.17, 0.25, 0.0, 0.25), "downArrow" to listOf(0.25, 0.0, 0.25, 0.17), "upArrow" to listOf(0.25, 0.17, 0.25, 0.0))

        private fun path(shape: SlideShow.Shape, w: Float, h: Float) = Path().apply {
            fun points(vararg p: Float) { moveTo(p[0] * w, p[1] * h); for (i in 2 until p.size step 2) lineTo(p[i] * w, p[i + 1] * h); close() }
            if (shape.path != null) for (s in shape.path) {
                val n = FloatArray(s.n.size) { (s.n[it] * if (it % 2 == 0) w else h).toFloat() }
                when (s.kind) { 'M' -> moveTo(n[0], n[1]); 'L' -> lineTo(n[0], n[1]); 'C' -> cubicTo(n[0], n[1], n[2], n[3], n[4], n[5]); 'Q' -> quadTo(n[0], n[1], n[2], n[3]); else -> close() }
            } else when (shape.form) {
                "line" -> { moveTo(0f, 0f); lineTo(w, h) }
                "lineUp" -> { moveTo(0f, h); lineTo(w, 0f) }
                "ellipse" -> addOval(RectF(0f, 0f, w, h), Path.Direction.CW)
                "roundRect" -> { val r = minOf(w, h) / 6; addRoundRect(RectF(0f, 0f, w, h), r, r, Path.Direction.CW) }
                "triangle" -> points(0.5f, 0f, 1f, 1f, 0f, 1f)
                "rtTriangle" -> points(0f, 0f, 1f, 1f, 0f, 1f)
                "diamond" -> points(0.5f, 0f, 1f, 0.5f, 0.5f, 1f, 0f, 0.5f)
                "parallelogram" -> points(0.2f, 0f, 1f, 0f, 0.8f, 1f, 0f, 1f)
                "hexagon" -> points(0.2f, 0f, 0.8f, 0f, 1f, 0.5f, 0.8f, 1f, 0.2f, 1f, 0f, 0.5f)
                "homePlate" -> points(0f, 0f, 0.8f, 0f, 1f, 0.5f, 0.8f, 1f, 0f, 1f)
                "chevron" -> points(0f, 0f, 0.8f, 0f, 1f, 0.5f, 0.8f, 1f, 0f, 1f, 0.2f, 0.5f)
                "rightArrow" -> points(0f, 0.25f, 0.65f, 0.25f, 0.65f, 0f, 1f, 0.5f, 0.65f, 1f, 0.65f, 0.75f, 0f, 0.75f)
                "leftArrow" -> points(1f, 0.25f, 0.35f, 0.25f, 0.35f, 0f, 0f, 0.5f, 0.35f, 1f, 0.35f, 0.75f, 1f, 0.75f)
                "downArrow" -> points(0.25f, 0f, 0.75f, 0f, 0.75f, 0.65f, 1f, 0.65f, 0.5f, 1f, 0f, 0.65f, 0.25f, 0.65f)
                "upArrow" -> points(0.25f, 1f, 0.75f, 1f, 0.75f, 0.35f, 1f, 0.35f, 0.5f, 0f, 0f, 0.35f, 0.25f, 0.35f)
                else -> addRect(0f, 0f, w, h, Path.Direction.CW)
            }
        }

        private class Set(val layout: StaticLayout, val mark: StaticLayout?, val x: Double, val before: Double)
        private fun set(lines: List<SlideShow.Line>, width: Double, by: Double) = lines.mapIndexed { i, line ->
            val size = (line.looks.maxOfOrNull { it.size }?.takeIf { it > 0 } ?: 18.0) * by
            val color = line.looks.firstOrNull()?.color ?: Color.BLACK
            val x = if (line.isItem) size * 1.1 + line.level * 20 * by else line.level * 20 * by
            val align = when (line.align) { 0 -> Layout.Alignment.ALIGN_CENTER; 1 -> Layout.Alignment.ALIGN_OPPOSITE; else -> Layout.Alignment.ALIGN_NORMAL }
            Set(layout(spanned(line.runs, line.looks, by), paint(size, color), maxOf(10.0, width - x), align), if (line.isItem) layout(line.mark, paint(size, color), size * 1.6) else null, x, if (i == 0) 0.0 else line.before * by)
        }
        /** The fonts are others than the ones it was made with, so the text shrinks until it fits. */
        private fun lines(lines: List<SlideShow.Line>, inset: List<Double>, w: Double, h: Double, anchor: Int) {
            val width = maxOf(10.0, w - inset[0] - inset[2])
            val room = h - inset[1] - inset[3]
            var by = 1.0
            var sets = set(lines, width, by)
            while (sets.sumOf { it.layout.points + it.before } > room * 1.05 && by > 0.45 && room > 20) { by *= 0.92; sets = set(lines, width, by) }
            val total = sets.sumOf { it.layout.points + it.before }
            var y = inset[1] + when (anchor) { 0 -> (room - total) / 2; 1 -> room - total; else -> 0.0 }
            for (s in sets) {
                y += s.before
                s.mark?.let { canvas.draw(it, inset[0] + s.x - it.width.toDouble() / FINE / 1.6 * 1.05, y) }
                canvas.draw(s.layout, inset[0] + s.x, y)
                y += s.layout.points
            }
        }

        private fun table(table: SlideShow.Table, box: SlideShow.Box) {
            val columns = maxOf(table.columns.size, table.cells.maxOfOrNull { it.size } ?: 0)
            val sum = table.columns.sum().takeIf { it > 0 && table.columns.size == columns }
            val widths = DoubleArray(columns) { if (sum != null) table.columns[it] / sum * box.w else box.w / columns }
            val pad = listOf(5.0, 3.0, 5.0, 3.0)
            val heights = table.cells.mapIndexed { r, row -> maxOf(table.rows.getOrElse(r) { 0.0 }, 8.0, row.withIndex().maxOfOrNull { (c, cell) -> if (cell == null || cell.lines.isEmpty()) 0.0 else set(cell.lines, widths[c] - 10, 1.0).sumOf { it.layout.points } + 6 } ?: 0.0) }
            val by = minOf(1.0, (show.height - box.y).coerceAtLeast(20.0) / heights.sum())
            canvas.scale(by.toFloat(), by.toFloat())
            val fill = Paint()
            val line = Paint().apply { color = FAINT; strokeWidth = 0.75f; style = Paint.Style.STROKE }
            var y = 0.0
            for ((r, row) in table.cells.withIndex()) {
                var x = 0.0
                for ((c, cell) in row.withIndex()) {
                    val area = RectF(x.toFloat(), y.toFloat(), (x + widths[c]).toFloat(), (y + heights[r]).toFloat())
                    if (cell != null) {
                        cell.fill?.let { fill.color = it; canvas.drawRect(area, fill) }
                        canvas.drawRect(area, line)
                        canvas.save(); canvas.translate(area.left, area.top); if (cell.lines.isNotEmpty()) lines(cell.lines, pad, widths[c], heights[r], 0); canvas.restore()
                    }
                    x += widths[c]
                }
                y += heights[r]
            }
        }
    }

    // MARK: Fonts

    /** A page for every font in the file, with its name and letters in many sizes. */
    suspend fun fontSheet(file: File, target: File) = sheets(target).use { sheets ->
        for (font in Fonts.read(file)) { currentCoroutineContext().ensureActive(); fontPage(font, sheets.begin(595, 842)); sheets.end() }
        sheets.finish()
    }
    fun fontPage(font: Fonts.Font, canvas: Canvas) {
        var y = 40.0
        fun line(text: String, size: Double, face: Typeface) {
            val layout = layout(text, paint(size, Color.BLACK).apply { typeface = face }, 515.0)
            canvas.draw(layout, 40.0, y)
            y += layout.points + 16
        }
        line(font.name, 13.0, Typeface.DEFAULT)
        line("Aa Bb Cc", 72.0, font.face)
        line("ABCDEFGHIJKLMNOPQRSTUVWXYZ\nabcdefghijklmnopqrstuvwxyz\n0123456789 !?&@#%()", 26.0, font.face)
        for (size in listOf(12, 16, 20, 28, 40)) line("The quick brown fox jumps over the lazy dog", size.toDouble(), font.face)
    }
}
