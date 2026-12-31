package com.transformer.anyformat.pc

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntSize
import com.transformer.anyformat.music.About
import com.transformer.anyformat.music.Feed
import com.transformer.anyformat.music.Speaker
import com.transformer.anyformat.music.Supply
import com.transformer.anyformat.music.Voice
import com.transformer.anyformat.music.problem
import java.awt.EventQueue
import java.io.File
import java.util.Locale
import javax.swing.Timer
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Data
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Matrix33
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Shader

// MARK: One picture

/**
 * Which of Skia's kinds of images hold two bytes for a dot. They're found by trying: the names for them in Skiko are off by one or two places, because Skia
 * got new ones in between, and that may change with every version.
 */
private object Dots {
    /** One number of two bytes. */
    val deep: ColorType
    /** Which part of the colour it's in. */
    val deepPart: String
    /** Two numbers of one byte. */
    val two: ColorType

    init {
        val effect = RuntimeEffect.makeForShader("uniform shader p; uniform float4 k; half4 main(float2 c) { return half4(half3(half(dot(float4(p.eval(c)), k))), 1); }")
        fun seen(type: ColorType, bytes: Int, part: Int): Int = Image.makeRaster(ImageInfo(16, 16, type, ColorAlphaType.PREMUL), ByteArray(512) { (bytes shr (it % 2 * 8)).toByte() }, 32).use { image ->
            RuntimeShaderBuilder(effect).use { b ->
                b.uniform("k", if (part == 0) 1f else 0f, if (part == 1) 1f else 0f, 0f, if (part == 3) 1f else 0f)
                b.child("p", image.makeShader(FilterTileMode.CLAMP, FilterTileMode.CLAMP, SamplingMode.LINEAR, null))
                Bitmap().use { out -> out.allocPixels(ImageInfo.makeN32Premul(16, 16)); Canvas(out).drawRect(Rect.makeWH(16f, 16f), Paint().apply { shader = b.makeShader() }); out.getColor(8, 8) and 255 }
            }
        }
        // Everything before number 17 is where it belongs, and nothing of it is of use here.
        val kinds = ColorType.entries.filter { it.ordinal > ColorType.RGBA_F16.ordinal }.filter { type -> runCatching { Image.makeRaster(ImageInfo(16, 16, type, ColorAlphaType.PREMUL), ByteArray(512), 32).close() }.isSuccess }
        val found = kinds.firstNotNullOfOrNull { type -> listOf(3, 0).firstOrNull { part -> seen(type, 0x4000, part) in 63..65 && seen(type, 0x8000, part) in 127..129 && seen(type, 0x40, part) == 0 }?.let { type to it } }
        deep = found?.first ?: ColorType.A16_UNORM
        deepPart = if (found?.second == 0) "r" else "a"
        two = kinds.firstOrNull { type -> seen(type, 0x8040, 0) in 63..65 && seen(type, 0x8040, 1) in 127..129 } ?: ColorType.R8G8_UNORM
    }
}

/**
 * One picture of a film. Its bytes stay where the decoder put them; the graphics card gets them from there and makes red, green and blue of them. That way
 * nothing is copied in here and nothing calculated, however sharp the film is.
 */
private class Shot(private val frame: Long, info: DoubleArray) {
    private val a = info.copyOf()
    val width = a[6].toInt(); val height = a[7].toInt()
    private val turn = a[28].toInt()
    /** Upright, and with square pixels. */
    val size: IntSize = (width * a[27]).roundToInt().let { if (turn % 180 == 0) IntSize(it, height) else IntSize(height, it) }
    val at = a[29]
    val born = System.nanoTime()
    private val images = ArrayList<Image>(3)
    private val parts = ArrayList<Data>(3)
    private val paint = Paint()
    /** What it was drawn with the last time: small ones are drawn from several places, or fine lines would flicker. */
    private var step = -1f

    init {
        val deep = a[11] != 0.0
        when (a[10].toInt()) {
            0 -> plane(0, width, height, ColorType.BGRA_8888, 4)
            1 -> { plane(0, width, height, if (deep) Dots.deep else ColorType.GRAY_8, if (deep) 2 else 1); plane(1, a[8].toInt(), a[9].toInt(), if (deep) ColorType.RGBA_8888 else Dots.two, if (deep) 4 else 2) }
            else -> { plane(0, width, height, if (deep) Dots.deep else ColorType.GRAY_8, if (deep) 2 else 1); for (n in 1..2) plane(n, a[8].toInt(), a[9].toInt(), if (deep) Dots.deep else ColorType.GRAY_8, if (deep) 2 else 1) }
        }
    }
    private fun plane(n: Int, width: Int, height: Int, type: ColorType, bytes: Int) {
        // Premultiplied means here: the numbers are taken as they are.
        val info = ImageInfo(width, height, type, if (type == ColorType.GRAY_8 || type == ColorType.BGRA_8888) ColorAlphaType.OPAQUE else ColorAlphaType.PREMUL)
        val line = a[3 + n].toInt()
        val data = Data.makeWithoutCopy(a[n].toLong(), line * (height - 1) + width * bytes, nobody)
        parts += data
        images += Image.makeRaster(info, data, line)
    }
    private fun prepare(scale: Float) {
        val step = if (scale < 0.75f) min(0.25f / scale, 2f) else 0f
        if (abs(step - this.step) < 0.02f) return
        this.step = step
        val kind = a[10].toInt(); val deep = a[11] != 0.0
        RuntimeShaderBuilder(effect(kind, deep)).use { builder ->
            val made = ArrayList<Shader>()
            images.forEachIndexed { n, image ->
                // Colours come in fewer dots than light, and between the first two on the left.
                val x = width / image.width.toFloat(); val y = height / image.height.toFloat()
                val place = if (n == 0) null else Matrix33(x, 0f, if (x > 1.5f) -0.5f else 0f, 0f, y, 0f, 0f, 0f, 1f)
                made += image.makeShader(FilterTileMode.CLAMP, FilterTileMode.CLAMP, SamplingMode.LINEAR, place)
                builder.child("p$n", made.last())
            }
            builder.uniform("tap", step)
            if (kind != 0) {
                builder.uniform("top", a[12].toFloat())
                builder.uniform("off", a[13].toFloat(), a[14].toFloat(), a[15].toFloat())
                for (n in 0..2) builder.uniform("way$n", a[16 + n * 3].toFloat(), a[17 + n * 3].toFloat(), a[18 + n * 3].toFloat())
                builder.uniform("light", a[25].toFloat())
                builder.uniform("wide", a[26].toFloat())
            }
            val old = paint.shader
            paint.shader = builder.makeShader()
            old?.close()
            made.forEach { it.close() }
        }
    }
    fun draw(canvas: Canvas, to: Rect) {
        val scale = max(to.width / size.width, to.height / size.height)
        prepare(scale)
        canvas.save()
        canvas.translate((to.left + to.right) / 2, (to.top + to.bottom) / 2)
        canvas.rotate(turn.toFloat())
        val w = if (turn % 180 == 0) to.width else to.height; val h = if (turn % 180 == 0) to.height else to.width
        canvas.scale(w / width, h / height)
        canvas.translate(-width / 2f, -height / 2f)
        canvas.drawRect(Rect.makeWH(width.toFloat(), height.toFloat()), paint)
        canvas.restore()
    }
    fun close() {
        paint.shader?.close()
        paint.close()
        images.forEach { it.close() }
        parts.forEach { it.close() }
        Speaker.pictureFree(frame)
    }

    companion object {
        private val nobody = Data.makeEmpty()
        private val effects = java.util.concurrent.ConcurrentHashMap<Int, RuntimeEffect>()
        private fun effect(kind: Int, deep: Boolean) = effects.computeIfAbsent(kind * 2 + (if (deep) 1 else 0)) { RuntimeEffect.makeForShader(code(kind, deep)) }
        /** What takes a tenth of a second the first time. Not for the main thread. */
        fun warm() { for (kind in 1..2) for (deep in listOf(false, true)) effect(kind, deep); Dots.two }
        private fun code(kind: Int, deep: Boolean): String {
            val one = if (deep) Dots.deepPart else "r"
            val head = "uniform shader p0; uniform shader p1; uniform shader p2; uniform float tap;\n".let { if (kind == 0) it.replace(" uniform shader p1; uniform shader p2;", "") else if (kind == 1) it.replace(" uniform shader p2;", "") else it }
            if (kind == 0) return head + "half4 main(float2 p) { if (tap <= 0) return half4(p0.eval(p).rgb, 1); return half4((p0.eval(p + float2(-tap, -tap)).rgb + p0.eval(p + float2(tap, -tap)).rgb + p0.eval(p + float2(-tap, tap)).rgb + p0.eval(p + float2(tap, tap)).rgb) * 0.25, 1); }"
            // Two numbers of two bytes each are read as four of one byte, and put together again.
            val colours = if (kind == 1 && deep) "float2(dot(float2(p1.eval(p).rg), float2(1, 256)), dot(float2(p1.eval(p).ba), float2(1, 256))) / 257" else if (kind == 1) "p1.eval(p).rg" else "float2(p1.eval(p).$one, p2.eval(p).$one)"
            return head + """
                uniform float top; uniform float3 off; uniform float3 way0; uniform float3 way1; uniform float3 way2; uniform float light; uniform float wide;
                float3 bright(float3 v) {
                    if (light < 0.5) return pow(max(v, 0), float3(2.2));
                    if (light < 1.5) {  // PQ. Paper is at 203 of its 10000 nits.
                        float3 e = pow(clamp(v, 0, 1), float3(1 / 78.84375));
                        return pow(max(e - 0.8359375, 0) / (18.8515625 - 18.6875 * e), float3(1 / 0.1593017578125)) * 49.26;
                    }
                    float3 c = clamp(v, 0, 1);  // HLG
                    float3 e = float3(c.r <= 0.5 ? c.r * c.r / 3 : (exp((c.r - 0.55991073) / 0.17883277) + 0.28466892) / 12, c.g <= 0.5 ? c.g * c.g / 3 : (exp((c.g - 0.55991073) / 0.17883277) + 0.28466892) / 12, c.b <= 0.5 ? c.b * c.b / 3 : (exp((c.b - 0.55991073) / 0.17883277) + 0.28466892) / 12);
                    return e * pow(max(dot(e, float3(0.2627, 0.678, 0.0593)), 0.000001), 0.2) * 4.926;
                }
                half4 main(float2 p) {
                    float y = tap <= 0 ? p0.eval(p).$one : (p0.eval(p + float2(-tap, -tap)).$one + p0.eval(p + float2(tap, -tap)).$one + p0.eval(p + float2(-tap, tap)).$one + p0.eval(p + float2(tap, tap)).$one) * 0.25;
                    float3 yuv = float3(y, $colours) * top - off;
                    float3 rgb = float3(dot(way0, yuv), dot(way1, yuv), dot(way2, yuv));
                    if (light > 0.5 || wide > 0.5) {
                        rgb = bright(rgb);
                        if (light > 0.5) {  // what's brighter than this screen gets there more and more slowly
                            float most = max(rgb.r, max(rgb.g, rgb.b));
                            if (most > 0.6) rgb *= (0.6 + 0.4 * (1 - exp(-(most - 0.6) / 0.4))) / most;
                        }
                        if (wide > 0.5) rgb = float3(dot(rgb, float3(1.6605, -0.5876, -0.0728)), dot(rgb, float3(-0.1246, 1.1329, -0.0083)), dot(rgb, float3(-0.0182, -0.1006, 1.1187)));
                        rgb = pow(clamp(rgb, 0, 1), float3(1 / 2.2));
                    }
                    return half4(half3(clamp(rgb, 0, 1)), 1);
                }""".trimIndent()
        }
    }
}

// MARK: The picture that belongs to the sound

/** The picture of a film, always the one that goes with what's heard. [ShowView] shows it. Use it on the main thread. */
@Stable class Show internal constructor(feed: Feed, private val clock: () -> Double) {
    private var pointer = Speaker.pictureNew(feed.pointer)
    init { val mine = pointer; thread(name = "Picture", isDaemon = true) { runCatching { Shot.warm() }; Speaker.pictureRun(mine) } }
    /** Upright and with square pixels. Zero while nothing was seen yet. */
    var size by mutableStateOf(IntSize.Zero); private set
    var hasPicture by mutableStateOf(false); private set
    /** This PC can't read pictures of this kind. */
    var hasFailed by mutableStateOf(false); private set
    private var turn by mutableIntStateOf(0)
    private var shot: Shot? = null
    /** The graphics card may still be at the last ones. */
    private val old = ArrayDeque<Shot>()
    private val info = DoubleArray(32)
    private val how = IntArray(3)

    /** Whether the graphics card unpacks it. */
    val isHard: Boolean get() { if (pointer != 0L) Speaker.pictureHow(pointer, how); return how[0] != 0 }
    /** How many pictures came too late to be shown. */
    val late: Int get() { if (pointer != 0L) Speaker.pictureHow(pointer, how); return how[1] }

    /** Changes to the picture that's due now. True when that's another one. */
    fun look(): Boolean {
        if (pointer == 0L) return false
        // What's drawn now is seen a moment later.
        val frame = Speaker.pictureTake(pointer, clock() + 0.012, info)
        if (frame == 0L) { if (!hasPicture && !hasFailed) { Speaker.pictureHow(pointer, how); if (how[2] != 0) hasFailed = true }; return false }
        val new = Shot(frame, info)
        shot?.let { old += it }
        shot = new
        while (old.size > 2 && System.nanoTime() - old.first().born > 100_000_000) old.removeFirst().close()
        size = new.size
        hasPicture = true
        turn++
        return true
    }
    /** The second that the picture on the screen belongs to. */
    val at: Double get() = shot?.at ?: 0.0
    fun draw(scope: DrawScope, scale: ContentScale) {
        turn
        val shot = shot ?: return
        val by = scale.computeScaleFactor(Size(shot.size.width.toFloat(), shot.size.height.toFloat()), scope.size)
        val w = shot.size.width * by.scaleX; val h = shot.size.height * by.scaleY
        val x = (scope.size.width - w) / 2; val y = (scope.size.height - h) / 2
        scope.drawIntoCanvas {
            val canvas = it.nativeCanvas
            canvas.save()
            canvas.clipRect(Rect.makeWH(scope.size.width, scope.size.height))
            shot.draw(canvas, Rect.makeXYWH(x, y, w, h))
            canvas.restore()
        }
    }
    /** What's on the screen now, for a still. */
    fun still(most: Int = 4096): Bitmap? = shot?.let { drawn(it, most) }

    internal fun end() {
        if (pointer == 0L) return
        Speaker.pictureEnd(pointer)
        pointer = 0
        shot?.let { old += it }
        shot = null
        val rest = old.toList()
        old.clear()
        if (rest.isNotEmpty()) Timer(1500) { rest.forEach { it.close() } }.apply { isRepeats = false; start() }
    }
}

/** Shows a film. Only the picture is drawn again when it changes, nothing around it. */
@Composable fun ShowView(show: Show, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Fit, busy: () -> Boolean = { true }) {
    LaunchedEffect(show) {
        var calm = 0
        while (true) {
            calm = if (show.look()) 0 else calm + 1
            if (busy() || calm < 10) withFrameNanos {} else delay(30)
        }
    }
    Spacer(modifier.drawBehind { show.draw(this, scale) })
}

private fun drawn(shot: Shot, most: Int): Bitmap {
    val by = min(1f, most / max(shot.size.width, shot.size.height).toFloat())
    val w = max(1, (shot.size.width * by).roundToInt()); val h = max(1, (shot.size.height * by).roundToInt())
    val out = Bitmap()
    out.allocPixels(ImageInfo.makeN32Premul(w, h))
    Canvas(out).use { shot.draw(it, Rect.makeWH(w.toFloat(), h.toFloat())) }
    out.setImmutable()
    return out
}

// MARK: A film with everything that belongs to it

/**
 * Plays a film, or anything else with sound or a picture in it. Everything the screens need can be watched. Use it on the main thread.
 *
 * It opens at once and shows its first picture, but it only begins with [play].
 */
@Stable class Movie private constructor(private val open: (Double) -> Supply, val file: File?, private val outside: List<File>) {
    /** [subtitles]: files that lie beside it. The first one is shown. */
    constructor(file: File, subtitles: List<File> = emptyList()) : this({ Supply.file(file, true, it) }, file, subtitles)
    /** From the internet. [sound]: where that is, when it comes apart from the picture. */
    constructor(address: String, headers: Map<String, String> = emptyMap(), sound: String? = null, isLive: Boolean = false) :
        this({ Supply.net(address, sound, headers, null, isLive, true, it) {} }, null, emptyList())

    /** What's said, line by line. They only make sense together with their times. */
    private class Line(val from: Double, val to: Double, val text: String)
    private class Words(val name: String, val stream: Int, val lines: List<Line>?)

    var wantsToPlay by mutableStateOf(false); private set
    private var isReady by mutableStateOf(false)
    val isPlaying: Boolean get() = wantsToPlay && isReady && !hasEnded && error == null
    val isWaiting: Boolean get() = !isReady && !hasEnded && error == null
    var hasEnded by mutableStateOf(false); private set
    val hasPicture: Boolean get() = show?.hasPicture == true
    /** Why it can't be played, in words for people. */
    var error by mutableStateOf<String?>(null); private set
    private var expected by mutableStateOf(IntSize.Zero)
    /** Upright and with square pixels. Zero when there's nothing to see. */
    val size: IntSize get() = show?.size?.takeIf { it.width > 0 } ?: expected
    /** In seconds, 0 while it isn't known. */
    var duration by mutableDoubleStateOf(0.0); private set
    var tags by mutableStateOf<Map<String, String>>(emptyMap()); private set
    var about by mutableStateOf<About?>(null); private set
    var show by mutableStateOf<Show?>(null); private set

    private var speedNow by mutableStateOf(1f)
    var speed: Float get() = speedNow; set(value) { speedNow = value; if (!isGone) voice.speed(value) }
    private var volumeNow by mutableStateOf(1f)
    var volume: Float get() = volumeNow; set(value) { volumeNow = value; if (!isGone) voice.volume(value) }

    // Subtitles, by their place in [texts].
    private var words by mutableStateOf<List<Words>>(emptyList())
    val texts: List<String> get() = words.map { it.name }
    var text by mutableStateOf<Int?>(if (outside.isEmpty()) null else 0)
    /** What's to be read right now. */
    var cues by mutableStateOf<List<String>>(emptyList()); private set
    /** Languages, by their names. */
    var sounds by mutableStateOf<List<String>>(emptyList()); private set
    private var soundNumbers = emptyList<Int>()
    private var soundNow by mutableStateOf(0)
    var sound: Int get() = soundNow; set(value) {
        val number = soundNumbers.getOrNull(value) ?: return
        if (value == soundNow || isGone) return
        soundNow = value
        Speaker.feedChoose(supply.sound.pointer, number)
        go(position, false)
    }

    private val voice = Voice(::told)
    private var item = 1
    private var place = 0.0
    private var isGone = false
    private var supply = open(0.0)
    /** Somebody drags the bar faster than pictures can be found: only the last place matters. */
    private var next: Pair<Double, Boolean>? = null
    private var went = 0L
    private val patience = Timer(350) { next?.let { (to, rough) -> next = null; go(to, rough) } }.apply { isRepeats = false }

    init { begin(0.0); if (outside.isNotEmpty()) thread(name = "Subtitles", isDaemon = true) { val found = outside.map(::read); EventQueue.invokeLater { if (!isGone) { words = found + words.filter { it.lines == null } } } } }

    private fun begin(at: Double) {
        show = supply.look?.let { look -> Show(look) { position } }
        voice.put(item, supply.sound, supply.look, at)
        place = at
    }

    /** The second that's heard, and seen, right now. Cheap. It isn't watched: ask again. */
    val position: Double get() {
        if (hasEnded && duration > 0) return duration
        if (!isGone) voice.place(item).let { if (it > place && next == null) place = it }
        return if (duration > 0) min(place, duration) else place
    }
    fun play() {
        if (isGone) return
        if (error != null) { error = null; val at = position; show?.end(); supply.end(); supply = open(at); item++; isReady = false; begin(at) }
        wantsToPlay = true
        if (hasEnded) seek(0.0)
        voice.play(true)
    }
    fun pause() { wantsToPlay = false; if (!isGone) voice.play(false) }
    /** Exactly there. */
    fun seek(to: Double) = ask(to, false)
    /** About there, but at once: for a bar that's being dragged. End it with [seek]. */
    fun scrub(to: Double) = ask(to, true)
    private fun ask(to: Double, rough: Boolean) {
        if (isGone) return
        val at = to.coerceIn(0.0, if (duration > 0) duration else Double.MAX_VALUE)
        place = at
        hasEnded = false
        if (error != null) return
        if (!isReady && System.nanoTime() - went < 300_000_000 && about != null) { next = at to rough; patience.restart() } else go(at, rough)
    }
    private fun go(at: Double, rough: Boolean) {
        if (isGone) return
        went = System.nanoTime()
        next = null
        patience.stop()
        place = at
        hasEnded = false
        isReady = false
        voice.seek(item, at, rough)
        supply.moved()
    }
    fun release() {
        if (isGone) return
        isGone = true
        wantsToPlay = false
        patience.stop()
        voice.end()
        show?.end()
        supply.end()
    }

    private fun told(what: Int, item: Int, value: Double) {
        if (item != this.item) return
        when (what) {
            Voice.READY -> { if (about == null) learn(); isReady = true; next?.let { (to, rough) -> go(to, rough) } }
            Voice.WAITING -> isReady = false
            Voice.LENGTH -> duration = value
            Voice.ENDED -> { hasEnded = true; wantsToPlay = false; voice.play(false) }
            Voice.BROKE -> { position; isReady = false; wantsToPlay = false; voice.play(false); error = problem(value.toInt(), supply.problem).replace("this kind of sound", "this kind of file") }
        }
    }
    private fun learn() {
        val sound = supply.sound.about() ?: return
        val look = (if (supply.look === supply.sound) sound else supply.look?.about()) ?: sound
        about = look
        duration = supply.length
        tags = look.tags
        look.tracks.firstOrNull { it.kind == "video" && !it.isCover }?.let { expected = if (it.turn % 180 == 0) IntSize(it.width, it.height) else IntSize(it.height, it.width) }
        val all = sound.tracks.filter { it.kind == "audio" }
        soundNumbers = all.map { it.number }
        sounds = all.mapIndexed { n, it -> it.title.ifEmpty { language(it.language) ?: "Sound ${n + 1}" } }
        soundNow = max(0, soundNumbers.indexOf(supply.sound.sound))
        words = words + look.tracks.filter { it.kind == "text" }.mapIndexed { n, it -> Words(it.title.ifEmpty { language(it.language) ?: "Subtitles ${n + 1}" }, it.number, null) }
    }
    private fun language(code: String) = code.takeIf { it.isNotEmpty() && it != "und" }?.let { short[it] ?: it }?.let { Locale.forLanguageTag(it).getDisplayLanguage(Locale.ENGLISH).takeIf { name -> name.isNotEmpty() && name != it } }
    /** A file with subtitles that lies beside the film. */
    private fun read(from: File): Words {
        val name = from.nameWithoutExtension.removePrefix(file?.nameWithoutExtension.orEmpty()).trim('.', ' ', '-', '_')
        val all = Speaker.words(from.path.encodeToByteArray())?.let { String(it, Charsets.UTF_8).split('\n') }.orEmpty()
        return Words(name.ifEmpty { "Subtitles" }, -1, all.chunked(3).filter { it.size == 3 }.map { Line(it[0].toDouble(), it[1].toDouble(), it[2].replace('\u001F', '\n')) }.sortedBy { it.from })
    }
    companion object {
        /** Files write languages with three letters, Java knows them by two. Some have two names with three. */
        private val short by lazy { Locale.getISOLanguages().associateBy { Locale.of(it).isO3Language } + "alb sq arm hy baq eu bur my chi zh cze cs dut nl fre fr geo ka ger de gre el ice is mac mk mao mi may ms per fa rum ro slo sk tib bo wel cy".split(' ').chunked(2).associate { (a, b) -> a to b } }
    }
    /** Looks which words belong to this moment. [MovieView] does it with every picture. */
    fun look() {
        if (show?.hasFailed == true && error == null) { error = "This PC can't play this kind of film."; pause() }
        val shown = text?.let(words::getOrNull)
        val at = position
        val new = when {
            shown == null || isGone -> emptyList()
            shown.lines != null -> shown.lines.filter { at >= it.from && at < it.to }.map { it.text }
            else -> supply.look?.let { Speaker.feedWords(it.pointer, shown.stream, at) }?.let { listOf(String(it, Charsets.UTF_8)) }.orEmpty()
        }
        if (new != cues) cues = new
    }
}

/** The picture of a [movie]. What else belongs to it, like subtitles, is drawn by whoever shows it. */
@Composable fun MovieView(movie: Movie, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Fit) {
    LaunchedEffect(movie) { while (true) { movie.look(); delay(if (movie.isPlaying) 25 else 100) } }
    val show = movie.show
    if (show == null) Spacer(modifier) else ShowView(show, modifier, scale) { movie.isPlaying || movie.isWaiting }
}

// MARK: Stills and facts

/** A picture of a film near [seconds], no side longer than [maxSide]. Fast: it takes the nearest picture that stands for itself, unless it has to be [exact]. Not on the main thread. */
fun frameAt(file: File, seconds: Double, maxSide: Int, exact: Boolean = false): Bitmap? = still(file.path, seconds, maxSide, maxSide, exact)
internal fun still(path: String, seconds: Double, width: Int, height: Int, exact: Boolean): Bitmap? {
    val info = DoubleArray(32)
    val frame = Speaker.still(path.encodeToByteArray(), seconds, max(2, width), max(2, height), exact, info)
    if (frame == 0L) return null
    val shot = Shot(frame, info)
    return try { drawn(shot, max(width, height)) } finally { shot.close() }
}

/** Everything a file says about itself: kinds, rates, tags, tracks. Null when it isn't a media file. Its cover: [Tags.cover]. */
fun facts(file: File): About? = About.of(file.path)
