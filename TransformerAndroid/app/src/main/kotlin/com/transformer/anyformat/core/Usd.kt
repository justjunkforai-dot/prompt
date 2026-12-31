package com.transformer.anyformat.core

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import kotlin.math.cos
import kotlin.math.sin

/** Pixar's Universal Scene Description: as text (usda), packed (usdc), or either in a zip with its pictures (usdz). */
internal object Usd {
    /** Something in the scene, with everything that's said about it. */
    class Prim(val type: String, val name: String) { val values = HashMap<String, Any?>(); val children = ArrayList<Prim>(); var parent: Prim? = null }
    private val failure get() = AppError("This 3D model couldn't be read.")

    fun read(file: File): Model {
        val head = FileKind.readHead(file, 8)
        if (head.size == 8 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()) return Package(file).use { zip ->
            val scene = zip.members.filter { it.substringAfterLast('.').lowercase() in setOf("usda", "usdc", "usd") }.minByOrNull { it.count { c -> c == '/' } } ?: throw failure
            val near = scene.substringBeforeLast('/', "")
            model(scene(zip.data(scene) ?: throw failure)) { zip.data("$near/$it") ?: zip.data(it) }
        }
        return model(scene(file.readBytes())) { path -> File(file.parentFile, path).takeIf { it.isFile && Paths.inside(it.canonicalFile, file.absoluteFile.parentFile!!.canonicalFile) != null }?.readBytes() }
    }
    private fun scene(d: ByteArray): Prim = if (d.size > 8 && String(d, 0, 8, Charsets.ISO_8859_1) == "PXR-USDC") Crate(d).read() else UsdText(String(d, Charsets.UTF_8)).read()

    // MARK: From the scene to triangles

    private fun floats(v: Any?): FloatArray? = when (v) { is FloatArray -> v; is DoubleArray -> FloatArray(v.size) { v[it].toFloat() }; is Number -> floatArrayOf(v.toFloat()); is List<*> -> { val out = Models.Floats(); fun walk(x: Any?) { when (x) { is Number -> out.add(x.toFloat()); is List<*> -> x.forEach(::walk); is FloatArray -> x.forEach(out::add) } }; walk(v); out.done() }; else -> null }
    private fun ints(v: Any?): IntArray? = when (v) { is IntArray -> v; is List<*> -> IntArray(v.size) { (v[it] as? Number)?.toInt() ?: 0 }; else -> null }

    private fun model(root: Prim, file: (String) -> ByteArray?): Model {
        val model = Model()
        val points = Models.Floats(); val corners = Models.Ints(); val places = Models.Floats(); val painted = Models.Ints()
        val known = HashMap<String, Int>()
        var hasPlaces = false
        fun find(path: String): Prim? = path.trim('/').split('/').fold(root as Prim?) { at, name -> at?.children?.firstOrNull { it.name == name } }
        fun source(v: Any?): String? = (v as? String ?: (v as? List<*>)?.firstOrNull() as? String)?.trim('<', '>')
        fun paint(material: String): Int = known.getOrPut(material) {
            val m = find(material) ?: return@getOrPut -1
            var color = 0xFFBFBFC6.toInt()
            var picture: ByteArray? = null
            fun walk(p: Prim) {
                floats(p.values["inputs:diffuseColor"])?.takeIf { it.size >= 3 }?.let { c -> color = (255 shl 24) or c.take(3).fold(0) { all, v -> (all shl 8) or (Math.pow(v.coerceIn(0f, 1f).toDouble(), 1 / 2.2) * 255).toInt() } }
                source(p.values["inputs:diffuseColor.connect"])?.let { find(it.substringBefore('.')) }?.let { (it.values["inputs:file"] as? String)?.trim('@')?.removePrefix("./")?.let(file)?.let { data -> picture = data } }
                p.children.forEach(::walk)
            }
            walk(m)
            model.paints += Model.Paint(color, picture)
            model.paints.size - 1
        }
        val isZUp = root.values["upAxis"].toString().trim('"') == "Z"
        fun walk(prim: Prim, above: DoubleArray, material: String?) {
            if (prim.values["visibility"].toString().trim('"') == "invisible" || prim.values["purpose"].toString().trim('"') == "guide" || prim.values["active"] == false) return
            val here = place(prim, above)
            val mine = source(prim.values["material:binding"]) ?: material
            if (prim.type == "Mesh") mesh(prim, here, mine?.let(::paint) ?: -1, points, corners, places, painted).let { hasPlaces = hasPlaces || it }
            for (child in prim.children) walk(child, here, mine)
        }
        val start = if (isZUp) doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, 0.0, -1.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0) else identity
        for (child in root.children) walk(child, start, null)
        model.points = points.done()
        model.corners = corners.done()
        if (model.paints.isNotEmpty()) model.painted = painted.done()
        if (hasPlaces) model.places = places.done()
        return model
    }

    private fun mesh(prim: Prim, m: DoubleArray, paint: Int, points: Models.Floats, corners: Models.Ints, places: Models.Floats, painted: Models.Ints): Boolean {
        val p = floats(prim.values["points"]) ?: return false
        val counts = ints(prim.values["faceVertexCounts"]) ?: return false
        val list = ints(prim.values["faceVertexIndices"]) ?: return false
        val start = points.size / 3
        for (i in 0 until p.size / 3) for (k in 0..2) points.add((p[i * 3] * m[k] + p[i * 3 + 1] * m[4 + k] + p[i * 3 + 2] * m[8 + k] + m[12 + k]).toFloat())
        val name = prim.values.keys.firstOrNull { it == "primvars:st" } ?: prim.values.keys.firstOrNull { it.startsWith("primvars:") && !it.endsWith(":indices") && ("st" in it || "UV" in it) }
        val uv = floats(prim.values[name])
        val order = ints(prim.values["$name:indices"])
        val left = prim.values["orientation"].toString().trim('"') == "leftHanded"
        fun corner(at: Int) {
            corners.add(start + list[at])
            // Said for every corner, or for every point.
            var n = if (order != null) order.getOrElse(if (order.size == list.size) at else list[at]) { -1 } else if (uv != null && uv.size / 2 == list.size) at else list[at]
            if (uv == null || n < 0 || n * 2 + 1 >= uv.size) n = -1
            places.add(if (n < 0) 0f else uv!![n * 2]); places.add(if (n < 0) 0f else uv!![n * 2 + 1])
        }
        var at = 0
        for (count in counts) {
            if (at + count > list.size) break
            for (k in 2 until count) { corner(at); if (left) { corner(at + k); corner(at + k - 1) } else { corner(at + k - 1); corner(at + k) }; painted.add(paint) }
            at += count
        }
        return uv != null
    }

    private val identity = DoubleArray(16) { if (it % 5 == 0) 1.0 else 0.0 }
    /** Points are rows here, so what comes first stands on the left. */
    private fun times(a: DoubleArray, b: DoubleArray) = DoubleArray(16) { i -> (0..3).sumOf { a[i / 4 * 4 + it] * b[it * 4 + i % 4] } }
    private fun turned(axis: Int, degrees: Double): DoubleArray {
        val c = cos(Math.toRadians(degrees)); val s = sin(Math.toRadians(degrees))
        val i = (axis + 1) % 3; val j = (axis + 2) % 3
        return identity.copyOf().also { it[i * 4 + i] = c; it[i * 4 + j] = s; it[j * 4 + i] = -s; it[j * 4 + j] = c }
    }
    private fun place(prim: Prim, above: DoubleArray): DoubleArray {
        var all = above
        for (step in (prim.values["xformOpOrder"] as? List<*>).orEmpty().map { it.toString().trim('"') }) {
            if (step == "!resetXformStack!") { all = identity; continue }
            if (step.startsWith("!invert!")) continue
            val v = floats(prim.values[step]) ?: continue
            fun d(i: Int) = v.getOrElse(i) { 0f }.toDouble()
            val kind = step.split(':').getOrElse(1) { "" }
            val m = when {
                kind == "transform" && v.size == 16 -> DoubleArray(16) { d(it) }
                kind == "translate" -> identity.copyOf().also { for (i in 0..2) it[12 + i] = d(i) }
                kind == "scale" -> identity.copyOf().also { for (i in 0..2) it[i * 5] = if (v.size == 1) d(0) else d(i) }
                kind == "rotateX" -> turned(0, d(0)); kind == "rotateY" -> turned(1, d(0)); kind == "rotateZ" -> turned(2, d(0))
                kind.startsWith("rotate") && v.size == 3 -> kind.drop(6).map { axis -> "XYZ".indexOf(axis).let { turned(it, d(it)) } }.reduce(::times)
                // w comes first in text and last in a packed file, where the reader turns it round.
                kind == "orient" && v.size == 4 -> { val (w, x, y, z) = List(4) { d(it) }; doubleArrayOf(1 - 2 * (y * y + z * z), 2 * (x * y + w * z), 2 * (x * z - w * y), 0.0, 2 * (x * y - w * z), 1 - 2 * (x * x + z * z), 2 * (y * z + w * x), 0.0, 2 * (x * z + w * y), 2 * (y * z - w * x), 1 - 2 * (x * x + y * y), 0.0, 0.0, 0.0, 0.0, 1.0) }
                else -> continue
            }
            all = times(m, all)
        }
        return all
    }

    // MARK: Writing

    fun write(model: Model, target: File, ext: String) {
        when (ext) {
            "usda" -> target.writeText(text(model))
            "usdc" -> target.writeBytes(CrateWriter.write(model))
            "usdz" -> {
                val files = arrayListOf("model.usdc" to CrateWriter.write(model))
                for ((i, paint) in model.paints.withIndex()) if (paint.picture != null && model.places != null) files += picture(i, paint.picture) to paint.picture
                zip(files, target)
            }
            else -> throw AppError("3D models can't become .$ext.")
        }
    }
    fun picture(i: Int, d: ByteArray) = "textures/$i." + if (d[0] == 0x89.toByte()) "png" else "jpg"

    /** Nothing in it is packed, and everything begins at a multiple of 64, so that it can be read right from the file. */
    private fun zip(files: List<Pair<String, ByteArray>>, target: File) = RandomAccessFile(target, "rw").use { f ->
        f.setLength(0)
        val directory = LittleEndian()
        for ((name, data) in files) {
            val at = f.filePointer.toInt()
            val title = name.encodeToByteArray()
            var padding = (64 - (at + 30 + title.size) % 64) % 64
            if (padding in 1..3) padding += 64
            val fields = LittleEndian().add16(10, 0, 0, 0, 0x21).add32(CRC32().apply { update(data) }.value.toInt(), data.size, data.size).add16(title.size, padding).data
            f.write(LittleEndian().add32(0x04034B50).add(fields).add(title).data)
            if (padding > 0) f.write(LittleEndian().add16(0x1986, padding - 4).add(ByteArray(padding - 4)).data)
            f.write(data)
            directory.add32(0x02014B50).add16(10).add(fields.copyOf(fields.size - 2)).add16(0, 0, 0, 0).add32(0, at).add(title)
        }
        val at = f.filePointer.toInt()
        f.write(directory.data)
        f.write(LittleEndian().add32(0x06054B50, 0).add16(files.size, files.size).add32(directory.data.size, at).add16(0).data)
    }

    /** The triangles of every paint; -1 has none. */
    fun parts(model: Model): Map<Int, List<Int>> = (0 until model.count).groupBy { model.painted?.get(it) ?: -1 }.toSortedMap()
    fun linear(c: Int) = listOf(16, 8, 0).map { Math.pow((c shr it and 255) / 255.0, 2.2).toFloat() }

    private fun text(model: Model): String = buildString {
        append("#usda 1.0\n(\n    defaultPrim = \"Model\"\n    upAxis = \"Y\"\n    metersPerUnit = 1\n)\n\ndef Xform \"Model\"\n{\n")
        val p = model.points
        for ((paint, triangles) in parts(model)) {
            append("    def Mesh \"Mesh${paint + 1}\"\n    {\n        uniform token subdivisionScheme = \"none\"\n")
            append("        int[] faceVertexCounts = [").append(triangles.joinToString(", ") { "3" }).append("]\n")
            append("        int[] faceVertexIndices = [")
            for ((i, t) in triangles.withIndex()) append(if (i > 0) ", " else "").append(model.corners[t * 3]).append(", ").append(model.corners[t * 3 + 1]).append(", ").append(model.corners[t * 3 + 2])
            append("]\n        point3f[] points = [")
            for (i in 0 until p.size / 3) append(if (i > 0) ", " else "").append("(${p[i * 3]}, ${p[i * 3 + 1]}, ${p[i * 3 + 2]})")
            append("]\n")
            if (paint >= 0) append("        color3f[] primvars:displayColor = [(${linear(model.paints[paint].color).joinToString(", ")})]\n")
            else model.colors?.let { colors -> append("        color3f[] primvars:displayColor = [").append(colors.joinToString(", ") { "(${linear(it).joinToString(", ")})" }).append("] (\n            interpolation = \"vertex\"\n        )\n") }
            append("    }\n")
        }
        append("}\n")
    }
}

/** Reads the text form: only as much of its grammar as describes things. */
private class UsdText(val s: String) {
    private var i = 0
    /** Whether what comes is a list of whole numbers. */
    private var isWhole = false
    private fun fail(): Nothing = throw IndexOutOfBoundsException()
    private fun skip() { while (i < s.length) { val c = s[i]; if (c.isWhitespace() || c == ';' || c == ',') i++ else if (c == '#') { while (i < s.length && s[i] != '\n') i++ } else break } }
    private fun word(): String { skip(); val from = i; while (i < s.length && (s[i].isLetterOrDigit() || s[i] in "_:.!-+")) i++; if (i == from) fail(); return s.substring(from, i) }
    private fun next(c: Char): Boolean { skip(); if (i < s.length && s[i] == c) { i++; return true }; return false }

    fun read(): Usd.Prim {
        val root = Usd.Prim("", "")
        skip()
        if (next('(')) facts(root)
        while (true) { skip(); if (i >= s.length) return root; statement(root) }
    }
    /** What stands in round brackets behind something: only simple ones matter. */
    private fun facts(prim: Usd.Prim) {
        while (!next(')')) {
            if (i >= s.length) fail()
            if (s[i] == '"' || s[i] == '\'') { string(); continue }
            val name = word()
            if (next('=')) prim.values.putIfAbsent(name, value()) else if (name in setOf("prepend", "append", "add", "delete", "reorder")) { word(); if (next('=')) value() }
        }
    }
    private fun statement(prim: Usd.Prim) {
        var w = word()
        if (w == "def" || w == "over" || w == "class") {
            skip()
            val type = if (s[i] == '"') "" else word()
            skip()
            val child = Usd.Prim(if (w == "class") "class" else type, string())
            child.parent = prim
            if (next('(')) facts(child)
            if (!next('{')) fail()
            while (!next('}')) { if (i >= s.length) fail(); statement(child) }
            if (w != "class") prim.children += child
            return
        }
        if (w == "variantSet") {
            skip(); string(); next('=')
            if (!next('{')) fail()
            // Of several variants the first one is shown.
            var isFirst = true
            while (!next('}')) { skip(); string(); if (next('(')) facts(Usd.Prim("", "")); if (!next('{')) fail(); val into = if (isFirst) prim else Usd.Prim("", ""); while (!next('}')) { if (i >= s.length) fail(); statement(into) }; isFirst = false }
            return
        }
        while (w in setOf("custom", "uniform", "varying", "prepend", "append", "add", "delete", "reorder")) w = word()
        // The type, maybe with brackets, then the name.
        isWhole = w.startsWith("int")
        if (next('[')) next(']')
        skip()
        val name = if (s[i] == '=' || s[i] == '{') w else word()
        if (next('=')) { val v = value(); val old = name.removeSuffix(".timeSamples"); if (name == old) prim.values[name] = v else prim.values.putIfAbsent(old, (v as? Map<*, *>)?.values?.firstOrNull()) }
        if (next('(')) facts(Usd.Prim("", ""))
        else if (next('{')) { var depth = 1; while (depth > 0) { if (i >= s.length) fail(); if (s[i] == '{') depth++; if (s[i] == '}') depth--; i++ } }
    }
    private fun string(): String {
        skip()
        val q = s[i]
        if (q != '"' && q != '\'') fail()
        val fence = if (s.startsWith("$q$q$q", i)) "$q$q$q" else q.toString()
        i += fence.length
        val out = StringBuilder()
        while (!s.startsWith(fence, i)) { if (i >= s.length) fail(); if (s[i] == '\\') i++; out.append(s[i++]) }
        i += fence.length
        return out.toString()
    }
    private fun value(): Any? {
        skip()
        when (val c = s[i]) {
            '"', '\'' -> return string()
            '@' -> { val fence = if (s.startsWith("@@@", i)) "@@@" else "@"; val end = s.indexOf(fence, i + fence.length); if (end < 0) fail(); return s.substring(i + fence.length, end).also { i = end + fence.length } }
            '<' -> { val end = s.indexOf('>', i); if (end < 0) fail(); return s.substring(i + 1, end).also { i = end + 1 } }
            '[', '(' -> {
                i++
                val end = if (c == '[') ']' else ')'
                skip()
                if (s[i] in "-0123456789(") return numbers(end)
                val out = ArrayList<Any?>()
                while (!next(end)) { if (i >= s.length) fail(); out += value() }
                return out
            }
            '{' -> { i++; val out = LinkedHashMap<String, Any?>(); while (!next('}')) { if (i >= s.length) fail(); if (s[i] == '"') { val k = string(); next(':'); out[k] = value(); continue }; val w = word().removeSuffix(":"); next(':'); skip(); if (w[0].isDigit() || w[0] == '-') out[w] = value() else { val key = if (s[i] == '"') string() else word(); if (next('=')) out[key] = value() } }; return out }
        }
        val w = word()
        return w.toDoubleOrNull() ?: when (w) { "true" -> true; "false" -> false; "None" -> null; else -> w }
    }
    /** Millions of numbers, so without anything around them. Brackets inside don't matter: it's known how many belong together. */
    private fun numbers(end: Char): Any? {
        val out = Models.Floats()
        val whole = Models.Ints()
        var depth = 1
        while (depth > 0) {
            skip()
            if (i >= s.length) fail()
            when (s[i]) {
                '(', '[' -> { depth++; i++ }
                ')', ']' -> { depth--; i++ }
                else -> { val from = i; while (i < s.length && s[i] !in ",()[] \n\r\t") i++; val n = s.substring(from, i); if (isWhole) whole.add(n.toIntOrNull() ?: 0) else out.add(n.toFloatOrNull() ?: Float.NaN) }
            }
        }
        if (s[i - 1] != end) fail()
        return if (isWhole) whole.done() else out.done()
    }
}

/** Reads the packed form: tables of words, fields and paths, and values that say where they are. */
private class Crate(d: ByteArray) {
    private val b: ByteBuffer = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN)
    private val version = (d[8].toInt() shl 8) or d[9].toInt()
    private val sections = HashMap<String, Int>()
    private var words = emptyList<String>()
    private var strings = IntArray(0)

    private fun long() = b.getLong().let { if (it !in 0..Int.MAX_VALUE) throw IndexOutOfBoundsException(); it.toInt() }
    private fun bytes(n: Int) = ByteArray(n).also { b.get(it) }

    fun read(): Usd.Prim {
        if (version < 0x0004) throw AppError("This 3D model comes from a very old version of USD that can't be read here.")
        b.position(b.getLong(16).toInt())
        repeat(long()) { val name = String(bytes(16), Charsets.ISO_8859_1).trimEnd('\u0000'); sections[name] = long(); long() }
        fun at(name: String) { b.position(sections[name] ?: throw IndexOutOfBoundsException()) }
        at("TOKENS")
        long()
        val size = long()
        words = String(unpack(bytes(long()), size), Charsets.UTF_8).split('\u0000')
        at("STRINGS")
        strings = IntArray(long()) { b.getInt() }
        at("FIELDS")
        val fields = long()
        val names = ints(fields)
        val reps = ByteBuffer.wrap(unpack(bytes(long()), fields * 8)).order(ByteOrder.LITTLE_ENDIAN)
        at("FIELDSETS")
        val sets = ints(long())
        at("PATHS")
        val paths = arrayOfNulls<Triple<Int, String, Boolean>>(long())  // parent, name, whether it's an attribute
        val count = long()
        val places = ints(count); val labels = ints(count); val jumps = ints(count)
        val seen = BooleanArray(count)
        fun walk(from: Int, above: Int) {
            var n = from
            var parent = above
            while (n < count && !seen[n]) {
                seen[n] = true
                val here = places[n]
                paths[here] = if (parent < 0) Triple(-1, "", false) else Triple(parent, words[Math.abs(labels[n])], labels[n] < 0)
                val hasChild = jumps[n] > 0 || jumps[n] == -1
                val hasNext = jumps[n] >= 0
                if (hasChild) { if (hasNext) walk(n + jumps[n], parent); parent = here; n++ } else if (hasNext) n++ else return
            }
        }
        walk(0, -1)
        at("SPECS")
        val specs = long()
        val where = ints(specs); val which = ints(specs); val kinds = ints(specs)
        val prims = HashMap<Int, Usd.Prim>()
        val root = Usd.Prim("", "")
        fun values(set: Int, body: (String, Long) -> Unit) { var n = set; while (sets[n] != -1) { val f = sets[n++]; body(words[names[f]], reps.getLong(f * 8)) } }
        for (i in 0 until specs) if (kinds[i] == 7) values(which[i]) { name, rep -> root.values[name] = value(rep) }
        for (i in 0 until specs) if (kinds[i] == 6) {
            val facts = HashMap<String, Any?>()
            values(which[i]) { name, rep -> if (name in setOf("typeName", "specifier", "active")) facts[name] = value(rep) }
            prims[where[i]] = Usd.Prim(if (facts["specifier"] == 2) "class" else facts["typeName"] as? String ?: "", paths[where[i]]!!.second).also { it.values["active"] = facts["active"] }
        }
        // In the order of their numbers, which is the order in the file.
        for ((place, prim) in prims.toSortedMap()) { val above = prims[paths[place]!!.first] ?: root; prim.parent = above; if (prim.type != "class") above.children += prim }
        for (i in 0 until specs) if (kinds[i] == 1 || kinds[i] == 8) {
            val (parent, name) = paths[where[i]]!!
            val prim = prims[parent] ?: continue
            if (!(name.startsWith("xformOp") || name in wanted || name.startsWith("primvars:") || name.startsWith("inputs:") || name.startsWith("material:"))) continue
            values(which[i]) { field, rep ->
                when (field) { "default" -> prim.values[name] = value(rep); "timeSamples" -> prim.values.putIfAbsent(name, samples(rep)); "targetPaths" -> list(rep)?.let { prim.values[name] = path(it, paths) }; "connectionPaths" -> list(rep)?.let { prim.values["$name.connect"] = path(it, paths) } }
            }
        }
        return root
    }
    private val wanted = setOf("points", "faceVertexCounts", "faceVertexIndices", "orientation", "visibility", "purpose")
    private fun path(n: Int, paths: Array<Triple<Int, String, Boolean>?>): String { val (parent, name, isProperty) = paths[n]!!; return if (parent < 0) "" else path(parent, paths) + (if (isProperty) "." else "/") + name }

    /** The first path of a list of changes to paths. */
    private fun list(rep: Long): Int? {
        b.position((rep and 0xFFFFFFFFFFFFL).toInt())
        val flags = b.get().toInt()
        // Said outright, added, put in front, put behind; what's taken away comes after that.
        for (bit in intArrayOf(1, 2, 5, 6)) if (flags shr bit and 1 == 1 && long() > 0) return b.getInt()
        return null
    }
    /** Of something that moves, how it is at the start. */
    private fun samples(rep: Long): Any? {
        b.position((rep and 0xFFFFFFFFFFFFL).toInt())
        // Where the times are and, behind them, where the values are, each counted from the place itself.
        var at = b.position()
        b.position(at + b.getLong().toInt())
        b.getLong()
        at = b.position()
        b.position(at + b.getLong().toInt())
        return if (long() > 0) value(b.getLong()) else null
    }

    private fun value(rep: Long): Any? {
        val isArray = rep < 0
        val isInline = rep ushr 62 and 1 == 1L
        val isPacked = rep ushr 61 and 1 == 1L
        val type = (rep ushr 48 and 0xFF).toInt()
        val load = rep and 0xFFFFFFFFFFFFL
        if (isArray) {
            if (load == 0L) return if (type == 3) IntArray(0) else FloatArray(0)
            b.position(load.toInt())
            if (version < 0x0005) b.getInt()
            val n = if (version < 0x0007) b.getInt() else long()
            return when (type) {
                3, 4 -> if (isPacked && n >= 16) ints(n) else IntArray(n) { b.getInt() }
                11 -> List(n) { words[b.getInt()] }
                else -> numbers(type, n, isPacked && n >= 16)
            }
        }
        if (isInline) {
            val n = load.toInt()
            fun small(count: Int) = FloatArray(count) { (n shr (8 * it)).toByte().toFloat() }
            return when (type) {
                1 -> n != 0; 2, 3, 4, 5, 6, 42, 43, 44 -> n; 7 -> half(n.toShort()); 8, 9 -> Float.fromBits(n); 10 -> words[strings[n]]; 11, 12 -> words[n]
                15 -> FloatArray(16) { if (it % 5 == 0) (n shr (8 * (it / 5))).toByte().toFloat() else 0f }
                19, 20, 21 -> small(2); 23, 24, 25, 26 -> small(3); 27, 28, 29 -> small(4)
                else -> null
            }
        }
        if (type !in sizes) return if (type == 41) { b.position(load.toInt()); List(long()) { words[b.getInt()] } } else null
        b.position(load.toInt())
        return numbers(type, 1, false)
    }
    /** How many numbers there are in one, and what kind of number: h, f or d. */
    private val sizes = mapOf(7 to (1 to 'h'), 8 to (1 to 'f'), 9 to (1 to 'd'), 13 to (4 to 'd'), 14 to (9 to 'd'), 15 to (16 to 'd'), 16 to (4 to 'd'), 17 to (4 to 'f'), 18 to (4 to 'h'), 19 to (2 to 'd'), 20 to (2 to 'f'), 21 to (2 to 'h'), 23 to (3 to 'd'), 24 to (3 to 'f'), 25 to (3 to 'h'), 27 to (4 to 'd'), 28 to (4 to 'f'), 29 to (4 to 'h'))
    private fun numbers(type: Int, n: Int, isPacked: Boolean): Any? {
        val (each, kind) = sizes[type] ?: return null
        if (n.toLong() * each > b.remaining().toLong() * 64) throw IndexOutOfBoundsException()
        if (isPacked) when (b.get().toInt().toChar()) {
            'i' -> return ints(n).let { v -> FloatArray(n) { v[it].toFloat() } }
            't' -> { val table = b.getInt().let { size -> FloatArray(size) { one(kind) } }; val v = ints(n); return FloatArray(n) { table[v[it]] } }
            else -> throw IndexOutOfBoundsException()
        }
        val out = FloatArray(n * each) { one(kind) }
        if (type in 16..18) for (i in 0 until n) { val w = out[i * 4 + 3]; for (k in 3 downTo 1) out[i * 4 + k] = out[i * 4 + k - 1]; out[i * 4] = w }
        return out
    }
    private fun one(kind: Char) = when (kind) { 'h' -> half(b.getShort()); 'f' -> b.getFloat(); else -> b.getDouble().toFloat() }
    private fun half(s: Short): Float { val n = s.toInt() and 0xFFFF; val e = n shr 10 and 31; val m = n and 1023; val v = if (e == 0) m / 16777216f else if (e == 31) Float.POSITIVE_INFINITY else Float.fromBits(((e + 112) shl 23) or (m shl 13)); return if (n and 0x8000 != 0) -v else v }

    /** Numbers as differences from the one before: the commonest difference takes two bits, small ones a byte more. */
    private fun ints(n: Int): IntArray {
        if (n == 0) return IntArray(0).also { if (b.remaining() >= 8) b.position(b.position() + b.getLong().toInt()) }
        val codes = (n * 2 + 7) / 8
        val d = ByteBuffer.wrap(unpack(bytes(long()), 4 + codes + n * 4)).order(ByteOrder.LITTLE_ENDIAN)
        val usual = d.getInt()
        d.position(4 + codes)
        var last = 0
        return IntArray(n) { i -> last += when (d.get(4 + i / 4).toInt() shr (i % 4 * 2) and 3) { 0 -> usual; 1 -> d.get().toInt(); 2 -> d.getShort().toInt(); else -> d.getInt() }; last }
    }

    private fun unpack(d: ByteArray, size: Int): ByteArray {
        val chunks = d[0].toInt()
        val out = ByteArrayOutputStream()
        if (chunks == 0) out.write(lz4(d, 1, d.size, size)) else { var at = 1; repeat(chunks) { val n = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN).getInt(at); at += 4; out.write(lz4(d, at, at + n, size)); at += n } }
        return out.toByteArray()
    }
    /** [most]: how long it can get. */
    private fun lz4(d: ByteArray, from: Int, to: Int, most: Int): ByteArray {
        val out = ByteArray(most)
        var used = 0
        var at = from
        fun u8() = d[at++].toInt() and 255
        fun more(n: Int): Int { var size = n; if (n == 15) while (true) { val x = u8(); size += x; if (x < 255) break }; return size }
        while (at < to) {
            val token = u8()
            val plain = more(token shr 4)
            System.arraycopy(d, at, out, used, plain); at += plain; used += plain
            if (at >= to) break
            val back = u8() or (u8() shl 8)
            if (back !in 1..used) throw IndexOutOfBoundsException()
            repeat(more(token and 15) + 4) { out[used] = out[used - back]; used++ }
        }
        return out.copyOf(used)
    }
}

/** Writes the packed form. */
private object CrateWriter {
    fun write(model: Model): ByteArray = File(model).write()

    /** LZ4 without looking for repeats: a zip or the reader's memory gains little from it. */
    private fun pack(d: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(d.size + d.size / 255 + 16)
        out.write(0)
        if (d.size < 15) out.write(d.size shl 4) else { out.write(0xF0); var left = d.size - 15; while (left >= 255) { out.write(255); left -= 255 }; out.write(left) }
        out.write(d)
        return out.toByteArray()
    }
    private fun LittleEndian.add64(vararg n: Long) = apply { for (v in n) add32(v.toInt(), (v ushr 32).toInt()) }
    private fun ints(n: IntArray): ByteArray {
        val d = ByteBuffer.allocate(4 + (n.size * 2 + 7) / 8 + n.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        d.putInt(0)
        for (i in 0 until (n.size * 2 + 7) / 8) d.put(-1)
        var last = 0
        for (v in n) { d.putInt(v - last); last = v }
        return pack(d.array())
    }

    private class File(val model: Model) {
        private val words = LinkedHashMap<String, Int>()
        private fun word(s: String) = words.getOrPut(s) { words.size }
        private val out = LittleEndian().add("PXR-USDC".encodeToByteArray()).add8(0, 8, 0, 0, 0, 0, 0, 0).add32(0, 0).add(ByteArray(64))
        private val fields = ArrayList<Pair<Int, Long>>()
        private val sets = ArrayList<Int>()
        private val paths = ArrayList<Triple<Int, Int, Boolean>>()  // parent, name, whether it's an attribute
        private val specs = ArrayList<Triple<Int, Int, Int>>()

        private fun inline(type: Int, n: Int) = (1L shl 62) or (type.toLong() shl 48) or (n.toLong() and 0xFFFFFFFFL)
        private fun token(s: String) = inline(11, word(s))
        private fun placed(type: Int, isArray: Boolean, body: () -> Unit): Long { while (out.size % 8 != 0) out.add8(0); val at = out.size; body(); return (if (isArray) 1L shl 63 else 0) or (type.toLong() shl 48) or at.toLong() }
        private fun tokens(list: List<String>) = placed(41, false) { out.add64(list.size.toLong()); for (s in list) out.add32(word(s)) }
        private fun floats(type: Int, each: Int, v: FloatArray) = placed(type, true) { out.add64((v.size / each).toLong()); val b = ByteBuffer.allocate(v.size * 4).order(ByteOrder.LITTLE_ENDIAN); v.forEach(b::putFloat); out.add(b.array()) }
        private fun whole(v: IntArray) = placed(3, true) { out.add64(v.size.toLong()); val b = ByteBuffer.allocate(v.size * 4).order(ByteOrder.LITTLE_ENDIAN); v.forEach(b::putInt); out.add(b.array()) }
        private fun targets(path: Int) = placed(34, false) { out.add8(1 or 2); out.add64(1L); out.add32(path) }

        private fun spec(path: Int, kind: Int, facts: List<Pair<String, Long>>) { specs += Triple(path, sets.size, kind); for ((name, rep) in facts) { sets += fields.size; fields += word(name) to rep }; sets += -1 }
        private val known = HashMap<Triple<Int, Int, Boolean>, Int>()
        private fun path(parent: Int, name: String, isProperty: Boolean = false): Int = Triple(parent, word(name), isProperty).let { known.getOrPut(it) { paths += it; paths.size - 1 } }

        /** Something with its attributes. Children come later, but their names are needed now. */
        private fun prim(parent: Int, name: String, type: String, children: List<String>, attributes: List<Attribute>): Int {
            val at = path(parent, name)
            spec(at, 6, listOf("specifier" to inline(42, 0), "typeName" to token(type)) + (if (attributes.any { it.name == "material:binding" }) listOf("apiSchemas" to placed(32, false) { out.add8(1 shl 5); out.add64(1L); out.add32(word("MaterialBindingAPI")) }) else emptyList()) + (if (attributes.isNotEmpty()) listOf("properties" to tokens(attributes.map { it.name })) else emptyList()) + if (children.isNotEmpty()) listOf("primChildren" to tokens(children)) else emptyList())
            for (a in attributes) spec(path(at, a.name, true), a.kind, a.facts)
            return at
        }
        private inner class Attribute(val name: String, val kind: Int, val facts: List<Pair<String, Long>>)
        private fun attribute(name: String, type: String, value: Long?, isUniform: Boolean = false, vararg more: Pair<String, Long>) =
            Attribute(name, 1, listOf("typeName" to token(type)) + (if (isUniform) listOf("variability" to inline(44, 1)) else emptyList()) + (if (value != null) listOf("default" to value) else emptyList()) + more)

        fun write(): ByteArray {
            word("")
            val parts = Usd.parts(model)
            val painted = parts.keys.filter { it >= 0 }
            paths += Triple(-1, 0, false)
            val meshes = parts.keys.map { "Mesh${it + 1}" }
            spec(0, 7, listOf("defaultPrim" to token("Model"), "upAxis" to token("Y"), "metersPerUnit" to placed(9, false) { out.add64(1.0.toRawBits()) }, "primChildren" to tokens(listOf("Model"))))
            val top = prim(0, "Model", "Xform", meshes + painted.map { "Paint$it" }, emptyList())
            // Paints first, so that the meshes can point at them.
            val places = HashMap<Int, Int>()
            for (n in painted) places[n] = paint(top, n)
            for ((paint, triangles) in parts) mesh(top, paint, triangles, places[paint])
            return finish()
        }

        private fun mesh(top: Int, paint: Int, triangles: List<Int>, material: Int?) {
            val vertex = token("vertex")
            val colors = if (paint < 0) model.colors else null
            val uv = model.places
            prim(top, "Mesh${paint + 1}", "Mesh", emptyList(), listOfNotNull(
                attribute("faceVertexCounts", "int[]", whole(IntArray(triangles.size) { 3 })),
                attribute("faceVertexIndices", "int[]", whole(IntArray(triangles.size * 3) { model.corners[triangles[it / 3] * 3 + it % 3] })),
                attribute("points", "point3f[]", floats(24, 3, model.points)),
                attribute("subdivisionScheme", "token", token("none"), true),
                colors?.let { attribute("primvars:displayColor", "color3f[]", floats(24, 3, FloatArray(it.size * 3) { i -> Usd.linear(colors[i / 3])[i % 3] }), false, "interpolation" to vertex) },
                if (uv != null) attribute("primvars:st", "texCoord2f[]", floats(20, 2, FloatArray(triangles.size * 6) { uv[triangles[it / 6] * 6 + it % 6] }), false, "interpolation" to token("faceVarying")) else null,
                material?.let { Attribute("material:binding", 8, listOf("variability" to inline(44, 1), "targetPaths" to targets(it))) },
            ))
        }

        private fun paint(top: Int, n: Int): Int {
            val paint = model.paints[n]
            val picture = paint.picture?.takeIf { model.places != null }
            val color = placed(24, false) { for (v in Usd.linear(paint.color)) out.add32(v.toRawBits()) }
            val at = path(top, "Paint$n")
            /** An outlet of one of the parts below. */
            fun outlet(part: String, name: String) = "connectionPaths" to targets(path(path(at, part), name, true))
            fun kind(name: String) = attribute("info:id", "token", token(name), true)
            prim(top, "Paint$n", "Material", listOf("Surface") + if (picture != null) listOf("Picture", "Places") else emptyList(), listOf(attribute("outputs:surface", "token", null, false, outlet("Surface", "outputs:surface"))))
            prim(at, "Surface", "Shader", emptyList(), listOf(attribute("outputs:surface", "token", null), kind("UsdPreviewSurface"),
                if (picture != null) attribute("inputs:diffuseColor", "color3f", color, false, outlet("Picture", "outputs:rgb")) else attribute("inputs:diffuseColor", "color3f", color)))
            if (picture != null) {
                prim(at, "Picture", "Shader", emptyList(), listOf(attribute("outputs:rgb", "float3", null), kind("UsdUVTexture"), attribute("inputs:file", "asset", inline(12, word(Usd.picture(n, picture)))), attribute("inputs:st", "float2", null, false, outlet("Places", "outputs:result"))))
                prim(at, "Places", "Shader", emptyList(), listOf(attribute("outputs:result", "float2", null), kind("UsdPrimvarReader_float2"), attribute("inputs:varname", "token", token("st"))))
            }
            return at
        }

        private fun finish(): ByteArray {
            val sections = ArrayList<Triple<String, Int, Int>>()
            fun section(name: String, body: () -> Unit) { while (out.size % 8 != 0) out.add8(0); val at = out.size; body(); sections += Triple(name, at, out.size - at) }
            fun packed(d: ByteArray) { out.add64(d.size.toLong()).add(d) }
            val tree = tree()
            section("TOKENS") { val all = words.keys.joinToString("") { "$it\u0000" }.encodeToByteArray(); out.add64(words.size.toLong(), all.size.toLong()); packed(pack(all)) }
            section("STRINGS") { out.add64(0L) }
            section("FIELDS") { out.add64(fields.size.toLong()); packed(ints(IntArray(fields.size) { fields[it].first })); packed(pack(ByteBuffer.allocate(fields.size * 8).order(ByteOrder.LITTLE_ENDIAN).also { b -> for (f in fields) b.putLong(f.second) }.array())) }
            section("FIELDSETS") { out.add64(sets.size.toLong()); packed(ints(sets.toIntArray())) }
            section("PATHS") { out.add64(paths.size.toLong(), paths.size.toLong()); for (list in tree) packed(ints(list)) }
            section("SPECS") { out.add64(specs.size.toLong()); packed(ints(IntArray(specs.size) { specs[it].first })); packed(ints(IntArray(specs.size) { specs[it].second })); packed(ints(IntArray(specs.size) { specs[it].third })) }
            while (out.size % 8 != 0) out.add8(0)
            val at = out.size
            out.add64(sections.size.toLong())
            for ((name, start, size) in sections) out.add(name.encodeToByteArray().copyOf(16)).add64(start.toLong(), size.toLong())
            return out.data.also { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).putLong(16, at.toLong()) }
        }
        /** The paths from the top down: each with its number, its name, and how far it is to its next neighbour. */
        private fun tree(): List<IntArray> {
            val children = paths.indices.drop(1).groupBy { paths[it].first }
            val places = ArrayList<Int>(); val names = ArrayList<Int>(); val jumps = ArrayList<Int>()
            fun walk(n: Int, isLast: Boolean) {
                val at = places.size
                places += n; names += if (paths[n].third) -paths[n].second else paths[n].second; jumps += 0
                val inside = children[n].orEmpty()
                for ((i, c) in inside.withIndex()) walk(c, i == inside.size - 1)
                jumps[at] = if (inside.isEmpty()) if (isLast) -2 else 0 else if (isLast) -1 else places.size - at
            }
            walk(0, true)
            return listOf(places.toIntArray(), names.toIntArray(), jumps.toIntArray())
        }
    }
}
