// Walks through the finished app on a phone or an emulator, like a person: scripts/walk.sh
plugins { id("com.android.test") }

android {
    namespace = "com.transformer.walk"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        minSdk = 28
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes { create("walk") { isDebuggable = true; signingConfig = signingConfigs["debug"]; matchingFallbacks += "release" } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    targetProjectPath = ":app"
    // In a process of its own, so that it survives when the app is stopped.
    experimentalProperties["android.experimental.self-instrumenting"] = true
}
androidComponents { beforeVariants(selector().all()) { it.enable = it.buildType == "walk" } }

dependencies {
    implementation("androidx.test.uiautomator:uiautomator:2.4.1")
    implementation("androidx.test:runner:1.7.0")
    implementation("androidx.test.ext:junit:1.3.0")
}
