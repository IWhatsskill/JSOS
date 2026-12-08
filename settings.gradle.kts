pluginManagement {
    // Convention plugins (jsos.*) live in build-logic and carry every plugin version.
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // The Rokid vendor repository may only ever serve the CXR artifacts.
        exclusiveContent {
            forRepository {
                maven {
                    name = "Rokid"
                    url = uri("https://maven.rokid.com/repository/maven-public/")
                }
            }
            filter { includeGroup("com.rokid.cxr") }
        }
    }
}

rootProject.name = "JSOS-V2"

include(":core:protocol")
include(":core:hud-document")
include(":core:openclaw")
include(":transport:rokid")
include(":transport:rokid-hud")
include(":transport:wear")
include(":design:fonts")
include(":design:icons")
include(":design:localization")
include(":design:phone")
include(":design:hud")
include(":design:watch")
include(":extension:phone")
include(":extension:hud")
include(":app:phone")
include(":app:hud")
include(":app:watch")
