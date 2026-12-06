// Root build used with -PcoreOnly=true: no Android Gradle Plugin needed.
plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
