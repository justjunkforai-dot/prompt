plugins {
    kotlin("jvm") version "2.5.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.5.0"
    id("org.jetbrains.compose") version "1.13.0"
}

// Most of the app is the same as on Android and lives there. What's in src/main takes the place of the files that only make sense on a phone,
// and src/shim answers for the few parts of Android that the rest asks for by name.
val phone = file("../TransformerAndroid/app/src/main/kotlin")
val phoneOnly = file("phone-only.txt").readLines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }

kotlin {
    jvmToolchain(21)
    compilerOptions { freeCompilerArgs.addAll("-Xcontext-parameters") }
}
sourceSets.main {
    kotlin.srcDirs(phone, "src/main/kotlin", "src/shim/kotlin")
    kotlin.exclude { it.file.startsWith(phone) && it.path.removePrefix("com/transformer/anyformat/") in phoneOnly }
}
dependencies {
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.material3:material3:1.13.0")
    implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    implementation("org.apache.pdfbox:pdfbox:2.0.37")
}
compose.desktop.application { mainClass = "com.transformer.anyformat.MainKt" }
