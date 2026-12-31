@file:Suppress("unused")
package android.net

import java.io.File
import java.net.URLDecoder

/** An address, as Android has it. Files are "file:///C:/…". */
class Uri private constructor(private val text: String) {
    val scheme: String? = Regex("^([A-Za-z][A-Za-z0-9+.-]*):").find(text)?.groupValues?.get(1)
    private val rest = if (scheme == null) text else text.drop(scheme.length + 1)
    val isHierarchical get() = scheme == null || rest.startsWith("/")
    val isOpaque get() = !isHierarchical
    val encodedSchemeSpecificPart: String get() = rest.substringBefore('#')
    val schemeSpecificPart: String get() = decode(encodedSchemeSpecificPart)
    val encodedAuthority: String? = if (rest.startsWith("//")) rest.drop(2).takeWhile { it !in "/?#" } else null
    val authority: String? get() = encodedAuthority?.let(::decode)
    val host: String? get() = authority?.substringAfterLast('@')?.replace(Regex(":\\d+$"), "")?.ifEmpty { null }
    val port: Int get() = authority?.substringAfterLast(':', "")?.toIntOrNull() ?: -1
    val encodedPath: String? get() = if (isOpaque) null else (if (encodedAuthority == null) rest else rest.drop(2 + encodedAuthority.length)).takeWhile { it !in "?#" }
    val path: String? get() = encodedPath?.let(::decode)?.let { if (scheme == "file" && Regex("^/[A-Za-z]:").containsMatchIn(it)) it.drop(1) else it }
    val encodedQuery: String? get() = rest.substringBefore('#').substringAfter('?', "").ifEmpty { null }
    val query: String? get() = encodedQuery?.let(::decode)
    val encodedFragment: String? get() = rest.substringAfter('#', "").ifEmpty { null }
    val fragment: String? get() = encodedFragment?.let(::decode)
    val pathSegments: List<String> get() = encodedPath.orEmpty().split('/').filter { it.isNotEmpty() }.map(::decode)
    val lastPathSegment: String? get() = pathSegments.lastOrNull()
    private val parts get() = encodedQuery?.split('&').orEmpty().map { it.substringBefore('=') to it.substringAfter('=', "") }
    fun getQueryParameter(name: String): String? = parts.firstOrNull { decode(it.first) == name }?.second?.let { decode(it.replace('+', ' ')) }
    fun getQueryParameters(name: String): List<String> = parts.filter { decode(it.first) == name }.map { decode(it.second.replace('+', ' ')) }
    val queryParameterNames: Set<String> get() = parts.mapTo(LinkedHashSet()) { decode(it.first) }
    fun buildUpon() = Builder(this)
    override fun toString() = text
    override fun equals(other: Any?) = other is Uri && other.text == text
    override fun hashCode() = text.hashCode()

    class Builder internal constructor(from: Uri?) {
        constructor() : this(null)
        private var scheme = from?.scheme; private var authority = from?.encodedAuthority; private var path = from?.encodedPath.orEmpty(); private var query = from?.encodedQuery.orEmpty(); private var fragment = from?.encodedFragment
        fun scheme(s: String?) = apply { scheme = s }
        fun authority(a: String?) = apply { authority = a?.let { encode(it, ":@[]") } }
        fun path(p: String) = apply { path = encode(p, "/") }
        fun appendPath(p: String) = apply { path = path.trimEnd('/') + "/" + encode(p) }
        fun clearQuery() = apply { query = "" }
        fun appendQueryParameter(name: String, value: String) = apply { query += (if (query.isEmpty()) "" else "&") + encode(name) + "=" + encode(value) }
        fun fragment(f: String?) = apply { fragment = f?.let(::encode) }
        fun build() = Uri((scheme?.let { "$it:" } ?: "") + (authority?.let { "//$it" } ?: "") + (if (authority != null && path.isNotEmpty() && !path.startsWith("/")) "/" else "") + path + (if (query.isEmpty()) "" else "?$query") + (fragment?.let { "#$it" } ?: ""))
    }

    companion object {
        @JvmField val EMPTY = Uri("")
        @JvmStatic fun parse(text: String) = Uri(text)
        @JvmStatic fun fromFile(file: File) = Uri("file://" + encode(file.absolutePath.replace('\\', '/').let { if (it.startsWith("/")) it else "/$it" }, "/:"))
        @JvmStatic fun fromParts(scheme: String, part: String, fragment: String?) = Uri("$scheme:" + encode(part, "/:@") + (fragment?.let { "#" + encode(it) } ?: ""))
        private const val PLAIN = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_-!.~'()*"
        @JvmStatic fun encode(text: String): String = encode(text, null)
        @JvmStatic fun encode(text: String, allow: String?): String = buildString {
            for (byte in text.toByteArray()) { val c = (byte.toInt() and 255).toChar(); if (c in PLAIN || allow != null && c in allow) append(c) else append('%').append("%02X".format(byte.toInt() and 255)) }
        }
        @JvmStatic fun decode(text: String): String = if ('%' !in text) text else runCatching { URLDecoder.decode(text.replace("+", "%2B"), "UTF-8") }.getOrDefault(text)
    }
}
