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
    compilerOptions { freeCompilerArgs.addAll("-Xcontext-parameters", "-opt-in=androidx.compose.ui.ExperimentalComposeUiApi") }
}
val shared = tasks.register("shareCode") {
    val words = file("words.txt")
    val out = layout.buildDirectory.dir("shared")
    val samples = phone.resolve("../../test/kotlin/com/transformer/anyformat/MusicSamples.kt").normalize()
    val from = phone; val without = phoneOnly.toSet()
    inputs.dir(from).withPathSensitivity(PathSensitivity.RELATIVE); inputs.files(words, "phone-only.txt", samples); outputs.dir(out)
    doLast {
        val pairs = words.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.substringBefore(" => ") to it.substringAfter(" => ") }
        val found = HashSet<String>()
        val home = out.get().asFile
        val made = HashSet<File>()
        // The songs that don't exist are there for the walk through the app, see pc/Walk.kt.
        (from.walk().filter { it.extension == "kt" } + samples).forEach { file ->
            val path = if (file == samples) "com/transformer/anyformat/${file.name}" else file.relativeTo(from).invariantSeparatorsPath
            if (path in without || path.removePrefix("com/transformer/anyformat/") in without) return@forEach
            var text = file.readText()
            for ((old, new) in pairs) if (old in text) { found += old; text = text.replace(old, new) }
            val target = File(home, path)
            // Untouched files keep their date, so that the compiler leaves them alone.
            if (!target.isFile || target.readText() != text) { target.parentFile.mkdirs(); target.writeText(text) }
            made += target
        }
        home.walk().filter { it.isFile && it !in made }.toList().forEach { it.delete() }
        (pairs.map { it.first } - found).let { if (it.isNotEmpty()) throw GradleException("words.txt: nobody says this any more: " + it.joinToString(" | ")) }
        without.filter { !File(from, "com/transformer/anyformat/$it").isFile && !File(from, it).isFile }.let { if (it.isNotEmpty()) throw GradleException("phone-only.txt: these don't exist: $it") }
    }
}
val res = file("../TransformerAndroid/app/src/main")
sourceSets.main { kotlin.srcDirs(shared, "src/main/kotlin", "src/shim/kotlin") }
tasks.processResources {
    from(File(res, "res/font")) { into("font") }
    from(File(res, "assets")) { into("assets") }
}
dependencies {
    implementation(compose.desktop.currentOs)
    implementation("org.jetbrains.compose.material3:material3:1.13.0")
    implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.11.0")
    implementation("org.apache.pdfbox:pdfbox:2.0.37")
    implementation("de.rototor.pdfbox:graphics2d:0.47")
    implementation("com.ibm.icu:icu4j:79.1")
    implementation("org.xerial:sqlite-jdbc:3.55.0.0")
    testImplementation(kotlin("test-junit5"))
    // Reads and writes what cameras put into photos. It's made for Android, but asks nothing of it.
    val camera by configurations.creating
    camera("androidx.exifinterface:exifinterface:1.4.2@aar")
    implementation(files(tasks.register<Copy>("unpackCamera") { from(provider { zipTree(camera.singleFile) }) { include("classes.jar") }; into(layout.buildDirectory.dir("camera")) }.map { layout.buildDirectory.file("camera/classes.jar") }))
}
tasks.test { maxHeapSize = "2g" }

version = "1.0." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
apply(from = "packaging/packaging.gradle.kts")
compose.desktop.application {
    mainClass = "com.transformer.anyformat.MainKt"
    // The flags for Java are in a file of their own, see packaging/java.txt.
    jvmArgs(*file("packaging/java.txt").readLines().filter { it.startsWith("-") }.toTypedArray())
    nativeDistributions {
        packageName = "Transformer"; packageVersion = version.toString(); vendor = "Transformer"; description = "Transformer"
        modules("java.naming", "java.sql", "java.net.http", "jdk.unsupported", "jdk.crypto.ec", "jdk.charsets", "jdk.accessibility", "jdk.zipfs", "jdk.management")
        appResourcesRootDir = layout.buildDirectory.dir("app")
        windows { iconFile = file("packaging/icon.ico"); console = false }
    }
    buildTypes.release {
        proguard { isEnabled = false }
        aot { mode = org.jetbrains.compose.desktop.application.dsl.AotMode.AppCdsPrebuild }
    }
}
