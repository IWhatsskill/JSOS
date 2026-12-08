plugins {
    id("jsos.android.library")
    id("jsos.android.compose")
}

android {
    namespace = "com.jsos.design.localization"
}

dependencies {
    implementation(libs.androidx.compose.material3)
}
