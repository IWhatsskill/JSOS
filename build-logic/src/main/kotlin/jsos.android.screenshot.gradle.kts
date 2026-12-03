import com.android.build.api.dsl.ApplicationExtension
import com.android.build.api.dsl.LibraryExtension
import io.github.takahirom.roborazzi.RoborazziExtension
import org.gradle.api.artifacts.VersionCatalogsExtension

// JVM screenshot tests (Robolectric + Roborazzi). Reference images are committed
// under src/test/roborazzi; `recordRoborazzi*` writes them, `verifyRoborazzi*` compares.
plugins {
    id("io.github.takahirom.roborazzi")
}

val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

extensions.findByType<LibraryExtension>()?.testOptions?.unitTests?.isIncludeAndroidResources = true
extensions.findByType<ApplicationExtension>()?.testOptions?.unitTests?.isIncludeAndroidResources = true

extensions.configure<RoborazziExtension> {
    outputDir.set(layout.projectDirectory.dir("src/test/roborazzi"))
}

dependencies {
    "testImplementation"(libs.findLibrary("junit4").get())
    "testImplementation"(libs.findLibrary("androidx-test-ext-junit").get())
    "testImplementation"(libs.findLibrary("robolectric").get())
    "testImplementation"(libs.findLibrary("roborazzi").get())
    "testImplementation"(libs.findLibrary("roborazzi-compose").get())
    "testImplementation"(libs.findLibrary("androidx-compose-ui-test-junit4").get())
    "debugImplementation"(libs.findLibrary("androidx-compose-ui-test-manifest").get())
}
