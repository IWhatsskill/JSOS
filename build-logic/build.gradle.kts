// Convention plugins for JSOS-V2. Every module applies one or more `jsos.*`
// plugins from src/main/kotlin instead of repeating Android/Kotlin configuration.
plugins {
    `kotlin-dsl`
}

dependencies {
    implementation(libs.android.gradlePlugin)
    implementation(libs.kotlin.gradlePlugin)
    implementation(libs.kotlin.compose.gradlePlugin)
    implementation(libs.kotlin.serialization.gradlePlugin)
    implementation(libs.roborazzi.gradlePlugin)
    implementation(libs.ktlint.gradlePlugin)
}
