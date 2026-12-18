import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val keystorePropertiesFile = rootProject.file("keystore/keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

// -PautomixLab: a test app with its own data, installed alongside every regular/dev build.
val automixLab = findProperty("automixLab") != null


/** The ABIs a release has an APK for, and how they are named in it (UpdateChecker reads the same names). */
val RELEASE_ABIS = listOf("arm64-v8a", "armeabi-v7a")
val ABI_NAMES = mapOf("arm64-v8a" to "ARMv8", "armeabi-v7a" to "ARMv7")

// How much of the app each language translates (percent of the English strings and plurals),
// worked out from res/ at build time so it can never be out of date. A regional folder
// (fr-rCA) also reads its parent's strings, as Android does; zh-rTW and zh-rHK do not fall
// back to values-zh (Simplified), so they only count their own. The Immersive language
// picker shows the figure for every language below 90 %.
fun translationCoverage(res: File): String {
    val entry = Regex("""<(string|plurals)\s+name="([^"]+)"([^>]*)>""")
    fun keys(dir: File): Set<String> = dir.listFiles { f -> f.extension == "xml" }.orEmpty().flatMap { f ->
        entry.findAll(f.readText()).filter { "translatable=\"false\"" !in it.groupValues[3] }.map { it.groupValues[2] }.toList()
    }.toSet()
    val english = keys(File(res, "values"))
    if (english.isEmpty()) return ""
    val folders = res.listFiles { f -> f.isDirectory && f.name.startsWith("values-") }.orEmpty()
        .associate { it.name.removePrefix("values-") to keys(it) }.filterValues { it.isNotEmpty() }
    return folders.keys.sorted().joinToString(";") { q ->
        val parent = q.substringBefore("-r").takeIf { it != q && !q.startsWith("zh-") }
        val own = folders.getValue(q) + (parent?.let { if (it == "en") english else folders[it] }.orEmpty())
        val tag = q.replace("-r", "-").let { if (it == "iw") "he" else if (it == "in") "id" else it }
        val present = if (tag.substringBefore('-') == "en") english.size else own.count { it in english }
        "$tag=${present * 100 / english.size}"
    }
}

// Bundle just the exact installed version, not the latest/upcoming release. A development
// build without its own section has no What's new row. Gradle tracks the changelog as input.
fun installedReleaseNotes(changelog: String, version: String): String = changelog.lineSequence()
    .dropWhile { it.trimEnd() != "## $version" }.drop(1)
    .takeWhile { !it.startsWith("## ") }
    .joinToString("\n").trim()

// Compact stable catalog bundled for the installed What's new screen, including offline.
fun bundledReleaseHistory(changelog: String, version: String): String {
    val stable = Regex("[0-9]{1,5}\\.[0-9]{1,5}\\.[0-9]{1,5}")
    if (!stable.matches(version)) return ""
    val sections = changelog.split(Regex("(?m)(?=^## )"))
    return sections.dropWhile { !it.startsWith("## $version\n") }.mapNotNull { section ->
        val header = section.substringBefore('\n').removePrefix("## ")
        val notes = section.substringAfter('\n', "").trim()
        if (stable.matches(header) && notes.isNotEmpty() && notes.length <= 1800) "## $header\n$notes" else null
    }.take(16).joinToString("\n")
}

// BuildConfig fields are Java source literals, not arbitrary Markdown.
fun String.asJavaLiteral() = "\"" + replace("\\", "\\\\").replace("\"", "\\\"")
    .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t") + "\""

// Keep the offline reader in sync with the licences distributed alongside this version.
// Only these public notices, never the entire repository, belong in the APK.
abstract class BundleOpenSourceNotices : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val documents: ConfigurableFileCollection
    @get:OutputDirectory abstract val outputDirectory: DirectoryProperty
    @get:javax.inject.Inject abstract val files: FileSystemOperations

    @TaskAction fun copyDocuments() {
        files.sync {
            into(outputDirectory)
            from(documents) { into("open-source") }
        }
    }
}

androidComponents.onVariants { variant ->
    val task = tasks.register<BundleOpenSourceNotices>("bundle${variant.name.replaceFirstChar { it.uppercase() }}Notices") {
        documents.from(rootProject.file("../LICENSE"), rootProject.file("../THIRD_PARTY_NOTICES.md"),
            rootProject.fileTree("licenses") { include("*.txt") })
    }
    variant.sources.assets?.addGeneratedSourceDirectory(task, BundleOpenSourceNotices::outputDirectory)
}

android {
    // Android Lint over the app, against the findings already known (lint-baseline.xml): a new
    // finding fails the build. CI runs it (android.yml, job lint).
    lint {
        baseline = file("lint-baseline.xml")
        abortOnError = true
        checkReleaseBuilds = false
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            // The screenshot tests compare each capture with its reference under src/test/screenshots,
            // and a difference fails the test. With no references there yet (or -PrecordScreenshots,
            // after a change meant to alter a screen) they record instead: Roborazzi's verify fails
            // a capture whose reference is missing. CI's baselines job records and commits them.
            val recordScreenshots = project.findProperty("recordScreenshots") != null ||
                file("src/test/screenshots").listFiles { f -> f.extension == "png" }.isNullOrEmpty()
            all {
                // A failing test prints its whole message (a contrast audit lists each text under
                // 4.5:1), since the reports on the CI runner can't always be fetched.
                it.testLogging {
                    events(org.gradle.api.tasks.testing.logging.TestLogEvent.FAILED)
                    exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
                    showStackTraces = false
                }
                if (recordScreenshots) it.systemProperty("roborazzi.test.record", "true")
                else it.systemProperty("roborazzi.test.verify", "true")
                providers.gradleProperty("spotlessCuratedScreenshots").orNull?.let { destination ->
                    it.systemProperty("spotless.curated.screenshots", destination)
                }
            }
        }
    }
    namespace = "app.myspoti.engine"
    compileSdk = 37

    // Spotless 14 starts a separate Android install. Keep protocol and source namespaces compatible.
    // Local builds (no version given) are on the beta side, like the phone test builds.
    val version = (findProperty("appVersionName") as String?) ?: "16.0.1-beta.1"
    // "-beta" as in UpdateChecker.isBeta, one predicate for the app id, the label and the log stripping.
    val beta = findProperty("appVersionName") == null || version.contains("-beta")
    // Prototype must not accidentally appear in the stable channel while visual QA is pending.
    val marketplacePreview = providers.gradleProperty("spotlessMarketplacePreview").orNull == "true"
    require(beta || !marketplacePreview) { "Marketplace preview is available only in isolated beta builds" }
    val releasePackage = if (beta) "app.spotless.music.beta" else "app.spotless.music"
    defaultConfig {
        buildConfigField("boolean", "SPOTLESS_MARKETPLACE_PREVIEW", "$marketplacePreview")
        // Attested providers see the new real application ID; no attempt to impersonate the old ID.
        applicationId = if (automixLab) "app.myspoti.automixlab" else releasePackage
        buildConfigField("String", "UPDATE_PACKAGE", "\"$releasePackage\"")
        manifestPlaceholders["appLabel"] = if (automixLab) "Spotless Mix Lab" else if (beta) "Spotless Beta" else "Spotless"
        // The adb command line (com.music.spotui.cli): betas and debug builds only.
        manifestPlaceholders["cliEnabled"] = beta.toString()
        minSdk = 29
        targetSdk = 36
        // CI release builds pass the tag's version (-PappVersionName / -PappVersionCode).
        versionCode = (findProperty("appVersionCode") as String?)?.toIntOrNull() ?: 16001
        versionName = version
        // GitHub "owner/repo" whose releases the app checks for updates. CI sets it to the
        // repository it builds; -PupdateRepo / MYSPOTI_UPDATE_REPO still override it.
        buildConfigField("String", "UPDATE_REPO", "\"${(findProperty("updateRepo") as String?) ?: System.getenv("MYSPOTI_UPDATE_REPO") ?: "SuvenSeo/spotless"}\"")
        val changelog = providers.fileContents(rootProject.layout.projectDirectory.file("../CHANGELOG.md")).asText.get()
        buildConfigField("String", "INSTALLED_RELEASE_NOTES", installedReleaseNotes(changelog, version).asJavaLiteral())
        buildConfigField("String", "INSTALLED_RELEASE_HISTORY", bundledReleaseHistory(changelog, version).asJavaLiteral())
        buildConfigField("String", "TRANSLATION_COVERAGE", "\"${translationCoverage(file("src/main/res"))}\"")
        // -Pabis=arm64-v8a: one APK for one phone (the test builds). Without it, the ABI splits below.
        (findProperty("abis") as String?)?.let { ndk { abiFilters += it.split(",") } }
        // On-device tests (codecs): ./gradlew connectedDebugAndroidTest
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Release key from the CI secrets (env), else keystore/keystore.properties.
    val envStore = System.getenv("MYSPOTI_KEYSTORE")
    val hasReleaseKey = envStore != null || keystorePropertiesFile.exists()
    // A stable release (a version without "-beta", given by CI) is never signed with the debug key:
    // without the release key the build stops. Local builds (no version) and -PoverDev are not stable releases.
    val stableRelease = !beta && findProperty("overDev") == null
    if (stableRelease && !hasReleaseKey && gradle.startParameter.taskNames.any { Regex("(assemble|bundle|package|install)Release").containsMatchIn(it) })
        throw GradleException("A stable release needs the release key: set MYSPOTI_KEYSTORE (CI) or add keystore/keystore.properties.")
    signingConfigs {
        create("release") {
            if (envStore != null) {
                storeFile = file(envStore)
                storePassword = System.getenv("MYSPOTI_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("MYSPOTI_KEY_ALIAS")
                keyPassword = System.getenv("MYSPOTI_KEY_PASSWORD")
            } else if (keystorePropertiesFile.exists()) {
                storeFile = rootProject.file("keystore/${keystoreProperties.getProperty("storeFile")}")
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // Installs next to the release apps (own data, own sign-in).
            if (!automixLab) applicationIdSuffix = ".dev"
            manifestPlaceholders["appLabel"] = if (automixLab) "Spotless Mix Lab" else "Spotless dev"
            manifestPlaceholders["cliEnabled"] = "true"
        }
        release {
            // Real key when provided (CI releases); otherwise the debug key, so a local
            // release build installs over the debug one while testing.
            signingConfig = signingConfigs.getByName(if (hasReleaseKey) "release" else "debug")
            // -PoverDev: the optimised build under the dev app's id, to measure the speed of a
            // beta on the test phone without replacing the signed beta installed there.
            if (findProperty("overDev") != null && !automixLab) {
                applicationIdSuffix = ".dev"
                manifestPlaceholders["appLabel"] = "Spotless dev"
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // Betas are release builds too, but their log reports read Log.v/d/i.
            if (!beta) proguardFiles("proguard-strip-logs.pro")
        }
        // -Pbaselineprofile: a release build signed with the debug key and not obfuscated, which
        // the :baselineprofile generator drives on a phone or emulator. See AGENTS.md.
        if (findProperty("baselineprofile") != null) create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            isDebuggable = false
            proguardFiles("benchmark-rules.pro")
        }
    }
    // One build, every APK a release carries (named by collectApks below): one per ABI, and the
    // universal one (both ABIs). x86 is left out: no phone or TV Myspoti targets runs it.
    splits {
        abi {
            isEnable = findProperty("abis") == null
            reset()
            include(*RELEASE_ABIS.toTypedArray())
            isUniversalApk = true
        }
    }
    packaging { jniLibs { excludes += listOf("lib/x86/**", "lib/x86_64/**") } }
    // The Play Console's SDK-insight metadata is dead weight in an APK installed by sideload or by the
    // in-app updater (it is read from the bundle, not the APK): left out of the dex.
    dependenciesInfo { includeInApk = false }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// -PcomposeReports: Compose compiler stability and metrics reports in build/compose_reports.
composeCompiler {
    if (findProperty("composeReports") != null) {
        reportsDestination = layout.buildDirectory.dir("compose_reports")
        metricsDestination = layout.buildDirectory.dir("compose_reports")
    }
}

dependencies {
    implementation(project(":host-android"))
    // Pure Java; no new native libraries. The updater streams with an explicit memory cap.
    implementation("org.tukaani:xz:1.12")
    // Phone ↔ desktop handoff: the resume point, its JSON form and the pairing rules.
    implementation(project(":handoff"))
    // AutoMix: song analysis and transition planning (pure Kotlin), Beat This on ONNX Runtime.
    implementation(project(":automix"))
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.23.2")
    // Third-party extensions: the sandbox (Rhino), manifests, packages and catalogues.
    implementation(project(":extensions"))
    // The queue's drag and drop (Apache-2.0): the row carried stays in the list, auto-scroll at the edges.
    implementation("sh.calvin.reorderable:reorderable:3.1.0")
    // Jam: scan the invite QR code (Google code scanner, no camera permission).
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    // Myspoti TV: the support links as QR codes (Apache-2.0), the encoder alone.
    implementation("com.google.zxing:core:3.5.3")
    testImplementation("junit:junit:4.13.2")
    // The real org.json in unit tests (android.jar only has stubs).
    testImplementation("org.json:json:20240303")
    // A real XML pull parser in unit tests (the TTML lyrics parser; the tests skip themselves without it).
    testImplementation("net.sf.kxml:kxml2:2.3.0")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.media)
    implementation(libs.androidx.metrics)


    // Jetpack Compose
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.material)
    implementation(libs.compose.material3)
    implementation(libs.compose.foundation)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    debugImplementation(libs.compose.ui.tooling)

    // Native UI (ported from Spotui, GPL-3.0)
    implementation("androidx.navigation:navigation-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("com.github.bumptech.glide:compose:1.0.0-beta01")
    implementation("androidx.palette:palette-ktx:1.0.0")
    // Frosted (blurred) bars of the Immersive look. Apache-2.0.
    implementation("dev.chrisbanes.haze:haze:1.3.1")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation(libs.serialization.json)
    // Looping Spotify Canvas video on the now-playing screen
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-exoplayer-dash:1.8.0")
    // Live Radio: an HLS station (the directory's `hls` flag, and any playlist address ExoPlayer
    // infers one from) needs this module to build its MediaSource — without it, prepare() throws.
    implementation("androidx.media3:media3-exoplayer-hls:1.8.0")
    // Installs the Baseline Profiles shipped by Compose & co. on sideloaded builds
    // (faster start, less jank; Play does this itself for store installs).
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    // YouTube music videos (search + streams), as in Spotui / NewPipe.
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.26.5")
    implementation(libs.okhttp)
    implementation("androidx.media3:media3-ui:1.8.0")
    implementation("androidx.media3:media3-datasource:1.8.0")
    implementation("androidx.media3:media3-database:1.8.0")

    // Screenshots of the TV screens on the computer (TvScreenshotTest): Robolectric draws them, Roborazzi saves them.
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.40.1")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.40.1")
    testImplementation(platform(libs.compose.bom))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")





}
/**
 * `./gradlew :app:collectApks` after assembleRelease: the APKs under clear names in
 * build/release-apks/: Spotless-14.0.0-ARMv8.apk (64-bit phones, almost all of them),
 * Spotless-14.0.0-ARMv7.apk (32-bit), Spotless-14.0.0-universal.apk (both) and Spotless-14.0.0-TV.apk
 * (Android TV: the universal APK, since many TVs run 32-bit apps on a 64-bit chip). Betas are
 * Spotless-Beta-..., the optimised dev builds Spotless-dev-...
 */
tasks.register("collectApks") {
    mustRunAfter("assembleRelease")
    val version = (findProperty("appVersionName") as String?) ?: "16.0.1-beta.1"
    val beta = findProperty("appVersionName") == null || version.contains("-beta")
    val app = when { findProperty("overDev") != null -> "Spotless-dev"; beta -> "Spotless-Beta"; else -> "Spotless" }
    // Copies: the configuration cache cannot keep a reference to the script's own values.
    val abis = RELEASE_ABIS.toList()
    val abiNames = ABI_NAMES.toMap()
    val from = layout.buildDirectory.dir("outputs/apk/release")
    val into = layout.buildDirectory.dir("release-apks")
    doLast {
        val src = from.get().asFile
        val dst = into.get().asFile.apply { deleteRecursively(); mkdirs() }
        fun copy(name: String, to: String) {
            val f = src.resolve(name)
            if (!f.exists()) throw GradleException("$name missing: run assembleRelease without -Pabis first")
            f.copyTo(dst.resolve(to), overwrite = true)
        }
        abis.forEach { abi ->
            copy("app-$abi-release.apk", "$app-$version-${abiNames.getValue(abi)}.apk")
        }
        copy("app-universal-release.apk", "$app-$version-universal.apk")
        copy("app-universal-release.apk", "$app-$version-TV.apk")
        dst.listFiles()?.sorted()?.forEach { println("${it.name}  ${it.length() / 1024 / 1024} MB") }
    }
}
