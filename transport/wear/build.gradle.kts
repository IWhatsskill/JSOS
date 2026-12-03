plugins {
    id("jsos.android.library")
    id("jsos.kotlin.serialization")
}

android {
    namespace = "com.jsos.transport.wear"
}

dependencies {
    api(project(":core:protocol"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    // Wear Data Layer: the same API on the phone and on the watch.
    implementation(libs.play.services.wearable)
    constraints {
        api(libs.androidx.fragment) {
            because("Wear Play Services also reaches the phone; its old FragmentActivity breaks Activity Result delivery")
        }
    }
    testImplementation(libs.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
}
