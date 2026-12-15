// Legacy Linux desktop prototype: a Compose Desktop window on the
// neutral `:api`, with the account's Web Player driven in the user's own Chrome or Chromium over
// the DevTools protocol (`:host-cdp`), as the integration tests do. No Android code.
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":api"))
    // The same handoff protocol the phone publishes, and its mDNS discovery.
    implementation(project(":handoff"))
    implementation(project(":host-cdp"))
    // The native engine and its desktop player page (the account's audio).
    implementation(project(":engine-desktop"))
    // The extensions' sandbox, the same as on the phone.
    implementation(project(":extensions"))
    // Another device's setup by its QR code, on the same Wi-Fi.
    implementation(project(":pass"))
    // Lyrics from open sources, with no music account.
    implementation(project(":catalog"))
    implementation("com.google.zxing:core:3.5.3")
    implementation(libs.serialization.json)
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.swing)
    implementation(libs.okhttp)

    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.launcher)
}

// The phone's texts in its twelve languages (Strings.kt reads the ones the window shares with
// the phone) and the Immersive look's typeface, Inter, taken from the Android app's resources.
val phoneResources = tasks.register<Sync>("phoneResources") {
    from("../app/src/main/res") { include(listOf("myspoti_strings", "immersive_shell_strings", "spotify_strings", "immersive_player_strings").flatMap { listOf("values/$it.xml", "values-*/$it.xml") }); into("strings") }
    from("../app/src/main/res/font/inter.ttf") { into("fonts") }
    into(layout.buildDirectory.dir("generated/phone-resources"))
}
sourceSets["main"].resources.srcDir(phoneResources)

tasks.test {
    useJUnitPlatform()
    // DesktopScreenshotTest: English texts (or -PscreenshotLang=fr), and the app's data folder in the build, not the user's.
    jvmArgs("-Duser.language=en", "-Duser.country=US", "-Djava.awt.headless=true")
    systemProperty("myspoti.lang", (findProperty("screenshotLang") as String?) ?: "en")
    environment("XDG_DATA_HOME", layout.buildDirectory.dir("test-data").get().asFile.absolutePath)
}

compose.desktop {
    application {
        mainClass = "app.myspoti.desktop.MainKt"
        // The window draws without pauses: ZGC collects beside the app (pauses under a millisecond),
        // and the JIT compiles fully. The small heap with the serial collector and C1 alone stopped
        // the window for ~90 ms at each full collection (4 in under 3 minutes, a 16 MB young
        // generation collected every few seconds): frames dropped while scrolling and animating
        // (measured with jstat on Linux, 17 Nov. 2026). The soft cap keeps the heap small at rest.
        // Our Java 17 runtime supports ZGC. Newer runtimes use its generational mode by default.
        jvmArgs += listOf("-Xms128m", "-Xmx1g", "-XX:SoftMaxHeapSize=384m", "-XX:+UseZGC", "-Xss512k")
        nativeDistributions {
            targetFormats(TargetFormat.Deb, TargetFormat.AppImage)
            packageName = "myspoti"
            // The phone's version without its pre-release part (packages want x.y.z): -PappVersionName=2.4.0-beta.3 → 2.4.0.
            packageVersion = (findProperty("appVersionName") as String?)?.substringBefore('-')?.takeIf { it.matches(Regex("\\d+\\.\\d+\\.\\d+")) } ?: "2.4.0"
            description = "Music player (Myspoti)"
            vendor = "Myspoti"
            copyright = "GPL-3.0, from Myspoti"
            licenseFile.set(rootProject.file("../LICENSE"))
            // Only what the app loads: the whole JDK is four times the size.
            // java.xml: the open lyrics' TTML; jdk.crypto.ec: the QR code transfer's key exchange.
            modules("java.base", "java.desktop", "java.logging", "java.naming", "java.net.http", "java.xml", "jdk.crypto.ec", "jdk.httpserver", "jdk.unsupported")
            linux {
                menuGroup = "AudioVideo"; appCategory = "Audio"
                iconFile.set(project.file("icons/myspoti.png"))
                debMaintainer = "Myspoti <noreply@myspoti.invalid>"
                shortcut = true
            }
        }
    }
}
