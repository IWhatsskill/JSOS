plugins {
    id("jsos.android.library")
    id("jsos.android.compose")
}

// The one place a optional module attaches to JSOS Core (extension interfaces).
android {
    namespace = "com.jsos.extension.phone"
}

dependencies {
    api(project(":core:openclaw"))
    api(project(":core:protocol"))
    api(project(":core:hud-document"))
    // Extension screens use the JSOS Core frame and components.
    api(project(":design:phone"))
    api(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit4)
}
