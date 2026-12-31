package com.transformer.anyformat

import com.transformer.anyformat.core.*
import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class TablesTest : EngineTest() {
    @Test fun everyFormatFromASpreadsheet() = test { everything(fixture("sample.xlsx"), FileKind.TABLE) }
    @Test fun everyFormatFromJSON() = test { everything(fixture("sample.json"), FileKind.DATA) }
    @Test fun everyFormatFromADatabase() = test { everything(fixture("sample.sqlite"), FileKind.TABLE, setOf("Pictures", "Archives", "Raw bytes as text")) }

    @Test fun cellsAreKept() = test {
        for (name in listOf("sample.csv", "sample.xlsx", "sample.xls", "sample.ods")) assertEquals(name, listOf("Tea", "12", "hot, black"), Converter.sheets(fixture(name), FileKind.TABLE)!![0].rows[1].take(3))
    }

    /** There and back again, with everything that could break a table. */
    @Test fun roundTrips() = test {
        val rows = listOf(listOf("name", "note", "price"), listOf("Tea, green", "he said \"hot\"", "1.5"), listOf("Zoë 日本", "two\nlines", "-3"), listOf("0012", " x ", ""), listOf("=1+1", "<b>&amp;</b>", "1e5"))
        for (ext in listOf("xlsx", "ods", "csv", "tsv")) {
            val file = Tables.write(listOf(Sheet("Things", rows)), Paths.temporary(), "t", ext)[0]
            val back = Tables.read(file)!![0].rows.map { r -> List(3) { r.getOrElse(it) { "" } } }
            for ((a, b) in rows.zip(back)) assertEquals(ext, a.map { it.trim() }, b.map { it.trim() })
        }
        val two = Tables.write(listOf(Sheet("One", rows), Sheet("Two", rows)), Paths.temporary(), "t", "csv")
        assertEquals(2, two.size)
        val book = Tables.write(listOf(Sheet("One", rows), Sheet("Two", rows)), Paths.temporary(), "t", "xlsx")[0]
        assertEquals(listOf("One", "Two"), Tables.read(book)!!.map { it.name })
    }

    @Test fun separatorsAreGuessed() {
        assertEquals(listOf(listOf("a", "b"), listOf("1", "2,5")), Tables.parseDelimited("a;b\n1;2,5\n"))
        assertEquals(listOf(listOf("a", "b\nc", "d\"e")), Tables.parseDelimited("a,\"b\nc\",\"d\"\"e\"\r\n"))
    }

    @Test fun datesInSpreadsheets() {
        assertEquals("2024-02-29", Tables.date(45351.0))
        assertEquals("AB", Tables.columnName(27))
        assertEquals(27, Tables.columnIndex("AB12"))
    }

    /** What people write in YAML files. */
    @Test fun yaml() = test {
        val text = """
            # settings
            name: "Zoë: \"x\""
            plain: it's fine # not this
            count: 0x1F
            big: 1_000
            yes: true
            none: ~
            list:
              - one
              - {a: 1, b: [2, 3]}
              - key: v
                other: w
            text: |
              line one
                line two
            folded: >-
              goes
              on
            base: &b {x: 1}
            copy: *b
            more:
              <<: *b
              y: 2
        """.trimIndent()
        val value = Structured.read(file("a.yaml", text)) as Map<*, *>
        assertEquals("Zoë: \"x\"", value["name"])
        assertEquals("it's fine", value["plain"])
        assertEquals(31, (value["count"] as Number).toInt())
        assertEquals(true, value["yes"])
        assertTrue("none" in value && value["none"] == null)
        assertEquals("line one\n  line two\n", value["text"])
        assertEquals("goes on", value["folded"])
        val list = value["list"] as List<*>
        assertEquals(listOf(2, 3), ((list[1] as Map<*, *>)["b"] as List<*>).map { (it as Number).toInt() })
        assertEquals("w", (list[2] as Map<*, *>)["other"])
        assertEquals(1, ((value["copy"] as Map<*, *>)["x"] as Number).toInt())
        assertEquals(setOf("x", "y"), (value["more"] as Map<*, *>).keys.toSet())
    }

    /** Ten lines that stand for a billion. */
    @Test fun yamlThatRepeatsItself() = test {
        val bomb = file("a.yaml", "a0: &a0 [x, x, x, x, x, x, x, x, x, x]\n" + (1..9).joinToString("\n") { "a$it: &a$it [" + List(10) { _ -> "*a${it - 1}" }.joinToString(", ") + "]" })
        try { convert(bomb, "json", "Data"); fail("wrote a billion") } catch (e: AppError) { assertTrue(e.told, "too large" in e.told) }
    }

    @Test fun structuredDataRoundTrips() = test {
        val value = linkedMapOf<String, Any?>("text" to "a: b #c\n- d", "empty" to "", "number" to 12.5, "whole" to 123456789012, "yes" to true, "list" to listOf(1, "two", listOf<Any?>(), linkedMapOf<String, Any?>()), "looks like" to listOf("true", "12", "null", "~", " x"), "inner" to linkedMapOf("ü" to "日本"))
        for (ext in listOf("json", "yaml", "plist")) {
            val file = File(Paths.temporary(), "a.$ext")
            Structured.write(value, file, ext)
            assertEquals(ext, Structured.compact(value), Structured.compact(Structured.read(file)))
        }
        val xml = File(Paths.temporary(), "a.xml")
        Structured.write(value, xml, "xml")
        assertTrue("日本" in Structured.compact(Structured.read(xml)))
    }

    /** Made by Python, as Apple makes them. */
    @Test fun binaryPropertyLists() = test {
        val file = File(Paths.temporary(), "a.plist")
        val made = ProcessBuilder("python3", "-I", "-c", "import plistlib,sys,datetime\nplistlib.dump({'a':[1,-2,3.5,True],'b':{'c':'Zoë','d':b'xyz'},'e':datetime.datetime(2024,2,29,12,0),'big':2**40},open(sys.argv[1],'wb'),fmt=plistlib.FMT_BINARY)", file.path).start().waitFor()
        assumeTrue("Python isn't here", made == 0)
        assertEquals(FileKind.DATA, FileKind.detect(file))
        val value = Structured.read(file) as Map<*, *>
        assertEquals("[1,-2,3.5,true]", Structured.compact(value["a"]))
        assertEquals("Zoë", (value["b"] as Map<*, *>)["c"])
        assertEquals(1L shl 40, (value["big"] as Number).toLong())
        println("CHECKED plist: ${Structured.compact(value)}")
    }

    @Test fun brokenDataStillBecomesADocument() = test {
        val file = file("typo.json", "{\"a\": 1,, }")
        try { convert(file, "yaml", "Data"); fail("read it") } catch (_: AppError) {}
        words.clear()
        convert(file, "pdf", "Documents")
        assertTrue("\"a\"" in words.joinToString(""))
    }

    @Test fun hugeTables() = test {
        val file = File(Paths.temporary(), "big.csv")
        file.bufferedWriter().use { w -> for (i in 0 until 100_000) w.write("$i,row number $i,${i * 1.5},\"x, y\"\n") }
        val made = convert(file, "xlsx", "Tables")[0]
        assertEquals(100_000, Tables.read(made)!![0].rows.size)
    }

    /** Apple's own format, which nobody describes. The file comes from the Python program numbers-parser. */
    @Test fun numbersFiles() = test {
        val file = file("sample.numbers", javaClass.getResourceAsStream("/sample.numbers")!!.readBytes())
        assertEquals(FileKind.TABLE, FileKind.detect(file))
        val sheets = Tables.read(file)!!
        assertEquals(2, sheets.size)
        assertEquals(listOf(listOf("Name", "Amount", "Note"), listOf("Tea", "12", "hot, black"), listOf("Coffee", "30.5", "say \"hi\"")), sheets[0].rows.take(3).map { it.take(3) })
        assertEquals("Zoë 日本", sheets[0].rows[4][0])
        assertEquals("-3", sheets[0].rows[4][1])
        assertEquals("other", sheets[1].rows[0][0])
        println("CHECKED numbers: ${sheets.map { it.name to it.rows.take(4) }}")
    }
}
