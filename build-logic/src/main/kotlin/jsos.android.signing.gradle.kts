import com.android.build.api.dsl.ApplicationExtension
import java.util.Properties

// Release signing from an out-of-repo properties file, same contract as JSOS 2.x:
//   JSOS_SIGNING_PROPERTIES=/path/to/jsos-release.properties   (or ./jsos-release.properties, git-ignored)
// with keys storeFile, storePassword, keyAlias, keyPassword. Without it release builds stay unsigned.
// The keystore path may be absolute, or relative to the properties file (optionally under <module name>/).

val signingFile: File =
    System.getenv("JSOS_SIGNING_PROPERTIES")
        ?.takeIf { it.isNotBlank() }
        ?.let { rootProject.file(it) }
        ?: rootProject.file("jsos-release.properties")

val signingProperties =
    Properties().apply {
        if (signingFile.isFile) signingFile.inputStream().use(::load)
    }

fun signingProperty(name: String): String? = signingProperties.getProperty(name)?.takeIf { it.isNotBlank() }

val hasReleaseSigning =
    listOf("storeFile", "storePassword", "keyAlias", "keyPassword").all { signingProperty(it) != null }

fun resolveStoreFile(path: String): File {
    val candidate = File(path)
    if (candidate.isAbsolute) return candidate
    val base = signingFile.parentFile
    base.resolve(project.name).resolve(path).takeIf { it.isFile }?.let { return it }
    base.resolve(path).takeIf { it.isFile }?.let { return it }
    return project.file(path)
}

pluginManager.withPlugin("com.android.application") {
    extensions.configure<ApplicationExtension> {
        if (hasReleaseSigning) {
            signingConfigs.create("release") {
                storeFile = resolveStoreFile(signingProperty("storeFile")!!)
                storePassword = signingProperty("storePassword")
                keyAlias = signingProperty("keyAlias")
                keyPassword = signingProperty("keyPassword")
            }
            buildTypes.getByName("release").signingConfig = signingConfigs.getByName("release")
        }
    }
}
