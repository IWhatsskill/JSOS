plugins {
    id("jsos.kotlin.jvm")
    id("jsos.kotlin.serialization")
    id("java-test-fixtures")
}

dependencies {
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.okhttp)
    implementation(libs.bouncycastle.prov)
    // The scripted fake gateway is shared with the app modules as a test fixture.
    testFixturesApi(libs.okhttp)
    testFixturesApi(libs.okhttp.mockwebserver3)
    testFixturesApi(libs.kotlinx.coroutines.core)
    testFixturesApi(libs.kotlinx.serialization.json)
    testFixturesImplementation(libs.bouncycastle.prov)
    testImplementation(libs.kotlinx.coroutines.test)
}
