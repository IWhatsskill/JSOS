plugins {
    id("jsos.kotlin.jvm")
    id("jsos.kotlin.serialization")
}

dependencies {
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.kotlinx.coroutines.test)
}
