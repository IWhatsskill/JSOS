import com.android.build.api.dsl.LibraryExtension
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidExtension
import org.jlleitschuh.gradle.ktlint.KtlintExtension

// Android library module. AGP 9 built-in Kotlin: no kotlin-android plugin is applied.
plugins {
    id("com.android.library")
    id("org.jlleitschuh.gradle.ktlint")
}

extensions.configure<LibraryExtension> {
    compileSdk = 37
    defaultConfig {
        minSdk = 28 // Rokid CXR SDK floor, same as JSOS 2.x
    }
    testOptions {
        targetSdk = 36
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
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
