import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.chaquo.python")
}

// The key that says a new version really comes from the same place, so that it installs over the old one. It isn't in here, because everybody can read this.
// Without it the app gets the usual key for trying things out.
val signing = Properties().apply { rootProject.file("signing.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }

android {
    namespace = "com.transformer.anyformat"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "com.transformer.anyformat"
        minSdk = 28
        targetSdk = 36
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.0"
        // -Pabi=x86_64 or -Pabi=arm64-v8a makes an app for one kind of processor only.
        ndk { abiFilters += (findProperty("abi") as String?)?.split(",") ?: listOf("arm64-v8a", "x86_64") }
    }
    signingConfigs {
        if (!signing.isEmpty) create("own") {
            storeFile = rootProject.file("own.keystore")
            storePassword = signing.getProperty("password")
            keyAlias = "transformer"
            keyPassword = signing.getProperty("password")
        }
    }
    buildTypes {
        // Everything that runs on a phone is in the app that gets installed, but not the samples for trying it out.
        all { buildConfigField("boolean", "SAMPLES", "false") }
        debug { buildConfigField("boolean", "SAMPLES", "true") }
        release {
            signingConfig = signingConfigs.findByName("own") ?: signingConfigs["debug"]
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // The same as the installed app, with samples: what :walk walks through.
        create("walk") {
            initWith(getByName("release"))
            matchingFallbacks += "release"
            signingConfig = signingConfigs["debug"]
            buildConfigField("boolean", "SAMPLES", "true")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    packaging {
        resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/DEPENDENCIES", "org/bouncycastle/pqc/**", "org/bouncycastle/x509/**")
        // Python looks for its own libraries as files.
        jniLibs.useLegacyPackaging = false
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // The engines, built for this computer: scripts/build-native.sh linux
            it.systemProperty("java.library.path", rootProject.file("build/linux").path)
            // Without this, Java can't write file names like “日本.txt” on some machines.
            it.environment("LC_ALL", "C.UTF-8")
            it.systemProperty("fixtures", rootProject.file("../Transformer/Tests/Fixtures").path)
            it.testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL; showStandardStreams = true; events("failed", "skipped") }
            // Java loads a library only once, so tests with and without a phone share the engines.
            it.systemProperty("org.robolectric.packagesToNotAcquire", "com.transformer.anyformat.core.Native,com.transformer.anyformat.core.MediaInfo")
            it.systemProperty("robolectric.graphicsMode", "NATIVE")
            it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            it.systemProperty("shots", rootProject.file("build/shots").path)
            System.getenv("SWEEP")?.let { on -> it.systemProperty("sweep", on) }
            it.systemProperty("documents", rootProject.file("build/test-files").path)
            // Another copy of Maven Central, for machines that can't reach the original.
            System.getenv("MAVEN_MIRROR")?.let { mirror -> it.systemProperty("robolectric.dependency.repo.url", mirror) }
            it.jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED", "-Xss8m")
            it.maxHeapSize = "2g"
            // Pictures live outside of Java's own memory, and pile up until the computer has none left.
            it.setForkEvery(6)
        }
    }
    // Only what older Androids don't have: that doesn't show before somebody with an older phone comes along.
    lint { checkReleaseBuilds = false; checkOnly += "NewApi" }
}

chaquopy {
    defaultConfig {
        version = "3.13"
    }
    // Made by scripts/prepare-python.sh: the same downloader as on the iPhone, and what it needs.
    sourceSets.getByName("main") { srcDir("../build/python") }
}

kotlin { compilerOptions { freeCompilerArgs.addAll("-Xreturn-value-checker=disable", "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi,androidx.compose.material3.ExperimentalMaterial3Api,androidx.compose.animation.ExperimentalSharedTransitionApi,androidx.compose.foundation.layout.ExperimentalLayoutApi,androidx.compose.ui.text.ExperimentalTextApi") } }

composeCompiler { stabilityConfigurationFiles.add(rootProject.layout.projectDirectory.file("stable.txt")) }

dependencies {
    val bom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(bom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-process:2.11.1")
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-exoplayer-hls:1.11.2")
    implementation("androidx.media3:media3-exoplayer-dash:1.11.2")
    implementation("androidx.media3:media3-datasource:1.11.2")
    implementation("androidx.media3:media3-session:1.11.2")
    implementation("androidx.work:work-runtime:2.12.0")
    implementation("androidx.webkit:webkit:1.18.0")
    implementation("androidx.javascriptengine:javascriptengine:1.1.1")
    implementation("androidx.concurrent:concurrent-futures-ktx:1.3.0")
    implementation("androidx.palette:palette:1.1.0")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    // Only the door to the scanner; the scanner itself is part of Google's services on the phone.
    implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation(bom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
}

// The packages in build/python only change when prepare-python.sh is run. The downloader itself changes all the time, and the app once had an old one in it.
val newestDownloader = tasks.register<Copy>("newestDownloader") {
    from(rootDir.resolve("../Transformer/Downloader")) { include("*.py") }
    into(rootDir.resolve("build/python"))
}
tasks.matching { it.name.endsWith("PythonSources") }.configureEach { dependsOn(newestDownloader) }
