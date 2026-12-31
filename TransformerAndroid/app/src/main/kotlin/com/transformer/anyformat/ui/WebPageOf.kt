package com.transformer.anyformat.ui

import java.io.File

sealed interface WebPageOf { data class Text(val html: String, /** Transparent, for pictures. */ val isClear: Boolean = false) : WebPageOf; data class Local(val file: File) : WebPageOf }
