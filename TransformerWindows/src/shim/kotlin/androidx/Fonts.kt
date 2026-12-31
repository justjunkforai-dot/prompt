package androidx.compose.ui.text.font
/** A file with letters that comes with the app. */
fun Font(name: String, weight: FontWeight = FontWeight.Normal, style: FontStyle = FontStyle.Normal, variationSettings: FontVariation.Settings = FontVariation.Settings(weight, style)): Font =
    // Not by its name alone: Compose would ask the thread that needs it first where the file is, and not every thread knows. Then it silently takes other letters until the app ends.
    androidx.compose.ui.text.platform.Font(name, { checkNotNull(com.transformer.anyformat.R::class.java.classLoader.getResourceAsStream(name)) { "$name is missing" }.use { it.readBytes() } }, weight, style, variationSettings)
/** A font that somebody opened. */
fun FontFamily(face: android.graphics.Typeface): FontFamily = face.forCompose
fun createFontFamilyResolver(context: android.content.Context): FontFamily.Resolver = createFontFamilyResolver()
