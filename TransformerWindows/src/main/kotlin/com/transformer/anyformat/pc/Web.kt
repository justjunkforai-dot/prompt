package com.transformer.anyformat.pc

import java.io.File

/** What comes with the app besides itself: "python", and "TransformerWeb.exe". */
internal object Bundled {
    fun file(name: String): File? {
        System.getProperty("compose.application.resources.dir")?.let { File(it, name) }?.takeIf { it.exists() }?.let { return it }
        // While the app is being worked on: what the scripts have made.
        val made = if (name == "python") "python/${if (Places.isWindows) "windows" else "linux"}" else "web/$name"
        return generateSequence(File("").absoluteFile) { it.parentFile }.flatMap { sequenceOf(File(it, "build/$made"), File(it, "TransformerWindows/build/$made")) }.firstOrNull { it.exists() }
    }
}
