plugins {
    id("jsos.android.library")
    id("jsos.android.compose")
    id("jsos.android.screenshot")
}

android {
    namespace = "com.jsos.design.hud"
}

dependencies {
    implementation(project(":design:localization"))
    implementation(project(":core:hud-document"))
    implementation(project(":design:fonts"))
    implementation(project(":design:icons"))
    implementation(libs.androidx.compose.material3)
}
