pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "PrivateAIChat"

// :core is plain Kotlin (no Android). It holds the honesty gate, memory rules,
// search logic and the chat state machine, so it can be unit tested on any JVM.
include(":core")

// The Android app. Set -PcoreOnly=true to skip it and run only the logic tests
// (useful on machines without the Android SDK, e.g. CI or a plain JDK).
if (providers.gradleProperty("coreOnly").orNull == "true") {
    rootProject.buildFileName = "build-core-only.gradle.kts"
} else {
    include(":app")
}
