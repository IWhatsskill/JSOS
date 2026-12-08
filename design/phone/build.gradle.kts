plugins {
    id("jsos.android.library")
    id("jsos.android.compose")
    id("jsos.android.screenshot")
}

android {
    namespace = "com.jsos.design.phone"
}

dependencies {
    implementation(project(":design:localization"))
    implementation(project(":design:fonts"))
    implementation(project(":design:icons"))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.core.ktx)
}
