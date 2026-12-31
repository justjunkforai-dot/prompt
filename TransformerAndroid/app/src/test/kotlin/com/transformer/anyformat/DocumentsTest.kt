package com.transformer.anyformat

import com.transformer.anyformat.core.*
import com.transformer.anyformat.core.RichDoc.Block
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class DocumentsTest : EngineTest() {
    @Test fun everyFormatFromWord() = test { everything(fixture("sample.docx"), FileKind.DOCUMENT) }
    @Test fun everyFormatFromAPDF() = test { everything(fixture("sample.pdf"), FileKind.PDF) }
    @Test fun everyFormatFromAProgram() = test { everything(fixture("sample.swift"), FileKind.TEXT) }

    /** Every input we claim to read. */
    @Test fun allDocumentsKeepTheirWords() = test {
        val failures = ArrayList<String>()
        for (name in listOf("sample.docx", "sample.doc", "sample.rtf", "sample.odt", "sample.html", "sample.md", "sample.epub", "sample.mobi", "sample.ipynb", "sample.pptx", "sample.ppt", "sample.odp", "sample.txt", "sample.swift",
            "sample.xlsx", "sample.xls", "sample.ods", "sample.csv", "sample.sqlite", "sample.json", "sample.yaml", "sample.xml", "sample.pdf")) try {
            val file = fixture(name)
            val kind = FileKind.detect(file)
            val text = Converter.richDoc(file, kind).text()
            if ("Hello" !in text) failures += "$name lost its words: ${text.take(200)}"
            if (kind == FileKind.PDF) continue
            words.clear()
            val made = convert(file, "pdf", "Documents")[0]
            if ("Hello" !in words.joinToString("")) failures += "$name: its PDF lost its words: ${words.take(20)}"
            made.copyTo(File(File(System.getProperty("documents")!!).parentFile, "results/pages/$name.pdf"), true)
        } catch (e: Throwable) { failures += "$name: ${e.told} ${e.stackTrace.firstOrNull { "transformer" in it.className }}" }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun formattingSurvives() = test {
        val doc = RichDoc.markdown("# Title\n\nSome **bold**, *slanted* and [link](https://example.com)\n\n1. one\n2. two\n\n- dot\n  - deeper\n\n> said\n\n| a | b |\n|---|---|\n| 1 | 2 |\n\n```\nlet x = 1 < 2\n```\n")
        val failures = ArrayList<String>()
        for (ext in listOf("docx", "odt", "epub", "html", "rtf", "md", "fb2")) {
            val file = File(Paths.temporary(), "x.$ext")
            doc.write(file, ext)
            val back = RichDoc.read(file, FileKind.DOCUMENT)!!
            fun need(ok: Boolean, what: String) { if (!ok) failures += "$ext lost $what: " + back.blocks.map { b -> when (b) { is Block.Heading -> "H${b.level} ${b.runs.map { it.text }}"; is Block.Item -> "I${b.ordered}${b.level} ${b.runs.map { it.text }}"; is Block.Paragraph -> "P ${b.runs.map { it.text + (it.link ?: "") }}"; else -> b.javaClass.simpleName } } }
            fun has(test: (RichDoc.Run) -> Boolean) = back.blocks.any { it is Block.Paragraph && it.runs.any(test) }
            need(back.tables.firstOrNull() == listOf(listOf("a", "b"), listOf("1", "2")), "the table: ${back.tables}")
            need(back.blocks.any { it is Block.Heading && it.level == 1 && it.runs.joinToString("") { r -> r.text } == "Title" }, "the title")
            need(has { it.bold && it.text == "bold" }, "bold")
            need(has { it.italic && it.text == "slanted" }, "italic")
            need(has { it.link == "https://example.com" }, "the link")
            need(back.blocks.count { it is Block.Item && it.ordered } == 2 || ext == "fb2", "the numbers")
            need(back.blocks.any { it is Block.Item && !it.ordered && it.level == 1 } || ext == "fb2", "the inner list")
            need("let x = 1 < 2" in back.text(), "the program")
        }
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun picturesStayInDocuments() = test {
        val doc = RichDoc("Holiday", listOf(Block.Heading(1, RichDoc.plain("Holiday")), Block.Picture(Images.png(drawing()), true, 320, 200), Images.page(drawing(640, 400))))
        for (ext in listOf("docx", "odt", "epub", "html", "rtf", "fb2")) {
            val file = File(Paths.temporary(), "x.$ext")
            doc.write(file, ext)
            assertEquals(ext, 2, RichDoc.read(file, FileKind.DOCUMENT)!!.blocks.count { it is Block.Picture })
        }
    }

    @Test fun combinesIntoOnePDF() = test {
        val out = File(Paths.temporary(), "all.pdf")
        Converter.combine(listOf(photo(), fixture("sample.pdf"), fixture("sample.md")), out) {}
        val pages = Pdf.open(fixture("sample.pdf")).use { it.pageCount }
        assertEquals(pages + 2, Pdf.open(out).use { it.pageCount })
        try { Converter.combine(listOf(photo(), sound()), out) {}; fail("a sound in a PDF") } catch (e: AppError) { assertTrue("tone.wav" in e.told) }
    }

    @Test fun lockedPDFs() = test {
        val locked = File(Paths.temporary(), "locked.pdf")
        App.context
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(App.context)
        com.tom_roush.pdfbox.pdmodel.PDDocument.load(fixture("sample.pdf")).use { d ->
            d.protect(com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy("owner", "s3cret", com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission()).apply { encryptionKeyLength = 128 })
            d.save(locked)
        }
        try { convert(locked, "txt", "Documents"); fail("opened without its password") } catch (_: NeedsPassword) {}
        try { convert(locked, "txt", "Documents", ConvertOptions(password = "no")); fail("opened with a wrong password") } catch (_: WrongPassword) {}
        assertTrue("Hello" in convert(locked, "txt", "Documents", ConvertOptions(password = "s3cret"))[0].readText())
        assertTrue(convert(locked, "png", "Pictures", ConvertOptions(password = "s3cret"))[0].length() > 0)
    }

    @Test fun longPDFToSlides() = test {
        val page = fixture("sample.pdf")
        val long = File(Paths.temporary(), "long.pdf")
        Converter.combine(List(60) { page }, long) {}
        val made = convert(long, "pptx", "Documents")[0]
        assertTrue(entries(made).count { it.startsWith("ppt/media/") } >= 60)
        assertTrue(SlideShow.read(made).slides.size >= 60)
    }

    /** Lines of a PDF grow together again. */
    /** The same few files as LibreOffice saves them in every format. */
    private suspend fun office(): Map<String, java.io.File> {
        val out = HashMap<String, java.io.File>()
        java.util.zip.ZipInputStream(javaClass.getResourceAsStream("/office.zip")!!).use { zip -> while (true) { val entry = zip.nextEntry ?: break; out[entry.name.substringAfter('.')] = file(entry.name, zip.readBytes()) } }
        return out
    }
    @Test fun documentsOfOtherPrograms() = test {
        val files = office()
        for (kind in listOf("docx", "doc", "odt", "rtf")) {
            val doc = RichDoc.read(files.getValue(kind), FileKind.DOCUMENT)!!
            val items = doc.blocks.filterIsInstance<RichDoc.Block.Item>()
            assertEquals(kind, listOf("dot", "inner dot", "one", "two", "inner one"), items.map { item -> item.runs.joinToString("") { it.text } })
            assertEquals(kind, listOf(false, false, true, true, true), items.map { it.ordered })
            if (kind == "docx") assertEquals(listOf(0, 1, 0, 0, 1), items.map { it.level })
            assertEquals(kind, "Annual report", doc.blocks.filterIsInstance<RichDoc.Block.Heading>().first().runs.joinToString("") { it.text })
            val table = doc.blocks.filterIsInstance<RichDoc.Block.Table>().single().rows
            assertEquals(kind, 46, table.size)
            assertEquals(kind, listOf("Row 0", "text", "0.0", "multi\nline"), table[1].map { it.trim() })
            assertEquals(kind, 1, doc.blocks.count { it is RichDoc.Block.Picture })
            val runs = doc.blocks.filterIsInstance<RichDoc.Block.Paragraph>().first { it.runs.size > 5 }.runs
            assertTrue(kind, runs.any { it.bold && it.text == "bold" } && runs.any { it.italic && it.text == "italic" } && runs.any { it.underline && it.text == "underlined" } && runs.any { it.strike && it.text == "struck" })
        }
    }
    @Test fun slidesOfOtherPrograms() = test {
        val files = office()
        for (kind in listOf("pptx", "ppt", "odp")) {
            val show = SlideShow.read(files.getValue(kind))
            assertEquals(kind, 3, show.slides.size)
            assertEquals(kind, 0xFF1F2A44.toInt(), show.slides[0].color)
            assertEquals(kind, -1, show.slides[0].shapes.first { it.isTitle }.lines[0].looks[0].color)
            assertEquals(kind, listOf(0, 1, 2, 0), show.slides[1].shapes.flatMap { it.lines }.filter { it.isItem }.map { it.level })
            val shapes = show.slides[2].shapes
            // Seven boxes in seven colours, the turned one and the two lines.
            val boxes = shapes.filter { shape -> shape.lines.any { line -> line.runs.any { it.text == "Box" } } }
            assertEquals(kind, listOf(0x4472C4, 0xED7D31, 0x70AD47, 0xFFC000, 0x5B9BD5, 0xA5A5A5, 0x264478), boxes.map { it.fill!! and 0xFFFFFF })
            assertEquals(kind, 30.0, shapes.first { shape -> shape.lines.any { line -> line.runs.any { it.text == "Turned" } } }.box!!.turn, 0.5)
            if (kind != "odp") assertEquals(kind, listOf("line", "lineUp"), shapes.map { it.form }.filter { "line" in it }.take(2))
            assertEquals(kind, 1, shapes.count { it.picture != null && it.crop!![0] > 0.05 })
            assertTrue(kind, shapes.flatMap { it.lines }.any { line -> line.align == 1 && line.runs.any { it.text == "right red" } })
        }
    }
    @Test fun tablesOfOtherPrograms() = test {
        val files = office()
        for (kind in listOf("xls", "ods", "xlsx")) {
            val sheets = Tables.read(files.getValue(kind))!!
            assertEquals(kind, listOf("Sales", "Wide"), sheets.map { it.name })
            assertEquals(kind, listOf("2024-01-01", "Item 1", "10"), sheets[0].rows[1].take(3))
            assertEquals(kind, if (kind == "xlsx") "=C2*2" else "20", sheets[0].rows[1][3])
            assertEquals(kind, 25, sheets[1].rows[0].size)
        }
    }

    @Test fun linesBecomeParagraphs() {
        assertEquals(listOf("The first line goes on in the second one.", "A new one that is broken in the middle."), Converter.paragraphs(listOf("The first line goes on in", "the second one.", "A new one that is bro-", "ken in the middle.")))
        assertEquals(listOf("one", "two", "• a", "• b"), Converter.paragraphs(listOf("one", "", "two", "• a", "• b")))
    }

    @Test fun wrongExtensionsAreSeenThrough() = test {
        assertEquals(FileKind.IMAGE, FileKind.detect(file("notes.txt", photo().readBytes())))
        assertEquals(FileKind.PDF, FileKind.detect(fixture("sample.pdf", "noext")))
        assertEquals(FileKind.ARCHIVE, FileKind.detect(fixture("rar4.rar", "thing.dat")))
        assertEquals(FileKind.VIDEO, FileKind.detect(file("movie", video().readBytes())))
        assertTrue(convert(fixture("sample.pdf", "noext"), "docx", "Documents")[0].length() > 0)
        assertTrue(convert(file("notes.txt", photo().readBytes()), "webp", "Pictures")[0].length() > 0)
    }

    @Test fun jobsCleanUpAfterThemselves() = test {
        val left = Paths.cleaningUp { Paths.temporary().also { File(it, "x").writeBytes(byteArrayOf(1)) } }
        assertFalse(left.exists())
    }

    @Test fun rawBytes() {
        assertEquals("00000010  48 65 6c 6c 6f 0a " + "   ".repeat(10) + " Hello.", Converter.hexRow("Hello\n".encodeToByteArray(), 16, 16))
    }
}
