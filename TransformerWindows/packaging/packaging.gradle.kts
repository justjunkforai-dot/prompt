// What the build of the app for Windows needs besides Compose's own settings: apply(from = "packaging/packaging.gradle.kts")

// Everything native lands in one folder next to the app. Java looks for its libraries there, and the app for its helpers.
val gather = tasks.register<Sync>("gather") {
    description = "Puts the engines, the shell library, the browser window and Python where the packaged app expects them."
    into(layout.buildDirectory.dir("app/windows"))
    from(layout.buildDirectory.dir("native/windows")) { include("*.dll", "*.exe") }
    from(layout.buildDirectory.dir("web")) { include("**/*.exe", "**/*.dll", "*LICENSE*") }
    from(layout.buildDirectory.dir("python/windows")) { into("python") }
    from("packaging/icon.ico", "packaging/icon.png")
}
tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(gather) }

dependencies {
    "testImplementation"("org.junit.jupiter:junit-jupiter:5.14.1")
    "testRuntimeOnly"("org.junit.platform:junit-platform-launcher:1.14.1")
}
val onWindows = System.getProperty("os.name").startsWith("Windows")
tasks.withType<Test>().configureEach {
    // What only a real Windows can answer has the tag "windows"; what needs somebody to look at the screen has "screen".
    useJUnitPlatform { if (!onWindows) excludeTags("windows", "screen") }
    systemProperty("java.library.path", layout.buildDirectory.dir(if (onWindows) "native/windows" else "native/linux").get().asFile.path)
    systemProperty("shots", layout.buildDirectory.dir("shots").get().asFile.path)
    environment("LC_ALL", "C.UTF-8")
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL; showStandardStreams = true; events("failed", "skipped") }
}
