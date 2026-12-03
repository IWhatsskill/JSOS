import jsos.rokid.StripAarClassesTask

plugins {
    id("jsos.android.library")
    id("jsos.kotlin.serialization")
}

android {
    namespace = "com.jsos.transport.rokid"
    lint {
        // Rokid's native libraries are not 16 KB page aligned (vendor artifacts, same as JSOS 2.x);
        // the glasses and the Pixel run 4 KB pages. Revisit with a new SDK release (docs/ROKID.md).
        disable += "Aligned16KB"
    }
}

// Rokid client-l (Hi Rokid / CXR-L) duplicates the bridge classes and native libraries of
// client-m. JSOS 2.x checked in a hand-stripped AAR; V2 rebuilds the stripped jar from the vendor
// artifact on every build, so no binary lives in the repository (docs/ROKID.md).
val rokidClientL: Configuration by configurations.creating {
    isTransitive = false
    isCanBeConsumed = false
}

dependencies {
    rokidClientL(libs.rokid.client.l) { artifact { type = "aar" } }
}

val stripClientL =
    tasks.register<StripAarClassesTask>("stripRokidClientL") {
        aar.set(layout.file(rokidClientL.elements.map { it.single().asFile }))
        strip.set(
            listOf(
                "com/rokid/cxr/BuildConfig",
                "com/rokid/cxr/Caps",
                "com/rokid/cxr/CXRServiceBridge",
                "com/rokid/cxr/CXRSocketProtocol",
                "com/rokid/cxr/client/extend/BuildConfig",
            ),
        )
        jar.set(layout.buildDirectory.file("rokid/client-l-${libs.versions.rokid.client.l.get()}-jsos-stripped.jar"))
    }

dependencies {
    api(project(":core:protocol"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.core.ktx)
    implementation(libs.rokid.client.m)
    implementation(files(stripClientL.map { it.jar }))
    testImplementation(libs.junit4)
    testImplementation(libs.kotlinx.coroutines.test)
}
