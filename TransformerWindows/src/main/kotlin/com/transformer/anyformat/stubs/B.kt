package com.transformer.anyformat.core
object Browser { val agent = "Mozilla/5.0"; fun export(): String? = null; fun visited(host: String) {}; fun signOutEverywhere() {} }
object WebRenderer { val isThere = false; suspend fun pdf(file: java.io.File, target: java.io.File) {}; suspend fun svg(file: java.io.File): android.graphics.Bitmap = throw AppError("No") }
object Voice { suspend fun speak(text: String, target: java.io.File, format: String, quality: Quality, progress: (Double) -> Unit) {} }
