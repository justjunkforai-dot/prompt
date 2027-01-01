package com.transformer.anyformat

import com.transformer.anyformat.core.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ArchiveTest : EngineTest() {
    private inline fun <reified E : Throwable> refuses(what: String, body: () -> Unit) { try { body() } catch (e: Throwable) { if (e is E) return; throw AssertionError("$what: $e", e) }; fail("$what went through") }

    @Test fun roundTrips() = test {
        val folder = folder()
        val failures = ArrayList<String>()
        for (format in Archive.writable - Archive.singleFile.toSet()) try {
            val archive = File(Paths.temporary(), "a.$format")
            val out = Paths.temporary()
            Archive.create(archive, listOf(folder), format, null) {}
            assertNull(Archive.extract(archive, out))
            assertEquals("hello", File(out, "Stuff/日本 é.txt").readText())
            assertArrayEquals(File(folder, "inner/data.bin").readBytes(), File(out, "Stuff/inner/data.bin").readBytes())
        } catch (e: Throwable) { failures += "$format: ${e.told}" }
        for (format in Archive.singleFile) try {
            val archive = File(Paths.temporary(), "data.bin.$format")
            val out = Paths.temporary()
            Archive.create(archive, listOf(File(folder, "inner/data.bin")), format, null) {}
            Archive.extract(archive, out)
            assertEquals(300_000, File(out, "data.bin").length())
        } catch (e: Throwable) { failures += "$format: ${e.told}" }
        println("CHECKED archives: ${Archive.writable.size} formats, ${failures.size} failed")
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }

    @Test fun passwords() = test {
        val folder = folder()
        for ((format, password) in listOf("zip" to "s3cret", "7z" to "s3cret é")) {
            val archive = File(Paths.temporary(), "locked.$format")
            Archive.create(archive, listOf(folder), format, password) {}
            refuses<NeedsPassword>("$format without its password") { Archive.extract(archive, Paths.temporary()) }
            refuses<WrongPassword>("$format with a wrong password") { Archive.extract(archive, Paths.temporary(), "wrong") }
            val out = Paths.temporary()
            Archive.extract(archive, out, password)
            assertTrue(format, File(out, "Stuff/inner/data.bin").isFile)
        }
        refuses<AppError>("an accented password for zip") { Archive.create(File(Paths.temporary(), "x.zip"), listOf(folder), "zip", "é") {} }
        refuses<NeedsPassword>("locked.rar") { Archive.extract(fixture("locked.rar"), Paths.temporary()) }
    }

    /** A locked list of files, turned into a table with the right password. */
    @Test fun listsALockedArchive() = test {
        val archive = File(Paths.temporary(), "locked.7z")
        Archive.create(archive, listOf(folder()), "7z", "s3cret") {}
        refuses<NeedsPassword>("the list") { Archive.list(archive) }
        assertTrue(Archive.list(archive, "s3cret").any { it.path.endsWith("data.bin") })
        assertTrue("data.bin" in convert(archive, "csv", "List of contents", ConvertOptions(password = "s3cret"))[0].readText())
    }

    @Test fun twoFilesWithOneName() = test {
        val archive = File(Paths.temporary(), "twice.zip")
        val out = Paths.temporary()
        // Java refuses to write such a file, so the second name is changed afterwards.
        Archive.zip(archive) { add("a.txt", "one".encodeToByteArray(), true); add("b.txt", "two".encodeToByteArray(), true) }
        archive.writeBytes(String(archive.readBytes(), Charsets.ISO_8859_1).replace("b.txt", "a.txt").toByteArray(Charsets.ISO_8859_1))
        Archive.extract(archive, out)
        assertEquals(setOf("one", "two"), out.listFiles()!!.map { it.readText() }.toSet())
    }

    @Test fun foreignArchives() = test {
        for (name in listOf("rar4.rar", "rar5.rar", "sample.cab", "sample.lzh")) {
            val file = fixture(name)
            assertEquals(name, FileKind.ARCHIVE, FileKind.detect(file))
            assertTrue(name, Archive.list(file).isNotEmpty())
            val out = Paths.temporary()
            assertNull(name, Archive.extract(file, out))
            assertTrue(name, out.walk().any { it.isFile && it.length() > 0 })
        }
    }

    @Test fun aDamagedZipKeepsTheGoodFiles() = test {
        val folder = File(Paths.temporary(), "Clips").apply { mkdirs() }
        for (i in 1..4) File(folder, "$i.mp4").writeBytes(kotlin.random.Random(i).nextBytes(200_000))
        val archive = File(Paths.temporary(), "a.zip")
        val out = Paths.temporary()
        Archive.create(archive, listOf(folder), "zip", null) {}
        assertNull("a healthy zip must not be called damaged", Archive.extract(archive, Paths.temporary()))
        archive.writeBytes(archive.readBytes().also { for (i in 300_000 until 300_500) it[i] = (it[i].toInt() xor 0x55).toByte() })
        val damage = Archive.extract(archive, out)
        assertEquals(3, damage?.good)
        assertEquals(1, damage?.files?.size)
        assertEquals(3, File(out, "Clips").list()!!.count { "damaged" !in it })
        println("CHECKED damaged zip: ${damage?.summary} ${File(out, "Clips").list()!!.toList()}")
        refuses<AppError>("converting a damaged archive") { convert(archive, "7z", "Archives") }
    }

    /** The end is missing: what came before it is still there. */
    @Test fun aCutZipKeepsItsBeginning() = test {
        val folder = File(Paths.temporary(), "Clips").apply { mkdirs() }
        for (i in 1..4) File(folder, "$i.mp4").writeBytes(kotlin.random.Random(i).nextBytes(200_000))
        val archive = File(Paths.temporary(), "a.zip")
        Archive.create(archive, listOf(folder), "zip", null) {}
        archive.writeBytes(archive.readBytes().copyOf(500_000))
        val out = Paths.temporary()
        val damage = Archive.extract(archive, out)
        println("CHECKED cut zip: ${damage?.summary}")
        assertTrue(damage!!.isCutShort)
        assertEquals(2, damage.good)
    }

    @Test fun extractsOneFile() = test {
        val archive = File(Paths.temporary(), "a.zip")
        val out = Paths.temporary()
        Archive.create(archive, listOf(folder()), "zip", null) {}
        Archive.extract(archive, out, only = setOf("Stuff/日本 é.txt"))
        assertEquals(listOf("Stuff", "Stuff/日本 é.txt"), out.walk().drop(1).map { it.relativeTo(out).path }.sorted().toList())
    }

    /** Looking at the first file of a big archive doesn't unpack everything behind it. Here that couldn't even be read. */
    @Test fun nothingIsReadBehindWhatsWanted() = test {
        val folder = File(Paths.temporary(), "Clips").apply { mkdirs() }
        for (i in 1..4) File(folder, "$i.mp4").writeBytes(kotlin.random.Random(i).nextBytes(200_000))
        val archive = File(Paths.temporary(), "a.tar.gz")
        Archive.create(archive, listOf(folder), "tar.gz", null) {}
        archive.writeBytes(archive.readBytes().copyOf(500_000))
        val out = Paths.temporary()
        assertNull(Archive.extract(archive, out, only = setOf("Clips/1.mp4")))
        assertArrayEquals(File(folder, "1.mp4").readBytes(), File(out, "Clips/1.mp4").readBytes())
        assertEquals(1, out.walk().count { it.isFile })
    }

    /** Shared storage takes 255 bytes, and no half letters. */
    @Test fun longNamesFit() {
        for (name in listOf("日本語の長い名前".repeat(20) + ".zip", "Vol. " + "日本語".repeat(60), "🎵".repeat(100) + ".mp3", "x." + "🎵".repeat(90), "a." + "b".repeat(19) + "🎵".repeat(90), "a".repeat(50_000))) {
            val clean = Paths.clean(name)
            assertTrue("${clean.encodeToByteArray().size} bytes: $clean", clean.encodeToByteArray().size in 100..240)
            assertEquals("half a letter", clean, clean.encodeToByteArray().decodeToString())
        }
        assertTrue(Paths.clean("日本語の長い名前".repeat(20) + ".zip").endsWith(".zip"))
    }

    @Test fun hostilePathsStayInside() = test {
        assertEquals(listOf("etc", "passwd"), Archive.safeComponents("../../etc/passwd"))
        assertEquals(listOf("abs", "x"), Archive.safeComponents("/abs/./x"))
        assertEquals(listOf("win.ini"), Archive.safeComponents("..\\..\\win.ini"))
        val archive = File(Paths.temporary(), "evil.zip")
        Archive.zip(archive) { add("../../../evil.txt", "x"); add("/tmp/evil2.txt", "y") }
        val out = File(Paths.temporary(), "a/b/c").apply { mkdirs() }
        Archive.extract(archive, out)
        assertEquals(setOf("evil.txt", "tmp/evil2.txt"), out.walk().filter { it.isFile }.map { it.relativeTo(out).path }.toSet())
    }

    /** A little file that unpacks into far more than there's room for. */
    @Test fun stopsBeforeStorageRunsOut() = test {
        val archive = File(Paths.temporary(), "big.zip")
        Archive.zip(archive) { add("zeros", ByteArray(30_000_000)) }
        val real = Archive.room
        try { Archive.room = { 201L shl 20 }; refuses<OutOfSpace>("unpacking without room") { Archive.room = { 100L shl 20 }; Archive.extract(archive, Paths.temporary()) } } finally { Archive.room = real }
    }

    @Test fun archivesInArchives() = test {
        val inner = File(Paths.temporary(), "inner.7z")
        Archive.create(inner, listOf(folder()), "7z", null) {}
        val outer = File(Paths.temporary(), "outer.tar.gz")
        Archive.create(outer, listOf(inner), "tar.gz", null) {}
        val out = Paths.temporary()
        Archive.extract(outer, out)
        assertTrue(out.walk().any { it.name == "inner.7z" || it.name == "data.bin" })
    }

    @Test fun everyFormatFromAnArchive() = test { everything(fixture("sample.epub", "book.zip"), FileKind.ARCHIVE, setOf("Pictures inside, as one document")) }
    @Test fun everyFormatFromUnknownBytes() = test { everything(file("mystery.qqq", byteArrayOf(1, 0, -1, -2, 3) + "readable words here".encodeToByteArray() + byteArrayOf(0, -56, 7)), FileKind.OTHER) }

    @Test fun comicBooks() = test {
        val comic = File(Paths.temporary(), "comic.cbz")
        Archive.zip(comic) { for (n in listOf(10, 9, 1)) add("page $n.png", Images.png(drawing(320, 200 + n))); add("info.txt", "no picture") }
        for (format in listOf("pdf", "pptx")) assertTrue(convert(comic, format, "Pictures inside, as one document", kind = FileKind.ARCHIVE)[0].length() > 0)
        val pdf = convert(comic, "pdf", "Pictures inside, as one document", kind = FileKind.ARCHIVE)[0]
        assertEquals(3, Pdf.open(pdf).use { it.pageCount })
        assertEquals(listOf("page 1", "page 9", "page 10"), listOf("page 10", "page 9", "page 1").sortedWith(Converter::natural))
    }
}
