package com.transformer.anyformat.core

import java.io.File
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** A presentation, slide by slide, with where everything is. Lengths are in points, colours as Android has them. */
class SlideShow(val width: Double, val height: Double) {
    data class Box(val x: Double, val y: Double, val w: Double, val h: Double, val turn: Double = 0.0)
    /** What a run looks like beyond bold and italic. [size] 0: whatever fits. */
    class Look(val size: Double = 0.0, val color: Int? = null)
    class Line(val runs: List<RichDoc.Run>, val level: Int = 0, val isItem: Boolean = false, val looks: List<Look> = emptyList(), /** -1 left, 0 middle, 1 right */ val align: Int = -1, val mark: String = "•", /** Space above it */ val before: Double = 0.0)
    class Table(val columns: List<Double>, val rows: List<Double>, val cells: List<List<Shape?>>)
    /** The outline of a shape, in parts of its box: M, L, C and Z with their numbers. */
    class Step(val kind: Char, vararg val n: Double)
    class Shape(
        val box: Box?, val isTitle: Boolean = false, val lines: List<Line> = emptyList(), val picture: RichDoc.Block.Picture? = null, /** How much is cut off: left, top, right, bottom. */ val crop: List<Double>? = null,
        val table: Table? = null, val fill: Int? = null, val edge: Int? = null, val edgeWidth: Double = 0.0, val form: String = "rect", val path: List<Step>? = null,
        /** -1 top, 0 middle, 1 bottom */ val anchor: Int = -1, val inset: List<Double> = listOf(7.2, 3.6, 7.2, 3.6),
    )
    class Slide(val shapes: MutableList<Shape> = ArrayList(), var color: Int = WHITE, var picture: RichDoc.Block.Picture? = null, /** Drawn, but not part of what's said. */ val decoration: MutableList<Shape> = ArrayList())
    val slides = ArrayList<Slide>()

    fun doc(): RichDoc {
        val doc = RichDoc()
        for ((i, slide) in slides.withIndex()) {
            if (i > 0) doc.blocks += RichDoc.Block.Rule
            for (shape in slide.shapes) {
                for (line in shape.lines) if (line.runs.isNotEmpty()) doc.blocks += if (shape.isTitle) RichDoc.Block.Heading(2, line.runs) else if (line.isItem) RichDoc.Block.Item(false, line.level, line.runs) else RichDoc.Block.Paragraph(line.runs)
                shape.table?.let { table -> doc.blocks += RichDoc.Block.Table(table.cells.map { row -> row.map { cell -> cell?.lines.orEmpty().joinToString("\n") { line -> line.runs.joinToString("") { it.text } } } }) }
                shape.picture?.let { doc.blocks += it }
            }
        }
        return doc
    }

    companion object {
        const val WHITE = -1
        const val BLACK = 0xFF shl 24

        fun read(file: File): SlideShow = when (file.extension.lowercase()) {
            "ppt" -> if (FileKind.readHead(file, 2).let { it.size == 2 && it[0] == 'P'.code.toByte() }) Package(file).use { Pptx(it).read() } else OldPowerPoint.read(file)
            "odp" -> Package(file).use { Odp(it).read() }
            else -> Package(file).use { Pptx(it).read() }
        }
    }
}

private fun mixed(color: Int, body: (Int) -> Int): Int = (color and (0xFF shl 24)) or (body(color shr 16 and 255).coerceIn(0, 255) shl 16) or (body(color shr 8 and 255).coerceIn(0, 255) shl 8) or body(color and 255).coerceIn(0, 255)
private fun hex(s: String?): Int? = s?.removePrefix("#")?.takeIf { it.length == 6 }?.toIntOrNull(16)?.or(SlideShow.BLACK)

// MARK: - PowerPoint since 2007

private class Pptx(val zip: Package) {
    /** A slide, its layout or its master: they pass on places and looks to each other. */
    private inner class Sheet(val path: String) {
        val xml = zip.xml(path)
        val links = zip.relations(path.substringBeforeLast('/') + "/_rels/" + path.substringAfterLast('/') + ".rels")
        fun target(id: String?): String? = links[id ?: ""]?.let { if (it.startsWith("/")) it else path.substringBeforeLast('/') + "/" + it }
        val holders: List<XNode> = xml?.first("cSld")?.first("spTree")?.findAll("sp").orEmpty().filter { it.find("ph") != null }
        fun parent(kind: String): Sheet? = links.values.firstOrNull { "/$kind" in it }?.let { Sheet(if (it.startsWith("/")) it else path.substringBeforeLast('/') + "/" + it) }
    }
    private val sheets = HashMap<String, Sheet>()
    private fun Sheet.up(kind: String): Sheet? = links.values.firstOrNull { "/$kind" in it }?.let { sheets.getOrPut(it.substringAfterLast('/')) { parent(kind)!! } }

    private var colors = emptyMap<String, Int>()
    private var usual: XNode? = null

    fun read(): SlideShow {
        val show = zip.xml("ppt/presentation.xml") ?: throw AppError("This presentation is damaged.")
        val size = show.first("sldSz")
        val out = SlideShow((size?.get("cx")?.toDoubleOrNull() ?: 9144000.0) / 12700, (size?.get("cy")?.toDoubleOrNull() ?: 6858000.0) / 12700)
        usual = show.first("defaultTextStyle")
        val links = zip.relations("ppt/_rels/presentation.xml.rels")
        val ids = show.first("sldIdLst")?.all("sldId").orEmpty()
        val listed = ids.mapNotNull { links[it["id"] ?: ""] }
        val paths = if (listed.size == ids.size) listed else ids.indices.map { "slides/slide${it + 1}.xml" }
        for (path in paths) {
            val sheet = Sheet(if (path.startsWith("/")) path else "ppt/$path")
            if (sheet.xml != null) out.slides += slide(sheet)
        }
        return out
    }

    private fun slide(sheet: Sheet): SlideShow.Slide {
        val layout = sheet.up("slideLayouts")
        val master = layout?.up("slideMasters")
        val chain = listOfNotNull(sheet, layout, master)
        val scheme = master?.up("theme")?.xml?.find("clrScheme")?.elements.orEmpty().associate { it.name to (it.first("sysClr")?.get("lastClr") ?: it.first("srgbClr")?.get("val")).let(::hex) }
        val map = master?.xml?.first("clrMap")?.attributes.orEmpty()
        colors = (scheme.keys + map.keys).mapNotNull { name -> (scheme[map[name] ?: name] ?: scheme[name])?.let { name to it } }.toMap()
        val out = SlideShow.Slide()
        for (s in chain) {
            val back = s.xml?.first("cSld")?.first("bg") ?: continue
            val look = back.first("bgPr")
            out.color = (look?.let(::fill) ?: back.first("bgRef")?.let(::color)) ?: SlideShow.WHITE
            out.picture = look?.first("blipFill")?.first("blip")?.let { zip.data(s.target(it["embed"]) ?: "") }?.let(RichDoc::picture)
            break
        }
        // Logos and lines that are the same on every slide.
        if (sheet.xml!!["showMasterSp"] != "0") for (s in chain.drop(1).asReversed()) if (s !== master || layout?.xml?.get("showMasterSp") != "0") s.xml?.first("cSld")?.first("spTree")?.let { shapes(it, s, emptyList(), { b -> b }, true, out.decoration) }
        sheet.xml.first("cSld")?.first("spTree")?.let { shapes(it, sheet, chain.drop(1), { b -> b }, false, out.shapes) }
        return out
    }

    // MARK: Colours

    private fun color(holder: XNode): Int? {
        for (c in holder.elements) {
            var base = when (c.name) {
                "srgbClr" -> hex(c["val"])
                "schemeClr" -> colors[c["val"] ?: ""] ?: if (c["val"] == "phClr") SlideShow.BLACK else null
                "sysClr" -> hex(c["lastClr"])
                "prstClr" -> mapOf("white" to -1, "red" to 0xFF0000, "green" to 0x008000, "blue" to 0x0000FF, "yellow" to 0xFFFF00, "orange" to 0xFFA500, "gray" to 0x808080)[c["val"] ?: ""]?.or(SlideShow.BLACK) ?: SlideShow.BLACK
                else -> null
            } ?: continue
            for (change in c.elements) {
                val part = (change["val"]?.toDoubleOrNull() ?: 0.0) / 100000
                base = when (change.name) {
                    "lumMod", "shade" -> mixed(base) { (it * part).toInt() }
                    "lumOff" -> mixed(base) { (it + 255 * part).toInt() }
                    // Mixed with white as light mixes, not as numbers do.
                    "tint" -> mixed(base) { (((1 - (1 - (it / 255.0).pow(2.2)) * part).pow(1 / 2.2)) * 255).toInt() }
                    "alpha" -> (base and 0xFFFFFF) or ((255 * part).toInt() shl 24)
                    else -> base
                }
            }
            return base
        }
        return null
    }
    /** Slides of today love gradients; one colour from their middle has to do. */
    private fun fill(look: XNode): Int? = look.first("solidFill")?.let(::color) ?: look.first("gradFill")?.first("gsLst")?.all("gs")?.let { stops -> stops.getOrNull(stops.size / 2)?.let(::color) }

    // MARK: Shapes

    private fun box(look: XNode?): SlideShow.Box? {
        val place = look?.first("xfrm") ?: return null
        val off = place.first("off") ?: return null
        val ext = place.first("ext") ?: return null
        fun n(node: XNode, name: String) = (node[name]?.toDoubleOrNull() ?: 0.0) / 12700
        return SlideShow.Box(n(off, "x"), n(off, "y"), n(ext, "cx"), n(ext, "cy"), (place["rot"]?.toDoubleOrNull() ?: 0.0) / 60000)
    }

    private fun shapes(tree: XNode, sheet: Sheet, above: List<Sheet>, place: (SlideShow.Box) -> SlideShow.Box, isDecoration: Boolean, out: MutableList<SlideShow.Shape>) {
        for (c in tree.elements) when (c.name) {
            "sp", "cxnSp" -> shape(c, above, place, isDecoration)?.let { out += it }
            "pic" -> {
                val look = c.first("spPr")
                val picture = zip.data(sheet.target(c.find("blip")?.get("embed")) ?: "")?.let(RichDoc::picture) ?: continue
                val cut = c.first("blipFill")?.first("srcRect")?.let { r -> listOf("l", "t", "r", "b").map { (r[it]?.toDoubleOrNull() ?: 0.0) / 100000 } }
                val holder = c.find("ph")
                out += SlideShow.Shape((box(look) ?: holder?.let { inherited(it, above).firstNotNullOfOrNull { s -> box(s.first("spPr")) } })?.let(place), picture = picture, crop = cut)
            }
            "grpSp" -> {
                val x = c.first("grpSpPr")?.first("xfrm")
                val outer = box(c.first("grpSpPr"))
                val inner = x?.first("chOff")?.let { o -> x.first("chExt")?.let { e -> listOf(o["x"], o["y"], e["cx"], e["cy"]).map { (it?.toDoubleOrNull() ?: 0.0) / 12700 } } }
                val here: (SlideShow.Box) -> SlideShow.Box = if (outer == null || inner == null || inner[2] <= 0 || inner[3] <= 0) place else { b ->
                    val sx = outer.w / inner[2]; val sy = outer.h / inner[3]
                    place(SlideShow.Box(outer.x + (b.x - inner[0]) * sx, outer.y + (b.y - inner[1]) * sy, b.w * sx, b.h * sy, b.turn + outer.turn))
                }
                shapes(c, sheet, above, here, isDecoration, out)
            }
            "graphicFrame" -> {
                val where = c.first("xfrm")?.let { x -> box(XNode("spPr").apply { children += x }) }?.let(place)
                val table = c.find("tbl")
                if (table != null) out += SlideShow.Shape(where, table = table(table))
                else c.find("chart")?.let { chart(zip.xml(sheet.target(it["id"]) ?: "")) }?.let { out += SlideShow.Shape(where, table = it) }
                // SmartArt leaves a drawing of itself.
                c.find("relIds")?.let { sheet.links.values.filter { target -> "/drawing" in target } }?.forEach { target ->
                    zip.xml("ppt/slides/$target")?.find("spTree")?.let { tree -> val b = where ?: SlideShow.Box(0.0, 0.0, 0.0, 0.0); shapes(tree, sheet, emptyList(), { place(SlideShow.Box(it.x + b.x, it.y + b.y, it.w, it.h, it.turn)) }, isDecoration, out) }
                }
            }
            "AlternateContent" -> (c.first("Fallback")?.takeIf { it.elements.isNotEmpty() } ?: c.first("Choice"))?.let { shapes(it, sheet, above, place, isDecoration, out) }
        }
    }

    /** The empty shapes in the layout and the master that this one fills in. */
    private fun inherited(holder: XNode, above: List<Sheet>): List<XNode> {
        val type = holder["type"] ?: "obj"
        val isTitle = type == "title" || type == "ctrTitle"
        return above.withIndex().mapNotNull { (i, sheet) ->
            val family = if (isTitle) setOf("title", "ctrTitle") else if (type in setOf("obj", "body", "subTitle", "chart", "tbl", "pic")) setOf("body", "obj", null) else setOf(type)
            (if (i == 0 && holder["idx"] != null) sheet.holders.firstOrNull { it.find("ph")?.get("idx") == holder["idx"] } else null)
                ?: sheet.holders.firstOrNull { it.find("ph")?.get("type") == type } ?: sheet.holders.firstOrNull { it.find("ph")?.get("type") in family }
        }
    }

    private fun shape(node: XNode, above: List<Sheet>, place: (SlideShow.Box) -> SlideShow.Box, isDecoration: Boolean): SlideShow.Shape? {
        val holder = node.find("ph")
        if (isDecoration && holder != null) return null
        val type = holder?.get("type")
        val parents = holder?.let { inherited(it, above) }.orEmpty()
        val all = listOf(node) + parents
        val look = node.first("spPr")
        val style = node.first("style")
        val body = node.first("txBody")
        val bodies = all.mapNotNull { it.first("txBody")?.first("bodyPr") }
        val isTitle = type == "title" || type == "ctrTitle"
        val isBody = holder != null && type in setOf(null, "body", "obj", "subTitle")
        val texts = above.lastOrNull()?.xml?.first("txStyles")
        val lists = all.mapNotNull { it.first("txBody")?.first("lstStyle") } + listOfNotNull(texts?.first(if (isTitle) "titleStyle" else if (isBody) "bodyStyle" else "otherStyle"), if (holder == null) usual else null)
        val shrunk = (bodies.firstOrNull()?.first("normAutofit")?.get("fontScale")?.toDoubleOrNull() ?: 100000.0) / 100000
        val plain = style?.first("fontRef")?.let(::color)
        var number = 0
        val lines = body?.all("p").orEmpty().map { p ->
            val own = p.first("pPr")
            val level = own?.get("lvl")?.toIntOrNull() ?: 0
            val levels = listOfNotNull(own) + lists.mapNotNull { it.first("lvl${level + 1}pPr") }
            val letters = levels.mapNotNull { it.first("defRPr") }
            val bullet = levels.firstNotNullOfOrNull { l -> l.elements.firstOrNull { it.name in setOf("buNone", "buChar", "buAutoNum", "buBlip") } }
            val isItem = bullet != null && bullet.name != "buNone" && p.elements.any { it.name == "r" }
            if (bullet?.name == "buAutoNum") number++ else number = 0
            val runs = ArrayList<RichDoc.Run>()
            val looks = ArrayList<SlideShow.Look>()
            for (r in p.elements) {
                val text = if (r.name == "br") "\n" else if (r.name == "r" || r.name == "fld") r.first("t")?.text ?: continue else continue
                val mine = listOfNotNull(r.first("rPr")) + letters
                fun on(name: String) = mine.firstNotNullOfOrNull { it[name] }.let { it == "1" || it == "true" }
                runs += RichDoc.Run(text, on("b"), on("i"), mine.firstNotNullOfOrNull { it["u"] }.let { it != null && it != "none" }, mine.firstNotNullOfOrNull { it["strike"] }.let { it != null && it != "noStrike" })
                looks += SlideShow.Look((mine.firstNotNullOfOrNull { it["sz"]?.toDoubleOrNull() } ?: 1800.0) / 100 * shrunk, r.first("rPr")?.let(::fill) ?: plain ?: letters.firstNotNullOfOrNull(::fill) ?: colors["tx1"])
            }
            val align = when (levels.firstNotNullOfOrNull { it["algn"] }) { "ctr" -> 0; "r" -> 1; else -> -1 }
            val gap = levels.firstNotNullOfOrNull { it.first("spcBef") }
            val before = gap?.first("spcPts")?.get("val")?.toDoubleOrNull()?.div(100) ?: ((gap?.first("spcPct")?.get("val")?.toDoubleOrNull() ?: 0.0) / 100000 * 1.2 * (looks.maxOfOrNull { it.size } ?: 0.0))
            SlideShow.Line(runs, level, isItem, looks, align, if (bullet?.name == "buAutoNum") "$number." else bullet?.get("char")?.takeIf { it[0].code !in 0xF000..0xF0FF } ?: "•", before)
        }
        val color = if (look?.first("noFill") != null) null else look?.let(::fill) ?: style?.first("fillRef")?.takeIf { it["idx"] != "0" }?.let(::color) ?: parents.firstNotNullOfOrNull { p -> p.first("spPr")?.let(::fill) }
        val ln = look?.first("ln")
        val edge = if (ln?.first("noFill") != null) null else ln?.let(::fill) ?: style?.first("lnRef")?.takeIf { it["idx"] != "0" }?.let(::color)
        val frame = bodies.firstOrNull()
        val inset = listOf("lIns" to 91440.0, "tIns" to 45720.0, "rIns" to 91440.0, "bIns" to 45720.0).map { (name, usual) -> (frame?.get(name)?.toDoubleOrNull() ?: usual) / 12700 }
        val anchor = when (bodies.firstNotNullOfOrNull { it["anchor"] }) { "ctr" -> 0; "b" -> 1; else -> -1 }
        val where = box(look) ?: parents.firstNotNullOfOrNull { box(it.first("spPr")) }
        if (lines.all { it.runs.isEmpty() } && color == null && edge == null) return null
        val x = look?.first("xfrm")
        val geometry = look?.first("prstGeom")?.get("prst") ?: "rect"
        val form = if (node.name == "cxnSp" || geometry == "line") if ((x?.get("flipH") == "1") != (x?.get("flipV") == "1")) "lineUp" else "line" else geometry
        return SlideShow.Shape(where?.let(place), isTitle, lines, fill = color, edge = edge, edgeWidth = (ln?.get("w")?.toDoubleOrNull() ?: 9525.0) / 12700, form = form, path = look?.first("custGeom")?.let(::path), anchor = anchor, inset = inset)
    }

    private fun path(geometry: XNode): List<SlideShow.Step>? {
        val p = geometry.first("pathLst")?.first("path") ?: return null
        val w = p["w"]?.toDoubleOrNull()?.takeIf { it > 0 } ?: return null
        val h = p["h"]?.toDoubleOrNull()?.takeIf { it > 0 } ?: return null
        return p.elements.mapNotNull { step ->
            val n = step.findAll("pt").flatMap { listOf((it["x"]?.toDoubleOrNull() ?: return null) / w, (it["y"]?.toDoubleOrNull() ?: return null) / h) }.toDoubleArray()
            when (step.name) { "moveTo" -> SlideShow.Step('M', *n); "lnTo" -> SlideShow.Step('L', *n); "cubicBezTo" -> SlideShow.Step('C', *n); "quadBezTo" -> SlideShow.Step('Q', *n); "close" -> SlideShow.Step('Z'); else -> return null }
        }
    }

    private fun table(tbl: XNode): SlideShow.Table {
        val hasHead = tbl.first("tblPr")?.get("firstRow") == "1" && tbl.first("tblPr")?.first("tableStyleId") != null
        val banded = tbl.first("tblPr")?.get("bandRow") == "1"
        val main = colors["accent1"] ?: 0xFF4472C4.toInt()
        val rows = tbl.all("tr")
        return SlideShow.Table(tbl.first("tblGrid")?.all("gridCol").orEmpty().map { (it["w"]?.toDoubleOrNull() ?: 0.0) / 12700 }, rows.map { (it["h"]?.toDoubleOrNull() ?: 0.0) / 12700 }, rows.withIndex().map { (n, row) ->
            row.all("tc").map { cell ->
                if (cell["hMerge"] == "1" || cell["vMerge"] == "1") return@map null
                val isHead = hasHead && n == 0
                val own = cell.first("tcPr")?.let(::fill)
                val text = shape(XNode("sp").apply { children += listOfNotNull(cell.first("txBody")) }, emptyList(), { it }, false)
                val lines = text?.lines.orEmpty().map { line -> if (!isHead) line else SlideShow.Line(line.runs.map { it.copy(bold = true) }, line.level, line.isItem, line.looks.map { SlideShow.Look(it.size, if (it.color == colors["tx1"]) SlideShow.WHITE else it.color) }, line.align) }
                SlideShow.Shape(null, lines = lines, fill = own ?: if (isHead) main else if (hasHead && banded && n % 2 == 1) mixed(main) { 255 - (255 - it) / 5 } else null)
            }
        })
    }

    /** A chart becomes the table of its numbers. */
    private fun chart(xml: XNode?): SlideShow.Table? {
        val series = xml?.findAll("ser").orEmpty()
        if (series.isEmpty()) return null
        fun points(node: XNode?): List<String> = node?.findAll("pt").orEmpty().map { it.first("v")?.text ?: "" }
        val names = points(series[0].first("cat") ?: series[0].first("xVal"))
        val values = series.map { points(it.first("val") ?: it.first("yVal")) }
        val rows = listOf(listOf("") + series.map { points(it.first("tx")).joinToString(" ") }) + (0 until values.maxOf { it.size }).map { i -> listOf(names.getOrElse(i) { "" }) + values.map { it.getOrElse(i) { "" } } }
        return SlideShow.Table(List(rows[0].size) { 1.0 }, List(rows.size) { 0.0 }, rows.map { row -> row.map { SlideShow.Shape(null, lines = listOf(SlideShow.Line(RichDoc.plain(it), looks = listOf(SlideShow.Look(12.0))))) } })
    }
}

// MARK: - OpenDocument

private class Odp(val zip: Package) {
    private val content = zip.xml("content.xml") ?: throw AppError("This presentation is damaged.")
    private val styles = zip.xml("styles.xml")
    private val byName = HashMap<String, XNode>()
    private val text = RichDoc.Companion.OpenText(zip, listOfNotNull(styles, content))
    init { for (root in listOfNotNull(styles, content)) for (s in root.findAll("style")) byName[(s["family"] ?: "") + "/" + (s["name"] ?: "")] = s }

    /** Asks the style, then the one it's based on, and so on. */
    private fun ask(family: String, name: String?, part: String, what: String): String? {
        var style = byName["$family/${name ?: return null}"]
        repeat(20) { val s = style ?: return null; s.first(part)?.get(what)?.let { return it }; style = byName["$family/${s["parent-style-name"] ?: return null}"] }
        return null
    }
    private fun length(s: String?): Double? {
        val n = s?.takeWhile { it.isDigit() || it in ".-" }?.toDoubleOrNull() ?: return null
        return when { s.endsWith("cm") -> n * 72 / 2.54; s.endsWith("mm") -> n * 72 / 25.4; s.endsWith("in") -> n * 72; s.endsWith("pt") -> n; else -> null }
    }

    fun read(): SlideShow {
        val pages = content.first("body")?.first("presentation")?.all("page").orEmpty()
        val masters = styles?.findAll("master-page").orEmpty().associateBy { it["name"] }
        val layouts = styles?.findAll("page-layout").orEmpty().associate { it["name"] to it.first("page-layout-properties") }
        val size = layouts[masters[pages.firstOrNull()?.get("master-page-name")]?.get("page-layout-name")]
        val show = SlideShow(length(size?.get("page-width")) ?: 793.7, length(size?.get("page-height")) ?: 446.4)
        for (page in pages) {
            val slide = SlideShow.Slide()
            val master = masters[page["master-page-name"]]
            for (name in listOf(page["style-name"], master?.get("style-name"))) {
                val style = byName["drawing-page/$name"]?.first("drawing-page-properties") ?: continue
                if (style["fill"] == "solid") { hex(style["fill-color"])?.let { slide.color = it }; break }
                if (style["fill"] == "bitmap") { styles?.findAll("fill-image")?.firstOrNull { it["name"] == style["fill-image-name"] }?.get("href")?.let(zip::data)?.let(RichDoc::picture)?.let { slide.picture = it }; break }
            }
            master?.elements.orEmpty().filter { it["class"] == null }.forEach { shape(it, slide.decoration) }
            page.elements.filter { it.name != "notes" }.forEach { shape(it, slide.shapes) }
            show.slides += slide
        }
        return show
    }

    private fun shape(node: XNode, out: MutableList<SlideShow.Shape>) {
        if (node.name == "g") return node.elements.forEach { shape(it, out) }
        if (node.name !in setOf("frame", "custom-shape", "rect", "ellipse", "circle", "line", "path", "polygon", "polyline", "connector")) return
        val family = if (node["class"] != null) "presentation" else "graphic"
        val style = node["style-name"]
        var box = if (node.name == "line" || node.name == "connector") {
            val (x1, y1, x2, y2) = listOf("x1", "y1", "x2", "y2").map { length(node[it]) ?: 0.0 }
            SlideShow.Box(x1, y1, x2 - x1, y2 - y1)
        } else SlideShow.Box(length(node["x"]) ?: 0.0, length(node["y"]) ?: 0.0, length(node["width"]) ?: 0.0, length(node["height"]) ?: 0.0)
        // Turned shapes say how, around their corner instead of their middle.
        node["transform"]?.let { t ->
            val turn = Regex("rotate\\s*\\(([-\\d.eE]+)").find(t)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
            val to = Regex("translate\\s*\\(([-\\d.a-z]+)\\s+([-\\d.a-z]+)").find(t)?.groupValues
            val x = length(to?.get(1)) ?: 0.0; val y = length(to?.get(2)) ?: 0.0
            val mx = x + box.w / 2 * cos(turn) + box.h / 2 * sin(turn); val my = y - box.w / 2 * sin(turn) + box.h / 2 * cos(turn)
            box = SlideShow.Box(mx - box.w / 2, my - box.h / 2, box.w, box.h, -Math.toDegrees(turn))
        }
        node.first("image")?.get("href")?.let(zip::data)?.let(RichDoc::picture)?.let { picture ->
            // Top, right, bottom and left, measured on the whole picture.
            val cut = ask(family, style, "graphic-properties", "clip")?.substringAfter("rect(", "")?.substringBefore(')')?.split(',', ' ')?.filter { it.isNotBlank() }?.map { length(it.trim()) ?: 0.0 }
            out += SlideShow.Shape(box, picture = picture, crop = if (cut?.size == 4 && picture is RichDoc.Block.Picture) listOf(cut[3] / picture.width / 0.75, cut[0] / picture.height / 0.75, cut[1] / picture.width / 0.75, cut[2] / picture.height / 0.75).takeIf { it.all { c -> c in 0.0..0.9 } && it[0] + it[2] < 0.95 && it[1] + it[3] < 0.95 } else null)
            return
        }
        node.first("table")?.let { table ->
            val columns = table.all("table-column").flatMap { c -> List((c["number-columns-repeated"]?.toIntOrNull() ?: 1).coerceIn(1, 200)) { length(ask("table-column", c["style-name"], "table-column-properties", "column-width")) ?: 1.0 } }
            val rows = table.findAll("table-row")
            fun style(row: XNode, cell: XNode) = cell["style-name"] ?: row["default-cell-style-name"]
            out += SlideShow.Shape(box, table = SlideShow.Table(columns, rows.map { 0.0 }, rows.map { row -> row.elements.map { cell -> if (cell.name == "table-cell") SlideShow.Shape(null, lines = lines(cell, "table-cell", style(row, cell)), fill = hex(ask("table-cell", style(row, cell), "graphic-properties", "fill-color"))) else null } }))
            return
        }
        val lines = lines(node.first("text-box") ?: node, family, style)
        fun look(what: String) = ask(family, style, "graphic-properties", what)
        val isLine = node.name == "line" || node.name == "connector"
        val isDrawn = node.name != "frame"
        val gradient = if (look("fill") == "gradient") look("fill-gradient-name")?.let { name -> styles?.findAll("gradient")?.firstOrNull { it["name"] == name } }?.let { hex(it["end-color"]) ?: hex(it["start-color"]) } else null
        val fill = gradient ?: if (!isLine && look("fill").let { it == "solid" || it == null && isDrawn }) hex(look("fill-color")) ?: if (isDrawn) 0xFF729FCF.toInt() else null else null
        val edge = if (look("stroke").let { it != "none" && (it != null || isDrawn) }) hex(look("stroke-color")) ?: 0xFF3465A4.toInt() else null
        if (lines.all { it.runs.isEmpty() } && fill == null && edge == null) return
        val form = if (isLine) "line" else if (node.name == "ellipse" || node.name == "circle") "ellipse" else node.first("enhanced-geometry")?.get("type").orEmpty().removePrefix("ooxml-").let { forms[it] ?: it }
        val anchor = when (look("textarea-vertical-align")) { "middle" -> 0; "bottom" -> 1; else -> -1 }
        out += SlideShow.Shape(box, node["class"] == "title", lines, fill = fill, edge = edge, edgeWidth = maxOf(0.75, length(look("stroke-width")) ?: 0.0), form = form, anchor = anchor)
    }

    private val forms = mapOf("round-rectangle" to "roundRect", "isosceles-triangle" to "triangle", "right-triangle" to "rtTriangle", "right-arrow" to "rightArrow", "left-arrow" to "leftArrow", "up-arrow" to "upArrow", "down-arrow" to "downArrow", "pentagon-right" to "homePlate")

    private fun lines(node: XNode, family: String, style: String?, level: Int = 0, isItem: Boolean = false): List<SlideShow.Line> = node.elements.flatMap { c ->
        when (c.name) {
            "list" -> c.elements.flatMap { lines(it, family, style, level + if (isItem) 1 else 0, true) }
            "list-item", "list-header" -> lines(c, family, style, level, isItem)
            "p", "h" -> {
                val runs = text.read(c).first
                fun letters(what: String) = ask("paragraph", c["style-name"], "text-properties", what) ?: ask(family, style, "text-properties", what)
                val spans = c.findAll("span").mapNotNull { it["style-name"] }
                // One look for the whole line: nearly always that's how it is.
                fun first(what: String) = spans.firstNotNullOfOrNull { ask("text", it, "text-properties", what) } ?: letters(what)
                val look = SlideShow.Look(length(first("font-size")) ?: 18.0, hex(first("color")) ?: SlideShow.BLACK)
                val align = when (ask("paragraph", c["style-name"], "paragraph-properties", "text-align") ?: ask(family, style, "paragraph-properties", "text-align")) { "center" -> 0; "end", "right" -> 1; else -> -1 }
                listOf(SlideShow.Line(runs, level, isItem, runs.map { look }, align))
            }
            else -> emptyList()
        }
    }
}

/** PowerPoint files with one full-slide picture per slide. */
object Slides {
    /** [page] gives a JPEG and its size. Pages are asked for one at a time, and only the compressed ones are kept: long documents wouldn't fit into memory. */
    suspend fun write(count: Int, target: File, page: suspend (Int) -> RichDoc.Block.Picture) {
        if (count == 0) throw AppError("There was nothing to put on the slides.")
        val head = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
        val ns = "xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\" xmlns:p=\"http://schemas.openxmlformats.org/presentationml/2006/main\""
        val rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        val pkg = "http://schemas.openxmlformats.org/package/2006"
        val empty = "<p:nvGrpSpPr><p:cNvPr id=\"1\" name=\"\"/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"0\" cy=\"0\"/><a:chOff x=\"0\" y=\"0\"/><a:chExt cx=\"0\" cy=\"0\"/></a:xfrm></p:grpSpPr>"
        fun links(list: List<Triple<String, String, String>>) = "$head<Relationships xmlns=\"$pkg/relationships\">" + list.joinToString("") { "<Relationship Id=\"${it.first}\" Type=\"$rel/${it.second}\" Target=\"${it.third}\"/>" } + "</Relationships>"
        val zip = Archive.Zip(target)
        try {
            var width = 0
            var height = 0
            for (i in 0 until count) {
                currentCoroutineContext().ensureActive()
                val image = page(i)
                if (i == 0) {
                    // The first one says how the slides are shaped, the others fit themselves in.
                    val scale = 12_192_000.0 / maxOf(image.width, image.height)
                    width = maxOf(914_400, (image.width * scale).toInt())
                    height = maxOf(914_400, (image.height * scale).toInt())
                }
                val fit = minOf(width.toDouble() / image.width, height.toDouble() / image.height)
                val w = (image.width * fit).toInt()
                val h = (image.height * fit).toInt()
                val n = i + 1
                zip.add("ppt/media/image$n.jpg", image.data, stored = true)
                zip.add("ppt/slides/slide$n.xml", "$head<p:sld $ns><p:cSld><p:spTree>$empty<p:pic><p:nvPicPr><p:cNvPr id=\"2\" name=\"Page $n\"/><p:cNvPicPr><a:picLocks noChangeAspect=\"1\"/></p:cNvPicPr><p:nvPr/></p:nvPicPr><p:blipFill><a:blip r:embed=\"rId2\"/><a:stretch><a:fillRect/></a:stretch></p:blipFill>" +
                    "<p:spPr><a:xfrm><a:off x=\"${(width - w) / 2}\" y=\"${(height - h) / 2}\"/><a:ext cx=\"$w\" cy=\"$h\"/></a:xfrm><a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></p:spPr></p:pic></p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sld>")
                zip.add("ppt/slides/_rels/slide$n.xml.rels", links(listOf(Triple("rId1", "slideLayout", "../slideLayouts/slideLayout1.xml"), Triple("rId2", "image", "../media/image$n.jpg"))))
            }
            val palette = listOf("dk1" to "000000", "lt1" to "FFFFFF", "dk2" to "44546A", "lt2" to "E7E6E6", "accent1" to "4472C4", "accent2" to "ED7D31", "accent3" to "A5A5A5", "accent4" to "FFC000", "accent5" to "5B9BD5", "accent6" to "70AD47", "hlink" to "0563C1", "folHlink" to "954F72")
            val colors = palette.joinToString("") { (name, hex) -> "<a:$name><a:srgbClr val=\"$hex\"/></a:$name>" }
            val fonts = listOf("majorFont", "minorFont").joinToString("") { "<a:$it><a:latin typeface=\"Calibri\"/><a:ea typeface=\"\"/><a:cs typeface=\"\"/></a:$it>" }
            val fill = "<a:solidFill><a:schemeClr val=\"phClr\"/></a:solidFill>"
            val theme = "$head<a:theme xmlns:a=\"http://schemas.openxmlformats.org/drawingml/2006/main\" name=\"Plain\"><a:themeElements><a:clrScheme name=\"Plain\">$colors</a:clrScheme><a:fontScheme name=\"Plain\">$fonts</a:fontScheme><a:fmtScheme name=\"Plain\"><a:fillStyleLst>${fill.repeat(3)}</a:fillStyleLst>" +
                "<a:lnStyleLst>${"<a:ln w=\"6350\">$fill</a:ln>".repeat(3)}</a:lnStyleLst><a:effectStyleLst>${"<a:effectStyle><a:effectLst/></a:effectStyle>".repeat(3)}</a:effectStyleLst><a:bgFillStyleLst>${fill.repeat(3)}</a:bgFillStyleLst></a:fmtScheme></a:themeElements></a:theme>"
            val parts = listOf("presentation" to "presentationml.presentation.main", "slideMasters/slideMaster1" to "presentationml.slideMaster", "slideLayouts/slideLayout1" to "presentationml.slideLayout", "theme/theme1" to "theme") + (1..count).map { "slides/slide$it" to "presentationml.slide" }
            val types = parts.joinToString("") { (path, type) -> "<Override PartName=\"/ppt/$path.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.$type+xml\"/>" }
            val map = "bg1=\"lt1\" tx1=\"dk1\" bg2=\"lt2\" tx2=\"dk2\" hlink=\"hlink\" folHlink=\"folHlink\" " + (1..6).joinToString(" ") { "accent$it=\"accent$it\"" }
            zip.add("[Content_Types].xml", "$head<Types xmlns=\"$pkg/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/><Default Extension=\"jpg\" ContentType=\"image/jpeg\"/>$types</Types>")
            zip.add("_rels/.rels", links(listOf(Triple("rId1", "officeDocument", "ppt/presentation.xml"))))
            zip.add("ppt/presentation.xml", "$head<p:presentation $ns><p:sldMasterIdLst><p:sldMasterId id=\"2147483648\" r:id=\"rId1\"/></p:sldMasterIdLst><p:sldIdLst>${(0 until count).joinToString("") { "<p:sldId id=\"${256 + it}\" r:id=\"rId${it + 2}\"/>" }}</p:sldIdLst><p:sldSz cx=\"$width\" cy=\"$height\"/><p:notesSz cx=\"6858000\" cy=\"9144000\"/></p:presentation>")
            zip.add("ppt/_rels/presentation.xml.rels", links(listOf(Triple("rId1", "slideMaster", "slideMasters/slideMaster1.xml")) + (0 until count).map { Triple("rId${it + 2}", "slide", "slides/slide${it + 1}.xml") } + Triple("rId${count + 2}", "theme", "theme/theme1.xml")))
            zip.add("ppt/slideMasters/slideMaster1.xml", "$head<p:sldMaster $ns><p:cSld><p:bg><p:bgPr><a:solidFill><a:srgbClr val=\"FFFFFF\"/></a:solidFill><a:effectLst/></p:bgPr></p:bg><p:spTree>$empty</p:spTree></p:cSld><p:clrMap $map/><p:sldLayoutIdLst><p:sldLayoutId id=\"2147483649\" r:id=\"rId1\"/></p:sldLayoutIdLst></p:sldMaster>")
            zip.add("ppt/slideMasters/_rels/slideMaster1.xml.rels", links(listOf(Triple("rId1", "slideLayout", "../slideLayouts/slideLayout1.xml"), Triple("rId2", "theme", "../theme/theme1.xml"))))
            zip.add("ppt/slideLayouts/slideLayout1.xml", "$head<p:sldLayout $ns type=\"blank\"><p:cSld name=\"Blank\"><p:spTree>$empty</p:spTree></p:cSld><p:clrMapOvr><a:masterClrMapping/></p:clrMapOvr></p:sldLayout>")
            zip.add("ppt/slideLayouts/_rels/slideLayout1.xml.rels", links(listOf(Triple("rId1", "slideMaster", "../slideMasters/slideMaster1.xml"))))
            zip.add("ppt/theme/theme1.xml", theme)
            zip.finish()
        } finally { zip.close() }
    }
}
