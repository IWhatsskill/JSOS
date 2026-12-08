plugins {
    id("jsos.android.application")
    id("jsos.android.compose")
}

android {
    namespace = "com.jsos.watch"
    defaultConfig {
        // The Wear Data Layer only delivers between apps with the same package name, so the
        // watch app carries Core's application id; the namespace stays com.jsos.watch.
        applicationId = "com.jsos.phone"
        // 3.0.0 -> 3_000_000: must stay above every JSOS 2.x code (2.0.0-rc1 shipped as 2000001).
        versionCode = 3_000_065
        versionName = "3.0.0-beta.2"
    }
    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation(project(":design:localization"))
    testImplementation(libs.junit4)
    testImplementation(libs.junit4)
    implementation(project(":core:protocol"))
    implementation(project(":core:hud-document"))
    implementation(project(":transport:wear"))
    implementation(project(":design:watch"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.wear.compose.foundation)
    implementation(libs.androidx.wear.compose.material3)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
}
