package com.transformer.anyformat.core

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateMapOf
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** Settings, under the same names as on the iPhone. Screens that read one are drawn again when it changes. */
object Prefs {
    private val store: SharedPreferences? by lazy { if (App.hasPhone) App.context.getSharedPreferences("settings", Context.MODE_PRIVATE) else null }
    private val values = mutableStateMapOf<String, Any?>()

    @Suppress("UNCHECKED_CAST")
    private fun <T> get(name: String): T? {
        if (!values.containsKey(name)) return store?.all?.get(name) as T?
        return values[name] as T?
    }
    fun has(name: String) = get<Any>(name) != null
    fun bool(name: String, default: Boolean = false) = get<Boolean>(name) ?: default
    fun int(name: String, default: Int = 0) = get<Int>(name) ?: default
    fun double(name: String, default: Double = 0.0) = get<String>(name)?.toDoubleOrNull() ?: default
    fun text(name: String) = get<String>(name)
    fun texts(name: String): List<String> = get<String>(name)?.let { json.decodeFromString<List<String>>(it) } ?: emptyList()

    /** Booleans, whole numbers, doubles, text and lists of text. Null forgets it. */
    fun set(name: String, value: Any?) {
        val plain = when (value) { is Double -> value.toString(); is Float -> value.toString(); is Collection<*> -> json.encodeToString(value.map { it.toString() }); else -> value }
        values[name] = plain
        store?.edit()?.apply {
            when (plain) { null -> remove(name); is Boolean -> putBoolean(name, plain); is Int -> putInt(name, plain); is Long -> putInt(name, plain.toInt()); else -> putString(name, plain.toString()) }
        }?.apply()
    }

    /** `var isOn by Prefs.flag("equalizer")` */
    fun flag(name: String, default: Boolean = false) = object : ReadWriteProperty<Any?, Boolean> {
        override fun getValue(thisRef: Any?, property: KProperty<*>) = bool(name, default)
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) = set(name, value)
    }
}
