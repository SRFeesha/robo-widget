// Top-level build file. AGP 9.5.3 carries built-in Kotlin (KGP 2.2.10), so the
// Kotlin Android plugin is intentionally not applied; the Compose compiler and
// kotlinx-serialization plugins below must match the built-in Kotlin version.
plugins {
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.2.10" apply false
}
