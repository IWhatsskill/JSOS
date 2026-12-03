import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.artifacts.VersionCatalogsExtension

// Jetpack Compose for an Android module. Material variants (phone material3,
// Wear material3) are added by the module itself; this only wires the compiler,
// the BOM and the UI core.
plugins {
    id("org.jetbrains.kotlin.plugin.compose")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

extensions.findByType<ApplicationExtension>()?.buildFeatures?.compose = true
extensions.findByType<LibraryExtension>()?.buildFeatures?.compose = true

dependencies {
    "implementation"(platform(libs.findLibrary("androidx-compose-bom").get()))
    "implementation"(libs.findLibrary("androidx-compose-ui").get())
    "implementation"(libs.findLibrary("androidx-compose-ui-tooling-preview").get())
    "debugImplementation"(libs.findLibrary("androidx-compose-ui-tooling").get())
}
