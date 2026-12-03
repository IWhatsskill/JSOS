plugins {
    id("jsos.android.library")
    id("jsos.kotlin.serialization")
}

android {
    namespace = "com.jsos.transport.rokid.hud"
    lint {
        // Rokid's native libraries are not 16 KB page aligned (vendor artifacts, same as JSOS 2.x);
        // the glasses and the Pixel run 4 KB pages. Revisit with a new SDK release (docs/ROKID.md).
        disable += "Aligned16KB"
    }
}

dependencies {
    api(project(":core:protocol"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    // CXR-S: the glasses-side bridge to the CXR system service that owns the Bluetooth link.
    implementation(libs.rokid.service.bridge)
    testImplementation(libs.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
}
