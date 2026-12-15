pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io") {
            content { includeGroupByRegex("com\\.github\\..*") }
        }
    }
}

rootProject.name = "Myspoti"
include(":app")
include(":engine")
include(":engine-desktop")
// Keep the legacy Linux prototype separate from any new Windows app.
if (!System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) include(":desktop")
include(":catalog")
include(":pass")
include(":api")
include(":handoff")
include(":automix")
include(":extensions")
include(":extensions-cli")
include(":api-spotify")
include(":host-cdp")
include(":host-android")

// Developer-only measurement tooling; ordinary builds do not configure this module.
if (providers.gradleProperty("sonnetMacrobenchmark").isPresent) include(":macrobenchmark")
// The baseline profile generator needs a phone or emulator, so it is only part of the build
// when asked for: ./gradlew -Pbaselineprofile :baselineprofile:connectedBenchmarkAndroidTest
if (providers.gradleProperty("baselineprofile").isPresent) include(":baselineprofile")
