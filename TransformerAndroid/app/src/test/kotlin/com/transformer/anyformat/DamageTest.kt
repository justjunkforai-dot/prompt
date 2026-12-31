package com.transformer.anyformat

import com.transformer.anyformat.core.*
import java.io.File
import java.io.IOException
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertTrue
import org.junit.Test

/** Broken files: whatever is in them, reading ends, and with a message at worst. */
class DamageTest : EngineTest() {
    private val rounds = (System.getenv("DAMAGE") ?: "25").toInt()

    private fun damaged(data: ByteArray, random: Random): ByteArray = when (random.nextInt(4)) {
        0 -> data.copyOf(random.nextInt(1, data.size))
        1 -> data.copyOf().also { d -> repeat(random.nextInt(1, 20)) { d[random.nextInt(d.size)] = random.nextInt().toByte() } }
        // Numbers become huge or negative.
        2 -> data.copyOf().also { d -> repeat(random.nextInt(1, 6)) { val at = random.nextInt(d.size); for (i in at until minOf(d.size, at + 4)) d[i] = if (random.nextBoolean()) -1 else 0x7F } }
        else -> { val a = random.nextInt(data.size); val b = random.nextInt(a, data.size); data.copyOf(a) + data.copyOfRange(b, data.size) }
    }

    private suspend fun batter(names: List<String>, read: suspend (File) -> Unit) {
        val bad = LinkedHashMap<String, String>()
        for (name in names) for (round in 0 until rounds) {
            val data = damaged(File(System.getProperty("fixtures"), name).readBytes(), Random(round * 31 + name.hashCode()))
            val file = file(name, data)
            val start = System.nanoTime()
            try { read(file) } catch (e: CancellationException) { throw e } catch (_: AppError) {} catch (_: NeedsPassword) {} catch (_: WrongPassword) {} catch (_: IOException) {} catch (e: Throwable) {
                bad.getOrPut("$name: ${e.javaClass.simpleName} ${e.message?.take(60)} at ${e.stackTrace.filter { "transformer" in it.className }.take(3).joinToString(" < ") { "${it.fileName}:${it.lineNumber}" }}") { "round $round" }
            }
            val seconds = (System.nanoTime() - start) / 1e9
            if (seconds > 10) bad["$name round $round took $seconds s"] = ""
        }
        assertTrue(bad.entries.joinToString("\n") { "${it.key} (${it.value})" }, bad.isEmpty())
    }

    @Test(timeout = 100_000) fun documents() = test {
        batter(listOf("sample.docx", "sample.doc", "sample.rtf", "sample.odt", "sample.html", "sample.md", "sample.epub", "sample.mobi", "sample.ipynb", "sample.pptx", "sample.ppt", "sample.odp", "sample.txt", "sample.pdf")) { file ->
            Converter.richDoc(file, FileKind.byName(file.name)).let { doc -> for (ext in listOf("docx", "rtf", "html", "md")) doc.write(File(file.path + ".$ext"), ext) }
        }
    }
    @Test(timeout = 100_000) fun tables() = test { batter(listOf("sample.xlsx", "sample.xls", "sample.ods", "sample.csv", "sample.sqlite")) { Converter.sheets(it, FileKind.TABLE) } }
    @Test(timeout = 100_000) fun data() = test { batter(listOf("sample.json", "sample.yaml", "sample.xml")) { Converter.sheets(it, FileKind.DATA) } }
    @Test(timeout = 100_000) fun archives() = test { batter(listOf("rar4.rar", "rar5.rar", "locked.rar", "sample.cab", "sample.lzh", "sample.epub")) { val zip = if (it.name == "sample.epub") File(it.path + ".zip").also { z -> it.renameTo(z) } else it; Archive.list(zip); Archive.extract(zip, Paths.temporary()) } }
    @Test(timeout = 100_000) fun models() = test { batter(listOf("cube.obj")) { file -> val m = Models.read(file); for (ext in Models.targets) { val f = File(file.path + ".$ext"); Models.write(m, f, ext); val broken = File(file.path + ".x.$ext"); broken.writeBytes(damaged(f.readBytes(), Random(ext.hashCode() + file.length().toInt()))); try { Models.draw(Models.read(broken), 60) } catch (_: AppError) {} catch (_: IOException) {} } } }
}
