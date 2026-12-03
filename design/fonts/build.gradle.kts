import org.gradle.api.file.FileSystemOperations
import javax.inject.Inject

plugins {
    id("jsos.android.library")
    id("jsos.android.compose")
}

android {
    namespace = "com.jsos.design.fonts"
}

/** All three applications bundle the fonts. Keep their notices and the JSOS license in each APK. */
@CacheableTask
abstract class JsosNoticeAssets : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val notices: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val directory: DirectoryProperty

    @get:Inject
    abstract val files: FileSystemOperations

    @TaskAction
    fun collectNotices() {
        files.sync {
            from(notices)
            into(directory.dir("jsos-notices"))
        }
    }
}

androidComponents.onVariants { variant ->
    val packageNotices = tasks.register<JsosNoticeAssets>("collect${variant.name.replaceFirstChar(Char::uppercaseChar)}JsosNotices") {
        notices.from("../../LICENSE", "../../COPYRIGHT", "OFL-IBM-Plex.txt", "OFL-JetBrains-Mono.txt", "../phone/licenses/Manrope.txt")
    }
    variant.sources.assets?.addGeneratedSourceDirectory(packageNotices, JsosNoticeAssets::directory)
}
