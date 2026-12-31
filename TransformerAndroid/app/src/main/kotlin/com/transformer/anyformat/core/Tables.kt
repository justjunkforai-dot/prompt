package com.transformer.anyformat.core

import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

data class Sheet(val name: String, val rows: List<List<String>>)

/** Spreadsheets, databases and text in the shape of a table. */
object Tables {
    val targets = listOf("xlsx", "csv", "tsv", "json", "html", "md", "xml", "yaml", "ods", "sql", "txt")

    // MARK: Reading

    /** Nothing when it isn't a kind of table. */
    suspend fun read(file: File): List<Sheet>? = when (file.extension.lowercase()) {
        "csv", "tsv" -> listOf(Sheet(Paths.stem(file.name), parseDelimited(decodeText(file.readBytes()))))
        "xlsx", "xlsm" -> Package(file).use(::readXLSX)
        "ods" -> Package(file).use(::readODS)
        "xls" -> OldExcel.read(file)
        "numbers" -> IWork.tables(file)
        "sqlite", "sqlite3", "db" -> readSQLite(file)
        else -> null
    }

    fun parseDelimited(text: String): List<List<String>> {
        val sample = text.lineSequence().firstOrNull { it.isNotEmpty() }.orEmpty().take(4000)
        val delimiter = charArrayOf(',', ';', '\t', '|').maxByOrNull { c -> sample.count { it == c } }!!
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0
        fun cell() { row += field.toString(); field.setLength(0) }
        while (i < text.length) {
            val c = text[i++]
            if (quoted) {
                if (c != '"') field.append(c) else if (i < text.length && text[i] == '"') { field.append('"'); i++ } else quoted = false
            } else if (c == '"' && field.isEmpty()) quoted = true
            else if (c == delimiter) cell()
            else if (c == '\n' || c == '\r') { if (c == '\r' && i < text.length && text[i] == '\n') i++; cell(); rows += row; row = ArrayList() }
            else field.append(c)
        }
        if (field.isNotEmpty() || row.isNotEmpty()) { cell(); rows += row }
        return rows
    }

    private fun readXLSX(zip: Package): List<Sheet> {
        val book = zip.xml("xl/workbook.xml") ?: throw AppError("This spreadsheet is damaged.")
        val shared = ArrayList<String>()
        // Guides to the pronunciation (rPh) aren't part of the text.
        zip.data("xl/sharedStrings.xml")?.let { data -> XNode.each(data, "si") { si -> shared += si.children.filter { it.name != "rPh" }.joinToString("") { part -> if (part.name == "t") part.text else part.all("t").joinToString("") { it.text } } } }
        val targets = zip.relations("xl/_rels/workbook.xml.rels")
        val dates = dateStyles(zip.xml("xl/styles.xml"))
        val from1904 = book.first("workbookPr")?.get("date1904") in setOf("1", "true")
        return book.first("sheets")?.all("sheet").orEmpty().mapNotNull { sheet ->
            val target = targets[sheet["id"] ?: ""] ?: return@mapNotNull null
            val data = zip.data(if (target.startsWith("/")) target else "xl/$target") ?: return@mapNotNull null
            val rows = ArrayList<List<String>>()
            XNode.each(data, "row") { row ->
                // Empty rows are left out of the file; they come back, within reason.
                val n = row["r"]?.toIntOrNull()
                if (n != null && n - 1 > rows.size && n - 1 - rows.size < 10_000) while (rows.size < n - 1) rows += emptyList<String>()
                val cells = ArrayList<String>()
                for (c in row.all("c")) {
                    val column = columnIndex(c["r"] ?: "") ?: cells.size
                    while (cells.size < column) cells += ""
                    val v = c.first("v")?.text ?: ""
                    // Programs that can't calculate leave the result out.
                    if (v.isEmpty() && c["t"] != "inlineStr") cells += c.first("f")?.text?.takeIf { it.isNotEmpty() }?.let { "=$it" } ?: ""
                    else cells += when (c["t"]) {
                        "s" -> v.toIntOrNull()?.let(shared::getOrNull) ?: ""
                        "inlineStr" -> c.first("is")?.findAll("t").orEmpty().joinToString("") { it.text }
                        "b" -> if (v == "1") "TRUE" else "FALSE"
                        "str", "e", "d" -> v
                        else -> if (c["s"]?.toIntOrNull() in dates) v.toDoubleOrNull()?.let { date(it + if (from1904) 1462 else 0) } ?: v else number(v)
                    }
                }
                rows += cells
            }
            Sheet(sheet["name"] ?: "Sheet", rows)
        }
    }

    /** Files hold 12.300000000000001 where people see 12.3. */
    internal fun number(s: String): String {
        if (s.length < 16 && 'E' !in s && 'e' !in s) return s
        val n = s.toBigDecimalOrNull()?.round(MathContext(15)) ?: return s
        return if (n.signum() == 0) "0" else n.stripTrailingZeros().let { if (it.scale() in -20..20) it.toPlainString() else it.toString() }
    }
    internal fun number(n: Double): String = if (!n.isFinite()) "" else number(BigDecimal(n).toString()).removeSuffix(".0")

    fun columnIndex(reference: String): Int? {
        val letters = reference.takeWhile { it in 'A'..'Z' }
        return if (letters.isEmpty() || letters.length > 3) null else letters.fold(0) { sum, c -> sum * 26 + (c - 'A') + 1 } - 1
    }
    fun columnName(index: Int): String {
        var n = index + 1
        var out = ""
        while (n > 0) { out = ('A' + (n - 1) % 26) + out; n = (n - 1) / 26 }
        return out
    }

    private val notCode = Regex("\"[^\"]*\"|\\[[^\\]]*\\]|\\\\.")
    /** Whether a number format is one for dates or times. */
    internal fun isDate(id: Int, code: String?): Boolean = if (code == null) id in 14..22 || id in 45..47 else code != "General" && notCode.replace(code, "").any { it.lowercaseChar() in "ymdhs" }
    private fun dateStyles(styles: XNode?): Set<Int> {
        val codes = styles?.first("numFmts")?.all("numFmt").orEmpty().associate { it["numFmtId"]?.toIntOrNull() to it["formatCode"] }
        return styles?.first("cellXfs")?.all("xf").orEmpty().withIndex().filter { (_, xf) -> xf["numFmtId"]?.toIntOrNull()?.let { isDate(it, codes[it]) } == true }.map { it.index }.toSet()
    }
    /** [serial] counts days since the end of 1899. */
    internal fun date(serial: Double): String {
        if (serial !in 0.0..2958466.0) return number(serial)
        val time = LocalDateTime.ofEpochSecond(Math.round((serial - 25569) * 86400), 0, ZoneOffset.UTC)
        return time.format(DateTimeFormatter.ofPattern(if (serial < 1) "HH:mm:ss" else if (serial != Math.floor(serial)) "yyyy-MM-dd HH:mm:ss" else "yyyy-MM-dd", Locale.ROOT))
    }

    private fun readODS(zip: Package): List<Sheet> {
        val out = ArrayList<Sheet>()
        var rows = ArrayList<List<String>>()
        XNode.each(zip.data("content.xml") ?: throw AppError("This spreadsheet is damaged."), "table-row", "table") { node ->
            if (node.name == "table") {
                while (rows.isNotEmpty() && rows.last().isEmpty()) rows.removeAt(rows.size - 1)
                out += Sheet(node["name"] ?: "Sheet", rows)
                rows = ArrayList()
                return@each
            }
            val cells = ArrayList<String>()
            for (cell in node.elements) if (cell.name == "table-cell" || cell.name == "covered-table-cell") {
                val lines = cell.all("p")
                val text = if (lines.isEmpty()) cell["value"] ?: "" else lines.joinToString("\n") { it.text }
                repeat((cell["number-columns-repeated"]?.toIntOrNull() ?: 1).coerceAtMost(if (text.isEmpty()) 200 else 1000)) { cells += text }
            }
            while (cells.isNotEmpty() && cells.last().isEmpty()) cells.removeAt(cells.size - 1)
            repeat(if (cells.isEmpty()) 1 else (node["number-rows-repeated"]?.toIntOrNull() ?: 1).coerceAtMost(1000)) { rows += cells }
        }
        return out
    }

    private suspend fun readSQLite(file: File): List<Sheet> {
        // SQLite may want to write next to the file, so it gets a copy, with what hasn't been put into the file yet.
        val copy = File(Paths.temporary(), "copy.db")
        Paths.copy(file, copy)
        File(file.path + "-wal").takeIf { it.isFile }?.let { Paths.copy(it, File(copy.path + "-wal")) }
        val wrong = { e: Exception -> AppError("This isn't a database that can be read (${e.message?.substringBefore('\n')?.take(120)}).") }
        // Without a handler of its own Android would delete a damaged database.
        val db = try { SQLiteDatabase.openDatabase(copy.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS) { } } catch (e: Exception) { throw wrong(e) }
        fun quote(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
        try {
            val names = db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name", null).use { c -> List(c.count) { c.moveToPosition(it); c.getString(0) ?: "" } }
            var problem: Exception? = null
            val sheets = names.mapNotNull { name ->
                try {
                    val columns = db.rawQuery("SELECT * FROM ${quote(name)} LIMIT 0", null).use { it.columnNames.toList() }
                    // Android can't hold more than 2 MB of one row, so bytes stay where they are.
                    val parts = columns.joinToString { val c = quote(it); "CASE typeof($c) WHEN 'blob' THEN '(' || length($c) || ' bytes)' WHEN 'text' THEN substr($c, 1, 200000) ELSE $c END" }
                    db.rawQuery("SELECT $parts FROM ${quote(name)}", null).use { c ->
                        val rows = arrayListOf(columns)
                        while (c.moveToNext()) rows += columns.indices.map { c.getString(it) ?: "" }
                        Sheet(name, rows)
                    }
                } catch (e: Exception) { problem = e; null }  // a table that needs an extension of its own
            }
            problem?.let { if (sheets.isEmpty()) throw wrong(it) }
            return sheets
        } catch (e: AppError) { throw e } catch (e: Exception) { throw wrong(e) } finally { db.close() }
    }

    // MARK: Writing

    /** Text holds one table, so a workbook with several sheets becomes several files. */
    fun write(sheets: List<Sheet>, folder: File, name: String, ext: String): List<File> {
        if (sheets.isEmpty()) throw AppError("No table was found in this file.")
        val single = File(folder, "$name.$ext")
        when (ext) {
            "xlsx" -> writeXLSX(sheets, single)
            "ods" -> writeODS(sheets, single)
            "json" -> single.writeText(Structured.pretty(if (sheets.size == 1) records(sheets[0]) else sheets.associate { it.name to records(it) }))
            "sql" -> single.writeText(sheets.joinToString("\n", transform = ::sql))
            "csv", "tsv", "txt" -> {
                val delimiter = if (ext == "csv") "," else "\t"
                return sheets.map { sheet ->
                    val file = if (sheets.size == 1) single else Paths.unique("$name - ${sheet.name}.$ext", folder)
                    file.apply { writeText(delimited(sheet.rows, delimiter)) }
                }
            }
            else -> throw AppError("Tables can't become .$ext.")
        }
        return listOf(single)
    }

    fun delimited(rows: List<List<String>>, delimiter: String): String = rows.joinToString("\n", postfix = "\n") { row ->
        row.joinToString(delimiter) { if (delimiter in it || '"' in it || '\n' in it || '\r' in it) "\"" + it.replace("\"", "\"\"") + "\"" else it }
    }

    private val plainNumber = Regex("""-?(0|[1-9]\d{0,14})(\.\d{1,15})?""")
    fun isNumber(s: String): Boolean = s.isNotEmpty() && (s[0] == '-' || s[0] in '0'..'9') && plainNumber.matches(s)

    /** The first row has the keys, every following one becomes an object. */
    fun records(sheet: Sheet): List<Map<String, Any?>> {
        val header = sheet.rows.firstOrNull() ?: return emptyList()
        val used = LinkedHashSet<String>()
        for ((i, title) in header.withIndex()) { var key = title.ifEmpty { "column${i + 1}" }; while (!used.add(key)) key += "_" }
        return sheet.rows.drop(1).filter { row -> row.any { it.isNotEmpty() } }.map { row ->
            used.withIndex().associate { (i, key) -> val value = row.getOrElse(i) { "" }; key to if (isNumber(value)) value.toLongOrNull() ?: BigDecimal(value) else value }
        }
    }

    private fun sql(sheet: Sheet): String {
        val header = sheet.rows.firstOrNull() ?: return ""
        fun quote(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
        val table = quote(sheet.name)
        return "CREATE TABLE $table (${header.withIndex().joinToString { (i, h) -> quote(h.ifEmpty { "column${i + 1}" }) }});\n" + sheet.rows.drop(1).joinToString("") { row ->
            "INSERT INTO $table VALUES (${header.indices.joinToString { i -> val v = row.getOrElse(i) { "" }; if (isNumber(v)) v else "'" + v.replace("'", "''") + "'" }});\n"
        }
    }

    private fun writeXLSX(sheets: List<Sheet>, target: File) {
        val head = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
        val ns = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        val rel = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        val pkg = "http://schemas.openxmlformats.org/package/2006"
        val names = HashSet<String>()
        // Excel: 31 characters at most, none of []:*?/\, and no two alike.
        val titles = sheets.map { sheet ->
            val base = sheet.name.map { if (it in "[]:*?/\\") '-' else it }.joinToString("").take(28).ifEmpty { "Sheet" }
            var name = base
            var n = 2
            while (!names.add(name.lowercase())) name = "$base ${n++}"
            name
        }
        Archive.zip(target) {
            add("[Content_Types].xml", "$head<Types xmlns=\"$pkg/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/><Default Extension=\"xml\" ContentType=\"application/xml\"/>" +
                "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>" +
                sheets.indices.joinToString("") { "<Override PartName=\"/xl/worksheets/sheet${it + 1}.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>" } + "</Types>")
            add("_rels/.rels", "$head<Relationships xmlns=\"$pkg/relationships\"><Relationship Id=\"rId1\" Type=\"$rel/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>")
            add("xl/workbook.xml", "$head<workbook xmlns=\"$ns\" xmlns:r=\"$rel\"><sheets>${titles.withIndex().joinToString("") { (i, name) -> "<sheet name=\"${escapeXML(name)}\" sheetId=\"${i + 1}\" r:id=\"rId${i + 1}\"/>" }}</sheets></workbook>")
            add("xl/_rels/workbook.xml.rels", "$head<Relationships xmlns=\"$pkg/relationships\">${sheets.indices.joinToString("") { "<Relationship Id=\"rId${it + 1}\" Type=\"$rel/worksheet\" Target=\"worksheets/sheet${it + 1}.xml\"/>" }}</Relationships>")
            for ((i, sheet) in sheets.withIndex()) {
                val body = StringBuilder("$head<worksheet xmlns=\"$ns\"><sheetData>")
                for ((r, row) in sheet.rows.withIndex()) if (row.isNotEmpty()) {
                    body.append("<row r=\"${r + 1}\">")
                    for ((c, cell) in row.withIndex()) if (cell.isNotEmpty()) {
                        val place = columnName(c) + (r + 1)
                        body.append(if (isNumber(cell)) "<c r=\"$place\"><v>$cell</v></c>" else "<c r=\"$place\" t=\"inlineStr\"><is><t xml:space=\"preserve\">${escapeXML(cell.take(32767))}</t></is></c>")
                    }
                    body.append("</row>")
                }
                add("xl/worksheets/sheet${i + 1}.xml", body.append("</sheetData></worksheet>").toString())
            }
        }
    }

    private fun writeODS(sheets: List<Sheet>, target: File) {
        val body = StringBuilder("<office:spreadsheet>")
        for (sheet in sheets) {
            body.append("<table:table table:name=\"${escapeXML(sheet.name)}\">")
            for (row in sheet.rows) {
                body.append("<table:table-row>").append(if (row.isEmpty()) "<table:table-cell/>" else "")
                for (cell in row) body.append("<table:table-cell ${if (isNumber(cell)) "office:value-type=\"float\" office:value=\"$cell\"" else "office:value-type=\"string\""}>${cell.split('\n').joinToString("") { "<text:p>${escapeXML(it)}</text:p>" }}</table:table-cell>")
                body.append("</table:table-row>")
            }
            body.append("</table:table>")
        }
        OpenDocument.write(target, "spreadsheet", body = body.append("</office:spreadsheet>").toString())
    }
}
