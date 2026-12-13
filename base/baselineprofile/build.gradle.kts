// Generates app/src/main/baseline-prof.txt from real use of the app: start-up, Home and the
// player. Included only with -Pbaselineprofile (see settings.gradle.kts), because it needs a
// connected phone or emulator. Copy the profile it writes over app/src/main/baseline-prof.txt.
plugins {
    id("com.android.test")
}

android {
    namespace = "app.myspoti.baselineprofile"
    compileSdk = 37
    // Mirrors :app's benchmark applicationId (including a side-by-side -PoverDev build).
    val version = providers.gradleProperty("appVersionName").orNull
    val target = "app.spotless.music" +
        (if (version == null || version.contains("-beta")) ".beta" else "") +
        (if (providers.gradleProperty("overDev").isPresent) ".dev" else "")
    defaultConfig {
        testInstrumentationRunnerArguments["spotlessProfileTarget"] = target
        minSdk = 29
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    targetProjectPath = ":app"
    buildTypes {
        create("benchmark") {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }
    experimentalProperties["android.experimental.self-instrumenting"] = true
}

dependencies {
    implementation("androidx.test.ext:junit:1.2.1")
    implementation("androidx.test.uiautomator:uiautomator:2.3.0")
    implementation("androidx.benchmark:benchmark-macro-junit4:1.4.1")
}

androidComponents {
    beforeVariants(selector().all()) { it.enable = it.buildType == "benchmark" }
}
