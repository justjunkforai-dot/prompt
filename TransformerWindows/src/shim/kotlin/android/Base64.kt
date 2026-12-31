package android.util
object Base64 {
    const val DEFAULT = 0; const val NO_WRAP = 2
    @JvmStatic fun encodeToString(data: ByteArray, how: Int): String = java.util.Base64.getEncoder().encodeToString(data)
    @JvmStatic fun decode(text: String, how: Int): ByteArray = java.util.Base64.getMimeDecoder().decode(text)
}
