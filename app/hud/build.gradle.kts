plugins {
    id("jsos.android.application")
    id("jsos.android.compose")
}

android {
    namespace = "com.jsos.glasses"
    defaultConfig {
        applicationId = "com.jsos.glasses"
        // The glasses run Android 12 (API 32); JSOS 2.x HUD r239 is device-proven at 34. Keep it there.
        targetSdk = 34
        // 3.0.0 -> 3_000_000: must stay above every JSOS 2.x code (2.0.0-rc1 shipped as 2000001).
        versionCode = 3_000_109
        versionName = "3.0.0-beta.2"
    }
    buildFeatures {
        buildConfig = true
    }
    lint {
        // Play Store target-SDK policy does not apply to a side-loaded glasses app.
        disable += "ExpiredTargetSdkVersion"
        // Rokid's native libraries are not 16 KB page aligned (vendor artifacts; the glasses run 4 KB pages).
        disable += "Aligned16KB"
    }
}

dependencies {
    implementation(project(":design:localization"))
    testImplementation(libs.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
    implementation(project(":core:protocol"))
    implementation(project(":core:hud-document"))
    implementation(project(":design:hud"))
    implementation(project(":transport:rokid-hud"))
    implementation(project(":extension:hud"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
    // Envelopes carry their body as JsonElement.
    implementation(libs.kotlinx.serialization.json)
}

// Optional HUD extensions use the same build hook as the phone app.
rootProject.findProject(":overlay:hud")?.let { overlay -> dependencies { implementation(project(overlay.path)) } }
