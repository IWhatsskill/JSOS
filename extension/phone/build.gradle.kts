plugins {
    id("jsos.android.library")
    id("jsos.android.compose")
}

// The one place a private overlay attaches to JSOS Core (docs/decisions/0004-private-overlay.md).
android {
    namespace = "com.jsos.extension.phone"
}

dependencies {
    api(project(":core:openclaw"))
    api(project(":core:protocol"))
    api(project(":core:hud-document"))
    // Extension screens use the JSOS Core frame and components.
    api(project(":design:phone"))
    implementation(project(":design:localization"))
    api(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.compose.material3)
    testImplementation(libs.junit4)
}
