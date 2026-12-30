package com.transformer.anyformat.core

import java.io.File

/** STUB (helper A), from Archive.swift */
object Archive {
    data class Entry(val path: String, val isFolder: Boolean, /** -1 when unknown */ val size: Long, val isEncrypted: Boolean = false) { val name: String get() = path.trimEnd('/').substringAfterLast('/') }
    class Damage(val summary: String)
    val writable: List<String> = listOf("zip")
    val singleFile: Set<String> = setOf("gz", "bz2", "xz", "zst", "lz", "lzma", "Z")
    val encryptable: Set<String> = setOf("zip", "7z", "cbz", "cb7")
    fun volumes(file: File): List<File> = listOf(file)
    /** Quick look at the first bytes. */
    fun canOpen(file: File): Boolean = false
    /** Slow for big ones: not on the main thread. */
    fun list(file: File, password: String? = null): List<Entry> = emptyList()
    /** Tells what couldn't be rescued from a broken archive, or nothing when all is well. */
    suspend fun extract(file: File, folder: File, password: String? = null, only: Set<String>? = null, progress: (Double) -> Unit = {}): Damage? = null
    suspend fun create(target: File, items: List<File>, format: String, password: String? = null, progress: (Double) -> Unit = {}) {}
}
