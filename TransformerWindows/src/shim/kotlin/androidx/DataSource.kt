@file:Suppress("unused", "UNUSED_PARAMETER")
package androidx.media3.datasource

import android.net.Uri
import androidx.media3.common.C
import java.io.IOException

/** Where the bytes of a song come from. The same as Android's, so that Stream.kt works here as it does there. */
interface DataSource {
    fun interface Factory { fun createDataSource(): DataSource }
    fun open(spec: DataSpec): Long
    /** How many bytes there were, or [C.RESULT_END_OF_INPUT]. */
    fun read(buffer: ByteArray, offset: Int, length: Int): Int
    fun getUri(): Uri?
    fun getResponseHeaders(): Map<String, List<String>> = emptyMap()
    fun close()
}
class DataSpec(@JvmField val uri: Uri, @JvmField val position: Long = 0, @JvmField val length: Long = C.LENGTH_UNSET.toLong(), @JvmField val httpRequestHeaders: Map<String, String> = emptyMap())
abstract class BaseDataSource(isNetwork: Boolean) : DataSource {
    protected fun transferInitializing(spec: DataSpec) {}
    protected fun transferStarted(spec: DataSpec) {}
    protected fun bytesTransferred(count: Int) {}
    protected fun transferEnded() {}
}
open class DataSourceException(@JvmField val reason: Int) : IOException("Error $reason")
