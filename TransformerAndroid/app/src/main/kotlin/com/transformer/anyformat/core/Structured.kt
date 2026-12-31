package com.transformer.anyformat.core

import java.io.File
import java.math.BigDecimal
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.Date
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** JSON, YAML, XML and property lists. In between it's all maps (in the order of the file), lists, text, numbers, yes or no, dates, bytes and nothing. */
object Structured {
    val targets = listOf("json", "yaml", "xml", "plist")

    fun read(file: File): Any? {
        val data = file.readBytes()
        return when (file.extension.lowercase()) {
            "json", "geojson" -> try { plain(Json.parseToJsonElement(decodeText(data))) } catch (_: Exception) { throw AppError("This JSON file has a mistake in it, so it can't be converted.") }
            "yaml", "yml" -> try { Yaml.read(decodeText(data)) } catch (e: Exception) { throw AppError("This YAML file has a mistake in it, so it can't be converted." + if (e is AppError) " ${e.message}" else "") }
            "plist" -> Plist.read(data) ?: throw AppError("This property list is damaged.")
            else -> XNode.parse(data)?.let { mapOf(it.name to value(it)) } ?: throw AppError("This XML file is damaged.")
        }
    }

    private fun plain(e: JsonElement): Any? = when (e) {
        is JsonObject -> e.mapValuesTo(LinkedHashMap()) { plain(it.value) }
        is JsonArray -> e.map(::plain)
        is JsonNull -> null
        is JsonPrimitive -> if (e.isString) e.content else e.content.let { if (it == "true") true else if (it == "false") false else it.toLongOrNull() ?: BigDecimal(it) }
    }

    private fun value(node: XNode): Any {
        val text = node.children.filter { it.name == XNode.TEXT }.joinToString("") { it.value }.trim()
        val elements = node.elements
        if (node.attributes.isEmpty() && elements.isEmpty()) return text
        val out = LinkedHashMap<String, Any?>()
        for ((k, v) in node.attributes) out["@$k"] = v
        for ((name, group) in elements.groupBy { it.name }) out[name] = if (group.size == 1) value(group[0]) else group.map(::value)
        if (text.isNotEmpty()) out["#text"] = text
        return out
    }

    fun write(value: Any?, file: File, ext: String) {
        val clean = clean(value, ext == "plist")
        file.writeText(when (ext) {
            "json" -> pretty(clean)
            "yaml" -> StringBuilder().also { yaml(clean, 0, it) }.trim('\n', ' ').toString() + "\n"
            "plist" -> Plist.write(clean)
            "xml" -> {
                // A single key at the top is the natural root.
                val only = (clean as? Map<*, *>)?.entries?.singleOrNull()?.takeIf { it.value !is List<*> }
                StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n").also { xml(only?.key?.toString() ?: "root", if (only != null) only.value else clean, 0, it) }.toString()
            }
            else -> throw AppError("Data can't become .$ext.")
        })
    }

    @OptIn(ExperimentalSerializationApi::class) private val printer = Json { prettyPrint = true; prettyPrintIndent = "  " }
    fun pretty(value: Any?): String = printer.encodeToString(JsonElement.serializer(), element(value))
    fun compact(value: Any?): String = element(clean(value, false)).toString()
    private fun element(value: Any?): JsonElement = when (value) {
        null -> JsonNull
        is Map<*, *> -> JsonObject(value.entries.associate { it.key.toString() to element(it.value) })
        is List<*> -> JsonArray(value.map(::element))
        is Number -> JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        else -> JsonPrimitive(value.toString())
    }

    /** Makes dates, bytes, nothing and odd numbers fit into the format. */
    private fun clean(value: Any?, forPlist: Boolean): Any? = when (value) {
        is Map<*, *> -> LinkedHashMap<String, Any?>().also { out -> for ((k, v) in value) if (!(forPlist && v == null)) out[k.toString()] = clean(v, forPlist) }
        is List<*> -> value.filter { !(forPlist && it == null) }.map { clean(it, forPlist) }
        is Date -> if (forPlist) value else value.toInstant().truncatedTo(ChronoUnit.SECONDS).toString()
        is ByteArray -> if (forPlist) value else Base64.getEncoder().encodeToString(value)
        is Double -> if (value.isFinite()) (if (value == Math.rint(value) && Math.abs(value) < 1e15) value.toLong() else value) else value.toString()
        null -> if (forPlist) "" else null
        else -> value
    }

    internal fun scalar(value: Any?): String = when (value) { null -> "null"; is BigDecimal -> if (value.scale() in -20..40) value.toPlainString() else value.toString(); else -> value.toString() }

    private val word = Regex("[A-Za-z_/][A-Za-z0-9_ ./@-]*")
    private fun quoted(s: String) = if (word.matches(s) && !s.endsWith(" ") && s.lowercase() !in setOf("true", "false", "null", "yes", "no", "on", "off", "y", "n")) s else JsonPrimitive(s).toString()  // text in JSON is good YAML

    private fun yaml(value: Any?, depth: Int, out: StringBuilder) {
        val pad = "  ".repeat(depth)
        when (value) {
            is Map<*, *> -> if (value.isEmpty()) out.append(" {}\n") else { out.append('\n'); for ((k, v) in value) { out.append(pad).append(quoted(k.toString())).append(':'); yaml(v, depth + 1, out) } }
            is List<*> -> if (value.isEmpty()) out.append(" []\n") else {
                out.append('\n')
                for (item in value) {
                    out.append(pad).append('-')
                    val start = out.length
                    yaml(item, depth + 1, out)
                    // "- key: value" keeps the first key on the line of the dash.
                    if (out[start] == '\n') { var end = start + 1; while (out[end] == ' ') end++; out.replace(start, end, " ") }
                }
            }
            is String -> out.append(' ').append(quoted(value)).append('\n')
            else -> out.append(' ').append(scalar(value)).append('\n')
        }
    }

    private fun legal(name: String): String {
        val plain = name.map { if (it.isLetterOrDigit() || it in "_-.") it else '_' }.joinToString("")
        return if (plain.firstOrNull()?.let { it.isLetter() || it == '_' } != true) "_$plain" else plain
    }
    private fun xml(rawName: String, value: Any?, depth: Int, out: StringBuilder) {
        val name = legal(rawName)
        val pad = "  ".repeat(depth)
        when (value) {
            is Map<*, *> -> {
                fun isAttribute(k: Any?, v: Any?) = k.toString().startsWith("@") && v !is Map<*, *> && v !is List<*>
                val inside = value.filter { (k, v) -> !isAttribute(k, v) && k != "#text" }
                out.append(pad).append('<').append(name)
                for ((k, v) in value) if (isAttribute(k, v)) out.append(" ${legal(k.toString().drop(1))}=\"${escapeXML(scalar(v))}\"")
                out.append('>').append(if ("#text" in value) escapeXML(scalar(value["#text"])) else "")
                if (inside.isNotEmpty()) { out.append('\n'); for ((k, v) in inside) xml(k.toString(), v, depth + 1, out); out.append(pad) }
                out.append("</$name>\n")
            }
            is List<*> -> if (depth == 0) { out.append("<$name>\n"); for (item in value) xml("item", item, 1, out); out.append("</$name>\n") } else for (item in value) xml(name, item, depth, out)
            else -> out.append("$pad<$name>${escapeXML(scalar(value))}</$name>\n")
        }
    }

    /** A list of objects (perhaps wrapped in a key) is a table. */
    fun table(value: Any?, name: String): Sheet? {
        var list = value as? List<*>
        var node = value
        while (list == null && node is Map<*, *> && node.size == 1) { node = node.values.first(); list = node as? List<*> }
        if (list == null && node is Map<*, *>) list = node.values.filterIsInstance<List<*>>().maxByOrNull { it.size } ?: listOf(node)
        if (list.isNullOrEmpty()) return null
        fun cell(v: Any?): String = when (v) { null -> ""; is List<*>, is Map<*, *> -> compact(v); is String -> v; else -> scalar(clean(v, false)) }
        if (list.all { it is List<*> }) return Sheet(name, list.map { row -> (row as List<*>).map(::cell) })
        if (!list.all { it is Map<*, *> }) return Sheet(name, listOf(listOf("value")) + list.map { listOf(cell(it)) })
        val keys = list.flatMapTo(LinkedHashSet()) { (it as Map<*, *>).keys }.toList()
        return Sheet(name, listOf(keys.map { it.toString() }) + list.map { row -> keys.map { cell((row as Map<*, *>)[it]) } })
    }
}
