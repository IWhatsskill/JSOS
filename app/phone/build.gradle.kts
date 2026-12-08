plugins {
    id("jsos.android.application")
    id("jsos.android.compose")
    // JVM test stack (JUnit 4, Robolectric, Roborazzi); this module records no screenshots yet.
    id("jsos.android.screenshot")
}

android {
    namespace = "com.jsos.phone"
    defaultConfig {
        applicationId = "com.jsos.phone"
        // 3.0.0 -> 3_000_000: must stay above every JSOS 2.x code (2.0.0-rc1 shipped as 2000001).
        versionCode = 3_000_123
        versionName = "3.0.0-beta.2"
    }
    buildFeatures {
        buildConfig = true
    }
    // Core starts the glasses app of the same build (regular V2, preview, or release) over Hi Rokid.
    val debugSuffix = project.extra["jsosDebugSuffix"] as String
    buildTypes {
        getByName("debug") { buildConfigField("String", "HUD_PACKAGE", "\"com.jsos.glasses$debugSuffix\"") }
        getByName("release") { buildConfigField("String", "HUD_PACKAGE", "\"com.jsos.glasses\"") }
    }
    lint {
        // Rokid's native libraries (client-m) are not 16 KB page aligned; vendor artifacts, see docs/ROKID.md.
        disable += "Aligned16KB"
    }
}

dependencies {
    implementation(project(":design:localization"))
    implementation(project(":core:protocol"))
    implementation(project(":core:hud-document"))
    implementation(project(":core:openclaw"))
    implementation(project(":transport:rokid"))
    implementation(project(":transport:wear"))
    implementation(libs.play.services.wearable)
    implementation(project(":design:phone"))
    implementation(project(":design:icons"))
    implementation(project(":extension:phone"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)
    // Cloud reading voices (ElevenLabs, OpenAI speech) over HTTPS, as in JSOS 2.x.
    implementation(libs.okhttp)
    // Link envelopes and HUD documents are handed over as JsonElement.
    implementation(libs.kotlinx.serialization.json)
    testImplementation(testFixtures(project(":core:openclaw")))
    testImplementation(libs.kotlinx.coroutines.test)
}

// A private overlay build (docs/decisions/0004-private-overlay.md) adds its extensions through
// this project; the public build has no such project and never names anything private.
rootProject.findProject(":overlay:phone")?.let { overlay -> dependencies { implementation(project(overlay.path)) } }
