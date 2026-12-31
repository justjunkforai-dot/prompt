package com.transformer.anyformat.core

import android.graphics.Typeface
import java.io.File
import java.io.RandomAccessFile

object Fonts {
    class Font(val name: String, val face: Typeface)

    /** Every font in the file: a .ttc has several. */
    fun read(file: File): List<Font> {
        val damaged = AppError("This font is damaged.")
        val names = try { names(file) } catch (_: java.io.IOException) { throw damaged }
        return names.mapIndexedNotNull { i, name -> runCatching { Typeface.Builder(file).setTtcIndex(i).build() }.getOrNull()?.let { Font(name ?: Paths.stem(file.name), it) } }.ifEmpty { throw damaged }
    }

    /** The full names, as the fonts themselves have them. */
    fun names(file: File): List<String?> = RandomAccessFile(file, "r").use { f ->
        fun tag() = ByteArray(4).also { f.readFully(it) }.let { String(it, Charsets.ISO_8859_1) }
        fun name(start: Long): String? {
            f.seek(start + 4)
            val count = f.readUnsignedShort()
            for (i in 0 until count) {
                f.seek(start + 12 + i * 16)
                if (tag() != "name") continue
                f.skipBytes(4)
                val table = f.readInt().toLong() and 0xFFFFFFFFL
                f.seek(table + 2)
                val entries = f.readUnsignedShort()
                val texts = table + f.readUnsignedShort()
                var best: String? = null
                var worth = 0
                for (n in 0 until entries) {
                    f.seek(table + 6 + n * 12)
                    val platform = f.readUnsignedShort(); f.skipBytes(2)
                    val language = f.readUnsignedShort()
                    val kind = f.readUnsignedShort()
                    val size = f.readUnsignedShort()
                    val at = f.readUnsignedShort()
                    // 4 is the full name, 1 the family. English, if there's a choice.
                    val value = (if (kind == 4) 4 else if (kind == 1) 1 else continue) + if (platform != 1 && language == 0x409) 2 else if (platform != 1) 1 else 0
                    if (value <= worth) continue
                    f.seek(texts + at)
                    best = String(ByteArray(size).also { f.readFully(it) }, if (platform == 1) Bytes.letters(10000) else Charsets.UTF_16BE)
                    worth = value
                }
                return best
            }
            return null
        }
        if (tag() == "ttcf") { f.seek(8); val count = f.readInt().coerceIn(0, 200); List(count) { f.seek(12 + it * 4L); name(f.readInt().toLong() and 0xFFFFFFFFL) } } else listOf(name(0))
    }
}
