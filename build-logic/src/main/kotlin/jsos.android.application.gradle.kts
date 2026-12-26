import com.android.build.api.dsl.ApplicationExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidExtension
import org.jlleitschuh.gradle.ktlint.KtlintExtension

// Android application module. AGP 9 built-in Kotlin: no kotlin-android plugin is applied.
plugins {
    id("com.android.application")
    id("org.jlleitschuh.gradle.ktlint")
    id("jsos.android.signing")
}

// A preview build installs next to JSOS 2.x and next to the regular V2 debug apps, so a change can
// be tried on the devices without replacing anything: ./gradlew assembleDebug -Pjsos.preview
val preview = providers.gradleProperty("jsos.preview").isPresent
val debugSuffix = if (preview) ".v2test" else ".v2"
extra["jsosDebugSuffix"] = debugSuffix

extensions.configure<ApplicationExtension> {
    compileSdk = 37
    defaultConfig {
        minSdk = 28 // Rokid CXR SDK floor, same as JSOS 2.x
        targetSdk = 36
    }
    // The in-app language switch needs every translated resource available offline.
    bundle {
        language {
            enableSplit = false
        }
    }
    buildTypes {
        debug {
            // Installs side by side with the JSOS 2.x packages while V2 is being built.
            applicationIdSuffix = debugSuffix
            versionNameSuffix = if (preview) "-v2test" else "-v2debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            // Prebuilt AndroidX native library; there is no NDK here to strip it and it is fine as is.
            keepDebugSymbols += "**/libandroidx.graphics.path.so"
        }
    }
    // The preview's own labels ("... V2 Test") come from src/preview/res on top of the debug resources.
    if (preview) sourceSets.getByName("debug").res.directories.add("src/preview/res")
    lint {
        warningsAsErrors = true
        abortOnError = true
    }
}

extensions.configure<KotlinAndroidExtension>("kotlin") {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

extensions.configure<KtlintExtension> {
    android.set(true)
}
