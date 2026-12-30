package com.transformer.anyformat.core

import android.graphics.Bitmap
import java.io.BufferedOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** A 3D model as triangles. */
class Model {
    /** x, y and z of every point; y is up. */
    var points = FloatArray(0)
    /** Three points for every triangle. */
    var corners = IntArray(0)
    /** Where in the picture each corner lies, two numbers from 0 to 1 with 0 at the bottom. */
    var places: FloatArray? = null
    /** Which of the [paints] a triangle has. */
    var painted: IntArray? = null
    val paints = ArrayList<Paint>()
    /** One colour for every point, instead. */
    var colors: IntArray? = null
    class Paint(val color: Int, val picture: ByteArray? = null)
    val count get() = corners.size / 3
}

object Models {
    val readable = setOf("obj", "stl", "ply", "usd", "usda", "usdc", "usdz")
    val targets = listOf("usdz", "obj", "stl", "ply", "usdc", "usda")
    private const val GRAY = 0xFFBFBFC6.toInt()
    private val failure get() = AppError("This 3D model couldn't be read.")

    fun read(file: File): Model {
        val model = try {
            when (file.extension.lowercase()) {
                "obj" -> obj(file)
                "stl" -> stl(file)
                "ply" -> ply(file)
                "usd", "usda", "usdc", "usdz" -> Usd.read(file)
                else -> throw failure
            }
        } catch (_: IndexOutOfBoundsException) { throw failure } catch (_: NumberFormatException) { throw failure } catch (_: java.nio.BufferUnderflowException) { throw failure } catch (_: IllegalArgumentException) { throw failure }
        if (model.count == 0 || model.corners.any { it < 0 || it >= model.points.size / 3 }) throw failure
        return model
    }

    /** Lists that grow without a box around every number. */
    internal class Floats { var d = FloatArray(1024); var size = 0; fun add(v: Float) { if (size == d.size) d = d.copyOf(size * 2); d[size++] = v }; fun done() = d.copyOf(size) }
    internal class Ints { var d = IntArray(1024); var size = 0; fun add(v: Int) { if (size == d.size) d = d.copyOf(size * 2); d[size++] = v }; fun done() = d.copyOf(size) }
    private fun rgb(r: Float, g: Float, b: Float) = (255 shl 24) or ((r.coerceIn(0f, 1f) * 255).toInt() shl 16) or ((g.coerceIn(0f, 1f) * 255).toInt() shl 8) or (b.coerceIn(0f, 1f) * 255).toInt()

    // MARK: Reading

    private fun obj(file: File): Model {
        val model = Model()
        val points = Floats(); val colors = Ints(); val uv = Floats(); val corners = Ints(); val places = Floats(); val painted = Ints()
        val names = HashMap<String, Int>()
        var paint = -1
        var hasPlaces = false
        file.bufferedReader().useLines { lines ->
            var before = ""
            for (raw in lines) {
                if (raw.endsWith("\\")) { before += raw.dropLast(1) + " "; continue }
                val p = (before + raw).trim().split(' ', '\t').filter { it.isNotEmpty() }
                before = ""
                when (p.firstOrNull()) {
                    "v" -> { for (i in 1..3) points.add(p[i].toFloat()); if (p.size >= 7) colors.add(rgb(p[4].toFloat(), p[5].toFloat(), p[6].toFloat())) }
                    "vt" -> { uv.add(p[1].toFloat()); uv.add(p.getOrNull(2)?.toFloat() ?: 0f) }
                    "f" -> {
                        val face = p.drop(1).map { corner -> corner.split('/').map { it.toIntOrNull() ?: 0 } }
                        fun corner(c: List<Int>) {
                            corners.add(if (c[0] < 0) points.size / 3 + c[0] else c[0] - 1)
                            val t = (c.getOrNull(1) ?: 0).let { if (it < 0) uv.size / 2 + it else it - 1 }
                            if (t >= 0 && t * 2 + 1 < uv.size) { hasPlaces = true; places.add(uv.d[t * 2]); places.add(uv.d[t * 2 + 1]) } else { places.add(0f); places.add(0f) }
                        }
                        for (i in 2 until face.size) { corner(face[0]); corner(face[i - 1]); corner(face[i]); painted.add(paint) }
                    }
                    "usemtl" -> paint = names[p.drop(1).joinToString(" ")] ?: -1
                    "mtllib" -> materials(File(file.parentFile, p.drop(1).joinToString(" ")), names, model)
                }
            }
        }
        model.points = points.done()
        model.corners = corners.done()
        if (colors.size * 3 == points.size) model.colors = colors.done()
        if (model.paints.isNotEmpty()) model.painted = painted.done()
        if (hasPlaces) model.places = places.done()
        return model
    }
    private fun materials(file: File, names: HashMap<String, Int>, model: Model) {
        if (!file.isFile || file.canonicalFile.parentFile != file.parentFile?.canonicalFile) return
        var name: String? = null
        var color = GRAY
        var picture: ByteArray? = null
        fun done() { name?.let { names[it] = model.paints.size; model.paints += Model.Paint(color, picture) }; color = GRAY; picture = null }
        for (line in file.readLines()) {
            val p = line.trim().split(Regex("\\s+"))
            when (p[0]) {
                "newmtl" -> { done(); name = p.drop(1).joinToString(" ") }
                "Kd" -> if (p.size > 3) color = rgb(p[1].toFloat(), p[2].toFloat(), p[3].toFloat())
                "map_Kd" -> picture = File(file.parentFile, p.last().replace('\\', '/')).takeIf { it.isFile }?.readBytes()
            }
        }
        done()
    }

    private fun stl(file: File): Model {
        val d = file.readBytes()
        val b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN)
        val points = Floats(); val corners = Ints()
        val same = HashMap<Triple<Float, Float, Float>, Int>()
        // In STL every triangle has corners of its own; joined together they can be shaded smoothly.
        fun add(x: Float, y: Float, z: Float) { corners.add(same.getOrPut(Triple(x, y, z)) { points.add(x); points.add(y); points.add(z); points.size / 3 - 1 }) }
        // "solid" in front should mean text, but isn't always true. The size is.
        if (d.size >= 84 && 84 + 50L * b.getInt(80) == d.size.toLong()) for (i in 0 until b.getInt(80)) for (c in 0..2) { val at = 84 + i * 50 + 12 + c * 12; add(b.getFloat(at), b.getFloat(at + 4), b.getFloat(at + 8)) }
        else for (line in String(d, Charsets.ISO_8859_1).lineSequence()) { val p = line.trim().split(' ', '\t').filter { it.isNotEmpty() }; if (p.firstOrNull() == "vertex") add(p[1].toFloat(), p[2].toFloat(), p[3].toFloat()) }
        return Model().apply { this.points = points.done(); this.corners = corners.done().let { it.copyOf(it.size / 3 * 3) } }
    }

    private fun ply(file: File): Model {
        val d = file.readBytes()
        class Field(val name: String, val type: String, /** How long a list is. */ val count: String?)
        class Element(val name: String, val count: Int, val fields: ArrayList<Field> = ArrayList())
        val elements = ArrayList<Element>()
        var form = ""
        var at = 0
        while (true) {
            val end = (at until d.size).firstOrNull { d[it] == 10.toByte() } ?: throw failure
            val p = String(d, at, end - at, Charsets.ISO_8859_1).trim().split(' ').filter { it.isNotEmpty() }
            at = end + 1
            when (p.firstOrNull()) { "format" -> form = p[1]; "element" -> elements += Element(p[1], p[2].toInt()); "property" -> elements.last().fields += if (p[1] == "list") Field(p[4], p[3], p[2]) else Field(p[2], p[1], null); "end_header" -> break }
        }
        val b = ByteBuffer.wrap(d).order(if (form == "binary_big_endian") ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN)
        b.position(at)
        val words = if (form == "ascii") java.util.StringTokenizer(String(d, at, d.size - at, Charsets.ISO_8859_1)) else null
        fun value(type: String): Double = words?.nextToken()?.toDouble() ?: when (type) {
            "char", "int8" -> b.get().toDouble(); "uchar", "uint8" -> (b.get().toInt() and 255).toDouble(); "short", "int16" -> b.getShort().toDouble(); "ushort", "uint16" -> (b.getShort().toInt() and 0xFFFF).toDouble()
            "int", "int32" -> b.getInt().toDouble(); "uint", "uint32" -> (b.getInt().toLong() and 0xFFFFFFFFL).toDouble(); "float", "float32" -> b.getFloat().toDouble(); "double", "float64" -> b.getDouble(); else -> throw failure
        }
        val model = Model()
        val corners = Ints()
        for (e in elements) {
            val isVertex = e.name == "vertex"
            val xyz = listOf("x", "y", "z").map { n -> e.fields.indexOfFirst { it.name == n } }
            val color = listOf("red", "green", "blue").map { n -> e.fields.indexOfFirst { it.name == n } }
            if (isVertex) { model.points = FloatArray(e.count * 3); if (color.all { it >= 0 }) model.colors = IntArray(e.count) }
            val row = DoubleArray(e.fields.size)
            for (n in 0 until e.count) {
                for ((i, f) in e.fields.withIndex()) {
                    if (f.count == null) { row[i] = value(f.type); continue }
                    val size = value(f.count).toInt()
                    val list = IntArray(size) { value(f.type).toInt() }
                    if (e.name == "face" && f.name.startsWith("vertex_ind")) for (k in 2 until size) { corners.add(list[0]); corners.add(list[k - 1]); corners.add(list[k]) }
                }
                if (!isVertex) continue
                for (k in 0..2) model.points[n * 3 + k] = row[xyz[k]].toFloat()
                model.colors?.let { c -> val isWhole = e.fields[color[0]].type.let { it != "float" && it != "float32" && it != "double" }; val v = color.map { (row[it] / if (isWhole) 255.0 else 1.0).toFloat() }; c[n] = rgb(v[0], v[1], v[2]) }
            }
        }
        model.corners = corners.done()
        return model
    }

    // MARK: Writing

    private fun Float.said(): String = if (this == toLong().toFloat() && abs(this) < 1e6f) toLong().toString() else toString()

    fun write(model: Model, target: File, ext: String) {
        when (ext) {
            "obj" -> target.bufferedWriter().use { out ->
                out.write("# Transformer\n")
                val colors = model.colors
                for (i in 0 until model.points.size / 3) { out.write("v ${model.points[i * 3].said()} ${model.points[i * 3 + 1].said()} ${model.points[i * 3 + 2].said()}"); colors?.get(i)?.let { c -> out.write(listOf(16, 8, 0).joinToString("") { " " + String.format(Locale.ROOT, "%.4f", (c shr it and 255) / 255.0) }) }; out.write("\n") }
                val places = model.places
                if (places != null) for (i in 0 until places.size / 2) out.write("vt ${places[i * 2].said()} ${places[i * 2 + 1].said()}\n")
                for (t in 0 until model.count) { out.write("f"); for (k in 0..2) { val c = t * 3 + k; out.write(" ${model.corners[c] + 1}"); if (places != null) out.write("/${c + 1}") }; out.write("\n") }
            }
            "stl" -> BufferedOutputStream(target.outputStream(), 1 shl 16).use { out ->
                out.write(ByteArray(80).also { "Transformer".encodeToByteArray().copyInto(it) })
                val b = ByteBuffer.allocate(50).order(ByteOrder.LITTLE_ENDIAN)
                out.write(b.putInt(0, model.count).array(), 0, 4)
                for (t in 0 until model.count) {
                    b.clear()
                    for (v in normal(model, t)) b.putFloat(v)
                    for (k in 0..2) for (x in 0..2) b.putFloat(model.points[model.corners[t * 3 + k] * 3 + x])
                    out.write(b.putShort(0).array())
                }
            }
            "ply" -> BufferedOutputStream(target.outputStream(), 1 shl 16).use { out ->
                val colors = model.colors
                out.write(("ply\nformat binary_little_endian 1.0\ncomment Transformer\nelement vertex ${model.points.size / 3}\nproperty float x\nproperty float y\nproperty float z\n" + (if (colors != null) "property uchar red\nproperty uchar green\nproperty uchar blue\n" else "") +
                    "element face ${model.count}\nproperty list uchar int vertex_indices\nend_header\n").encodeToByteArray())
                val b = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until model.points.size / 3) { b.clear(); for (x in 0..2) b.putFloat(model.points[i * 3 + x]); colors?.get(i)?.let { c -> b.put((c shr 16).toByte()); b.put((c shr 8).toByte()); b.put(c.toByte()) }; out.write(b.array(), 0, b.position()) }
                for (t in 0 until model.count) { b.clear(); b.put(3); for (k in 0..2) b.putInt(model.corners[t * 3 + k]); out.write(b.array(), 0, 13) }
            }
            else -> Usd.write(model, target, ext)
        }
    }

    internal fun normal(m: Model, t: Int): FloatArray {
        val a = m.corners[t * 3] * 3; val b = m.corners[t * 3 + 1] * 3; val c = m.corners[t * 3 + 2] * 3
        val p = m.points
        val ux = p[b] - p[a]; val uy = p[b + 1] - p[a + 1]; val uz = p[b + 2] - p[a + 2]
        val vx = p[c] - p[a]; val vy = p[c + 1] - p[a + 1]; val vz = p[c + 2] - p[a + 2]
        val x = uy * vz - uz * vy; val y = uz * vx - ux * vz; val z = ux * vy - uy * vx
        val long = sqrt(x * x + y * y + z * z)
        return if (long > 0) floatArrayOf(x / long, y / long, z / long) else floatArrayOf(0f, 0f, 1f)
    }

    // MARK: Drawing

    /** From the front, a little from the right and from above, on nothing. */
    fun draw(model: Model, size: Int = 1600, turn: Double = 30.0, tilt: Double = 20.0): Bitmap {
        val n = size * 2  // twice as large first, which smooths the edges
        val count = model.points.size / 3
        val low = FloatArray(3) { Float.MAX_VALUE }; val high = FloatArray(3) { -Float.MAX_VALUE }
        for (i in 0 until count) for (x in 0..2) { val v = model.points[i * 3 + x]; if (v.isFinite()) { low[x] = min(low[x], v); high[x] = max(high[x], v) } }
        val middle = FloatArray(3) { (low[it] + high[it]) / 2 }
        val radius = max(1e-6f, sqrt((0..2).sumOf { ((high[it] - low[it]) / 2).toDouble().let { v -> v * v } }).toFloat())
        val ct = cos(Math.toRadians(turn)).toFloat(); val st = sin(Math.toRadians(turn)).toFloat()
        val ca = cos(Math.toRadians(tilt)).toFloat(); val sa = sin(Math.toRadians(tilt)).toFloat()
        /** Turned so that the camera looks along -z. */
        fun turned(x: Float, y: Float, z: Float, out: FloatArray, at: Int) { val x1 = x * ct - z * st; val z1 = x * st + z * ct; out[at] = x1; out[at + 1] = y * ca - z1 * sa; out[at + 2] = y * sa + z1 * ca }
        val seen = FloatArray(count * 3)
        val far = 3.4f
        for (i in 0 until count) {
            turned((model.points[i * 3] - middle[0]) / radius, (model.points[i * 3 + 1] - middle[1]) / radius, (model.points[i * 3 + 2] - middle[2]) / radius, seen, i * 3)
            val by = n * 0.47f * far / (far - seen[i * 3 + 2]) * 0.95f
            seen[i * 3] = n / 2f + seen[i * 3] * by
            seen[i * 3 + 1] = n / 2f - seen[i * 3 + 1] * by
        }
        val flat = FloatArray(model.count * 3)
        val v = FloatArray(3)
        for (t in 0 until model.count) { val m = normal(model, t); turned(m[0], m[1], m[2], v, 0); v.copyInto(flat, t * 3) }
        val normals = smooth(model, flat)
        val pictures = model.paints.map { it.picture?.let { p -> Images.decode(p, 2048) }?.let { b -> IntArray(b.width * b.height).also { px -> b.getPixels(px, 0, b.width, 0, 0, b.width, b.height) } to b.width } }
        val depth = FloatArray(n * n) { -Float.MAX_VALUE }
        val pixels = IntArray(n * n)
        for (t in 0 until model.count) {
            val a = model.corners[t * 3]; val b = model.corners[t * 3 + 1]; val c = model.corners[t * 3 + 2]
            val ax = seen[a * 3]; val ay = seen[a * 3 + 1]; val bx = seen[b * 3]; val by = seen[b * 3 + 1]; val cx = seen[c * 3]; val cy = seen[c * 3 + 1]
            val area = (bx - ax) * (cy - ay) - (by - ay) * (cx - ax)
            if (area == 0f || !area.isFinite()) continue
            val paint = model.painted?.get(t)?.takeIf { it >= 0 }
            val base = if (paint != null) model.paints[paint].color else GRAY
            val picture = paint?.let { pictures[it] }?.takeIf { model.places != null }
            for (y in max(0, min(ay, min(by, cy)).toInt())..min(n - 1, max(ay, max(by, cy)).toInt() + 1)) for (x in max(0, min(ax, min(bx, cx)).toInt())..min(n - 1, max(ax, max(bx, cx)).toInt() + 1)) {
                val px = x + 0.5f; val py = y + 0.5f
                val wa = ((bx - px) * (cy - py) - (by - py) * (cx - px)) / area
                val wb = ((cx - px) * (ay - py) - (cy - py) * (ax - px)) / area
                val wc = 1 - wa - wb
                if (wa < 0 || wb < 0 || wc < 0) continue
                val z = wa * seen[a * 3 + 2] + wb * seen[b * 3 + 2] + wc * seen[c * 3 + 2]
                val at = y * n + x
                if (z <= depth[at]) continue
                depth[at] = z
                var color = base
                if (picture != null) {
                    val u = model.places!!
                    val (px2, wide) = picture
                    val high2 = px2.size / wide
                    val s = wa * u[t * 6] + wb * u[t * 6 + 2] + wc * u[t * 6 + 4]
                    val r = 1 - (wa * u[t * 6 + 1] + wb * u[t * 6 + 3] + wc * u[t * 6 + 5])
                    color = px2[(Math.floorMod((r * high2).toInt(), high2)) * wide + Math.floorMod((s * wide).toInt(), wide)]
                } else model.colors?.let { cs -> color = (0..2).fold(255) { all, k -> val shift = 16 - k * 8; (all shl 8) or (wa * (cs[a] shr shift and 255) + wb * (cs[b] shr shift and 255) + wc * (cs[c] shr shift and 255)).toInt().coerceIn(0, 255) } }
                var nx = wa * normals[t * 9] + wb * normals[t * 9 + 3] + wc * normals[t * 9 + 6]
                var ny = wa * normals[t * 9 + 1] + wb * normals[t * 9 + 4] + wc * normals[t * 9 + 7]
                var nz = wa * normals[t * 9 + 2] + wb * normals[t * 9 + 5] + wc * normals[t * 9 + 8]
                val long = sqrt(nx * nx + ny * ny + nz * nz).let { if (it > 0) it else 1f }
                nx /= long; ny /= long; nz /= long
                // Many models have triangles that face the wrong way; they're lit all the same.
                if (nz < 0) { nx = -nx; ny = -ny; nz = -nz }
                val light = 0.28f + 0.62f * max(0f, nx * -0.35f + ny * 0.55f + nz * 0.76f) + 0.18f * max(0f, nx * 0.8f + nz * 0.4f)
                pixels[at] = (255 shl 24) or (min(255, ((color shr 16 and 255) * light).toInt()) shl 16) or (min(255, ((color shr 8 and 255) * light).toInt()) shl 8) or min(255, ((color and 255) * light).toInt())
            }
        }
        val large = Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888)
        return Images.resized(large, size, size).also { large.recycle() }
    }

    /** Round things look round when neighbouring triangles share their light, but edges stay edges. Three directions for every triangle. */
    private fun smooth(model: Model, flat: FloatArray): FloatArray {
        val out = FloatArray(model.count * 9)
        // All the corners at each point, as chains.
        val first = IntArray(model.points.size / 3) { -1 }
        val next = IntArray(model.corners.size)
        for (c in model.corners.indices) { next[c] = first[model.corners[c]]; first[model.corners[c]] = c }
        for (c in model.corners.indices) {
            val t = c / 3 * 3
            var x = 0f; var y = 0f; var z = 0f
            var other = first[model.corners[c]]
            var turns = 0
            while (other >= 0 && turns++ < 64) { val o = other / 3 * 3; if (flat[t] * flat[o] + flat[t + 1] * flat[o + 1] + flat[t + 2] * flat[o + 2] > 0.7f) { x += flat[o]; y += flat[o + 1]; z += flat[o + 2] }; other = next[other] }
            if (x == 0f && y == 0f && z == 0f) { x = flat[t]; y = flat[t + 1]; z = flat[t + 2] }
            out[c * 3] = x; out[c * 3 + 1] = y; out[c * 3 + 2] = z
        }
        return out
    }
}
