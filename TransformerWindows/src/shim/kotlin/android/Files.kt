package android.os

import java.io.File

/** A file that's open. Nobody here can do anything with its number. */
class ParcelFileDescriptor private constructor() : AutoCloseable {
    override fun close() {}
    companion object { const val MODE_READ_ONLY = 1; @JvmStatic fun open(file: File, mode: Int): ParcelFileDescriptor { if (!file.exists()) throw java.io.FileNotFoundException(file.path); return ParcelFileDescriptor() } }
}
