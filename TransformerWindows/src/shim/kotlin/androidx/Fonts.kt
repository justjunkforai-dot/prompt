package androidx.compose.ui.text.font
/** A file with letters that comes with the app. */
fun Font(name: String, weight: FontWeight = FontWeight.Normal, style: FontStyle = FontStyle.Normal, variationSettings: FontVariation.Settings = FontVariation.Settings(weight, style)): Font =
    androidx.compose.ui.text.platform.Font(name, weight, style, variationSettings)
/** A font that somebody opened. */
fun FontFamily(face: android.graphics.Typeface): FontFamily = face.forCompose
fun createFontFamilyResolver(context: android.content.Context): FontFamily.Resolver = createFontFamilyResolver()
