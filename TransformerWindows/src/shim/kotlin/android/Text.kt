@file:Suppress("unused", "UNUSED_PARAMETER")
package android.text

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import android.text.style.UnderlineSpan
import java.awt.font.LineBreakMeasurer
import java.awt.font.TextAttribute
import java.awt.font.TextLayout
import java.text.AttributedString
import kotlin.math.ceil

class TextPaint(flags: Int = 0) : Paint(flags) { constructor(from: Paint) : this(0) { take(from) } }

interface Spanned : CharSequence { companion object { const val SPAN_EXCLUSIVE_EXCLUSIVE = 33 } }
class SpannableStringBuilder(text: CharSequence = "") : Spanned {
    internal class Span(val what: Any, val from: Int, val to: Int)
    private val letters = StringBuilder(text)
    internal val spans = ArrayList<Span>()
    override val length get() = letters.length
    override fun get(index: Int) = letters[index]
    override fun subSequence(startIndex: Int, endIndex: Int) = letters.subSequence(startIndex, endIndex)
    override fun toString() = letters.toString()
    fun append(text: CharSequence) = apply { letters.append(text) }
    fun append(letter: Char) = apply { letters.append(letter) }
    fun setSpan(what: Any, from: Int, to: Int, flags: Int) { if (to > from) spans += Span(what, from, to) }
}

abstract class Layout {
    enum class Alignment { ALIGN_NORMAL, ALIGN_CENTER, ALIGN_OPPOSITE }
    companion object { const val BREAK_STRATEGY_SIMPLE = 0 }
}

/** Text in lines, with all its looks. Java breaks the lines and finds a font for every script. */
class StaticLayout private constructor(text: CharSequence, private val paint: TextPaint, val width: Int, align: Alignment, spacing: Float) : Layout() {
    private class Line(val layout: TextLayout?, val x: Float, val top: Float, val base: Float, val bottom: Float, val letters: AttributedString?)
    private val lines = ArrayList<Line>()
    init {
        val all = text.toString()
        val spans = (text as? SpannableStringBuilder)?.spans.orEmpty()
        val font = paint.font
        val empty = font.getLineMetrics(" ", FRC)
        var y = 0f
        var start = 0
        while (true) {
            val end = all.indexOf('\n', start).let { if (it < 0) all.length else it }
            if (end == start) { val high = (empty.ascent + empty.descent + empty.leading) * spacing; lines += Line(null, 0f, y, y + empty.ascent, y + high, null); y += high } else {
                val part = AttributedString(all.substring(start, end))
                part.addAttribute(TextAttribute.FONT, font)
                for (s in spans) { val a = maxOf(s.from, start) - start; val b = minOf(s.to, end) - start; if (b > a) look(part, s.what, a, b, spans, start) }
                val letters = part.iterator
                val breaker = LineBreakMeasurer(letters, FRC)
                while (breaker.position < letters.endIndex) {
                    val from = breaker.position
                    val line = breaker.nextLayout(width.toFloat().coerceAtLeast(1f))
                    val high = (line.ascent + line.descent + line.leading) * spacing
                    val room = width - line.visibleAdvance
                    val toRight = if (line.isLeftToRight) align == Alignment.ALIGN_OPPOSITE else align == Alignment.ALIGN_NORMAL
                    lines += Line(line, if (align == Alignment.ALIGN_CENTER) room / 2 else if (toRight) room else 0f, y, y + line.ascent, y + high, AttributedString(letters, from, breaker.position))
                    y += high
                }
            }
            if (end == all.length) break
            start = end + 1
        }
    }
    /** Size, weight and family make the font together, so whoever comes last looks at all of them. */
    private fun look(to: AttributedString, what: Any, a: Int, b: Int, spans: List<SpannableStringBuilder.Span>, start: Int) {
        when (what) {
            is ForegroundColorSpan -> to.addAttribute(TextAttribute.FOREGROUND, java.awt.Color(what.color, true), a, b)
            is BackgroundColorSpan -> to.addAttribute(TextAttribute.BACKGROUND, java.awt.Color(what.color, true), a, b)
            is UnderlineSpan -> to.addAttribute(TextAttribute.UNDERLINE, TextAttribute.UNDERLINE_ON, a, b)
            is StrikethroughSpan -> to.addAttribute(TextAttribute.STRIKETHROUGH, TextAttribute.STRIKETHROUGH_ON, a, b)
            is StyleSpan, is AbsoluteSizeSpan, is TypefaceSpan -> {
                // Every stretch with the same looks gets its own font.
                val marks = (spans.flatMap { listOf(it.from - start, it.to - start) } + listOf(a, b)).filter { it in a..b }.distinct().sorted()
                for ((from, until) in marks.zipWithNext()) {
                    val here = spans.filter { it.from - start <= from && it.to - start >= until }.map { it.what }
                    val style = here.filterIsInstance<StyleSpan>().fold(0) { all, s -> all or s.style }
                    val size = here.filterIsInstance<AbsoluteSizeSpan>().lastOrNull()?.size?.toFloat() ?: paint.textSize
                    to.addAttribute(TextAttribute.FONT, if (here.any { it is TypefaceSpan }) Typeface.named(listOf("Consolas", "Monospaced"), style, size) else if (paint.typeface.let { it == null || it === Typeface.DEFAULT }) Typeface.named(listOf("Segoe UI", "SansSerif"), style, size) else paint.font.deriveFont(style, size), from, until)
                }
            }
        }
    }

    val lineCount get() = lines.size
    val height get() = ceil(lines.lastOrNull()?.bottom ?: 0f).toInt()
    fun getLineTop(n: Int) = if (n >= lines.size) height else lines[n].top.toInt()
    fun getLineBottom(n: Int) = ceil(lines[n].bottom).toInt()
    fun getLineWidth(n: Int) = lines[n].layout?.advance ?: 0f
    fun draw(canvas: Canvas) { for (line in lines) line.layout?.let { canvas.drawLine(it, line.x, line.base, paint.color, line.letters!!) } }

    class Builder private constructor(private val text: CharSequence, private val paint: TextPaint, private val width: Int) {
        private var align = Alignment.ALIGN_NORMAL
        private var spacing = 1f
        fun setAlignment(a: Alignment) = apply { align = a }
        fun setLineSpacing(add: Float, times: Float) = apply { spacing = times }
        fun setIncludePad(on: Boolean) = this
        fun setBreakStrategy(way: Int) = this
        fun build() = StaticLayout(text, paint, width, align, spacing)
        companion object { @JvmStatic fun obtain(text: CharSequence, from: Int, to: Int, paint: TextPaint, width: Int) = Builder(if (from == 0 && to == text.length) text else text.subSequence(from, to), paint, width) }
    }
    private companion object { val FRC = java.awt.font.FontRenderContext(null, true, true) }
}
