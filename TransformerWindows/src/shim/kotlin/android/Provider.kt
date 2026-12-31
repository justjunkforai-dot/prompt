@file:Suppress("unused")
package android.provider
object OpenableColumns { const val DISPLAY_NAME = "_display_name"; const val SIZE = "_size" }
object MediaStore {
    const val EXTRA_MEDIA_FOCUS = "android.intent.extra.focus"; const val EXTRA_MEDIA_ARTIST = "android.intent.extra.artist"
    object Audio { object Artists { const val ENTRY_CONTENT_TYPE = "vnd.android.cursor.item/artist" } }
}
