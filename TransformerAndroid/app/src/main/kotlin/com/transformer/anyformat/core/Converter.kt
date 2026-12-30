package com.transformer.anyformat.core

import java.io.File

data class TargetGroup(val title: String, val formats: List<String>)
@Suppress("EnumEntryName") enum class Quality(val title: String) { small("Small"), balanced("Balanced"), best("Best") }
data class ConvertOptions(val quality: Quality = Quality.balanced, /** Opens the file. */ val password: String? = null, /** Locks what's made. */ val newPassword: String? = null)

/** STUB (helper A), from Converter.swift */
object Converter {
    fun groups(kind: FileKind, file: File): List<TargetGroup> = emptyList()
    suspend fun convert(file: File, kind: FileKind, format: String, group: String, options: ConvertOptions, folder: File, progress: (Double) -> Unit): List<File> = emptyList()
    suspend fun combine(files: List<File>, target: File, progress: (Double) -> Unit) {}
}
