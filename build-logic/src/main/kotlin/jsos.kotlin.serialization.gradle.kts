import org.gradle.api.artifacts.VersionCatalogsExtension

// kotlinx.serialization for wire models. JSON only; no reflection-based codecs.
plugins {
    id("org.jetbrains.kotlin.plugin.serialization")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

dependencies {
    "implementation"(libs.findLibrary("kotlinx-serialization-json").get())
}
