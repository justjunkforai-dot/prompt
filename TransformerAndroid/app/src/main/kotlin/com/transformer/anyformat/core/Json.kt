package com.transformer.anyformat.core

import java.io.File
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json

/** Reads what's there, so a file from an older or newer version, or from the iPhone, still opens. */
val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false; coerceInputValues = true; isLenient = true; allowSpecialFloatingPointValues = true }

/** Milliseconds since 1970 here, seconds since 2001 in files, as the iPhone app writes them: backups work on both. */
object SwiftDate : KSerializer<Long> {
    private const val BEGIN = 978_307_200_000L
    override val descriptor = PrimitiveSerialDescriptor("Date", PrimitiveKind.DOUBLE)
    override fun serialize(encoder: Encoder, value: Long) = encoder.encodeDouble((value - BEGIN) / 1000.0)
    override fun deserialize(decoder: Decoder) = Math.round(decoder.decodeDouble() * 1000) + BEGIN
}

/** Writes a file in one step: whoever reads it finds the old or the new one, never half of it. */
fun File.writeSafely(data: ByteArray) {
    parentFile?.mkdirs()
    val draft = File(parentFile, "$name.${System.nanoTime()}.new")
    try { draft.writeBytes(data); if (!draft.renameTo(this)) { delete(); draft.renameTo(this) } } finally { draft.delete() }
}
inline fun <reified T> File.writeJson(value: T) = writeSafely(json.encodeToString(value).encodeToByteArray())
/** Nothing when it isn't there or can't be read. */
inline fun <reified T> File.readJson(): T? = try { json.decodeFromString<T>(readText()) } catch (_: Exception) { null }

/** Small things kept next to songs and pages: lyrics, covers, pages for when there's no internet. */
object Beside {
    fun file(kind: String, name: String) = File(File(Paths.support, "beside/$kind").apply { mkdirs() }, hash(name))
    fun data(kind: String, name: String): ByteArray? = file(kind, name).takeIf { it.isFile }?.let { runCatching { it.readBytes() }.getOrNull() }
    fun keep(data: ByteArray, kind: String, name: String) { runCatching { file(kind, name).writeSafely(data) } }
    fun remove(kind: String, name: String) { file(kind, name).delete() }
    inline fun <reified T> read(kind: String, name: String): T? = file(kind, name).readJson<T>()
    inline fun <reified T> write(value: T, kind: String, name: String) { runCatching { file(kind, name).writeJson(value) } }
}
