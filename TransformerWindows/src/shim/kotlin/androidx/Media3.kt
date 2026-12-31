@file:Suppress("unused")
package androidx.media3.common

/** The few words of Android's player that the rest of the app uses. The player itself is an own one, see PcDeck. */
object C { const val RESULT_END_OF_INPUT = -1; const val LENGTH_UNSET = -1; const val TIME_UNSET = Long.MIN_VALUE + 1 }
open class PlaybackException(message: String?, cause: Throwable?, val errorCode: Int) : Exception(message, cause) {
    companion object {
        const val ERROR_CODE_UNSPECIFIED = 1000
        const val ERROR_CODE_IO_UNSPECIFIED = 2000
        const val ERROR_CODE_IO_NETWORK_CONNECTION_FAILED = 2001
        const val ERROR_CODE_IO_BAD_HTTP_STATUS = 2004
        const val ERROR_CODE_IO_FILE_NOT_FOUND = 2005
        const val ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE = 2008
        const val ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED = 3003
        const val ERROR_CODE_DECODING_FAILED = 4003
    }
}
class MediaMetadata(@JvmField val title: CharSequence? = null, @JvmField val station: CharSequence? = null) { companion object { @JvmField val EMPTY = MediaMetadata() } }
/** What a deck shows of itself: the names a radio station sends, and the picture, if there is one. */
interface Player { val mediaMetadata: MediaMetadata }
