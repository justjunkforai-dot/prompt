package com.transformer.anyformat.core

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshots.Snapshot
import java.io.File
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Settings. Whoever reads one while a screen is drawn sees it change. They're in a small file, written a moment after the last change and when the app ends. */
object Prefs {
    private val file: File? get() = if (App.hasPhone) File(App.context.filesDir, "settings.json") else null
    private val values = mutableStateMapOf<String, Any>()
    private var isRead = false
    private var writing: Job? = null

    private fun read() {
        if (isRead) return
        synchronized(this) {
            if (isRead) return
            val all = runCatching { json.parseToJsonElement(file!!.readText()) as JsonObject }.getOrNull().orEmpty().mapValues { (_, value) -> value.jsonPrimitive.let { if (it.isString) it.content else it.booleanOrNull ?: it.longOrNull?.toInt() ?: it.content } }
            Snapshot.withoutReadObservation { values.putAll(all) }
            isRead = true
        }
    }
    private fun get(name: String): Any? { read(); return values[name] }
    fun has(name: String) = get(name) != null
    fun bool(name: String, default: Boolean = false) = get(name) as? Boolean ?: default
    fun int(name: String, default: Int = 0) = get(name) as? Int ?: default
    fun double(name: String, default: Double = 0.0) = get(name)?.toString()?.toDoubleOrNull() ?: default
    fun text(name: String) = get(name) as? String
    fun texts(name: String): List<String> = text(name)?.let { runCatching { json.decodeFromString<List<String>>(it) }.getOrNull() } ?: emptyList()

    /** Booleans, whole numbers, doubles, text and lists of text. Null forgets it. */
    fun set(name: String, value: Any?) {
        read()
        val plain = when (value) { null, is Boolean, is Int -> value; is Long -> value.toInt(); is Collection<*> -> json.encodeToString(value.map { it.toString() }); else -> value.toString() }
        if (plain == null) values.remove(name) else values[name] = plain
        if (!App.hasPhone) return
        writing?.cancel()
        writing = App.scope.launch { delay(400); val now = HashMap(values); launch(Dispatchers.IO) { write(now) } }
    }
    /** Also when the app ends. */
    fun save() { if (isRead && App.hasPhone) write(HashMap(values)) }
    @Synchronized private fun write(now: Map<String, Any>) {
        val file = file ?: return
        runCatching { file.writeSafely(JsonObject(now.toSortedMap().mapValues { (_, value) -> when (value) { is Boolean -> JsonPrimitive(value); is Int -> JsonPrimitive(value); else -> JsonPrimitive(value.toString()) } }).toString().encodeToByteArray()) }
    }

    /** `var isOn by Prefs.flag("equalizer")` */
    fun flag(name: String, default: Boolean = false) = object : ReadWriteProperty<Any?, Boolean> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = bool(name, default)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) = set(name, value)
    }
}
