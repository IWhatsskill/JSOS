plugins {
    id("jsos.android.library")
    id("jsos.android.compose")
    id("jsos.android.screenshot")
}

android {
    namespace = "com.jsos.design.watch"
}

dependencies {
    implementation(project(":design:localization"))
    implementation(project(":core:hud-document"))
    implementation(project(":core:protocol"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(project(":design:fonts"))
    implementation(project(":design:icons"))
    implementation(libs.androidx.wear.compose.foundation)
    implementation(libs.androidx.wear.compose.material3)
}
