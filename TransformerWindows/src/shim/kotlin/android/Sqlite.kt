@file:Suppress("unused", "UNUSED_PARAMETER")
package android.database.sqlite

import android.database.Cursor
import java.sql.DriverManager
import java.sql.ResultSet

/** SQLite through Java's way to databases. */
class SQLiteDatabase private constructor(private val line: java.sql.Connection) : AutoCloseable {
    fun interface CursorFactory { fun make() }
    fun interface ErrorHandler { fun broken(db: SQLiteDatabase?) }
    fun rawQuery(sql: String, values: Array<String>?): Cursor {
        val ask = line.prepareStatement(sql)
        values?.forEachIndexed { n, v -> ask.setString(n + 1, v) }
        return Rows(ask, ask.executeQuery()) { rawQuery("SELECT count(*) FROM ($sql)", values).use { it.moveToNext(); it.getInt(0) } }
    }
    fun execSQL(sql: String) { line.createStatement().use { it.execute(sql) } }
    override fun close() = line.close()

    private class Rows(private val ask: java.sql.Statement, private val rows: ResultSet, private val all: () -> Int) : Cursor {
        private var at = -1
        override val count: Int by lazy(all)
        override fun moveToNext() = rows.next().also { if (it) at++ }
        override fun moveToFirst() = at == 0 || at < 0 && moveToNext()
        override fun moveToPosition(n: Int): Boolean { if (n < at) throw UnsupportedOperationException("Only forwards"); while (at < n) if (!moveToNext()) return false; return true }
        override val columnCount = rows.metaData.columnCount
        override val columnNames get() = Array(columnCount) { rows.metaData.getColumnName(it + 1) }
        override fun getString(n: Int): String? = rows.getString(n + 1)
        override fun getLong(n: Int) = rows.getLong(n + 1)
        override fun getInt(n: Int) = rows.getInt(n + 1)
        override fun getDouble(n: Int) = rows.getDouble(n + 1)
        override fun getBlob(n: Int): ByteArray? = rows.getBytes(n + 1)
        override fun isNull(n: Int) = rows.getObject(n + 1) == null
        override fun getType(n: Int) = when (rows.getObject(n + 1)) { null -> Cursor.FIELD_TYPE_NULL; is Int, is Long -> Cursor.FIELD_TYPE_INTEGER; is Double, is Float -> Cursor.FIELD_TYPE_FLOAT; is ByteArray -> Cursor.FIELD_TYPE_BLOB; else -> Cursor.FIELD_TYPE_STRING }
        override fun close() { rows.close(); ask.close() }
    }
    companion object {
        const val OPEN_READWRITE = 0
        const val OPEN_READONLY = 1
        const val NO_LOCALIZED_COLLATORS = 16
        @JvmStatic fun openDatabase(path: String, factory: CursorFactory?, flags: Int, onBroken: ErrorHandler?): SQLiteDatabase =
            SQLiteDatabase(DriverManager.getConnection("jdbc:sqlite:$path")).also { db -> try { db.rawQuery("SELECT count(*) FROM sqlite_master", null).use { it.moveToNext() } } catch (e: Exception) { db.close(); throw e } }
    }
}
