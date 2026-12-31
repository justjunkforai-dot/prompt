@file:Suppress("unused", "UNUSED_PARAMETER")
package android.database

/** Rows, one after the other. */
interface Cursor : AutoCloseable {
    companion object { const val FIELD_TYPE_NULL = 0; const val FIELD_TYPE_INTEGER = 1; const val FIELD_TYPE_FLOAT = 2; const val FIELD_TYPE_STRING = 3; const val FIELD_TYPE_BLOB = 4 }
    fun moveToNext(): Boolean
    /** Only forwards. */
    fun moveToPosition(n: Int): Boolean
    val count: Int
    fun moveToFirst(): Boolean
    val columnCount: Int
    val columnNames: Array<String>
    fun getString(n: Int): String?
    fun getLong(n: Int): Long
    fun getInt(n: Int): Int
    fun getDouble(n: Int): Double
    fun getBlob(n: Int): ByteArray?
    fun getType(n: Int): Int
    fun isNull(n: Int): Boolean
}
