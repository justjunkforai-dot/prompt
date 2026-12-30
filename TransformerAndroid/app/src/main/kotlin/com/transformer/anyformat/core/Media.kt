package com.transformer.anyformat.core

import java.io.File

/** STUB (helper A), from Media.swift */
object Media {
    val videoTargets: List<String> = emptyList()
    val animationTargets: List<String> = emptyList()
    val audioTargets: List<String> = emptyList()
    /** One at a time, cancellable. [duration] in seconds is for the progress. */
    suspend fun ffmpeg(arguments: List<String>, duration: Double = 0.0, progress: (Double) -> Unit = {}) {}
    /** One picture of a video, for lists. */
    suspend fun poster(input: File, png: File) {}
}
