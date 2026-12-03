plugins {
    id("jsos.android.library")
    id("jsos.android.compose")
}

android {
    namespace = "com.jsos.extension.hud"
}

dependencies {
    api(project(":core:protocol"))
}
