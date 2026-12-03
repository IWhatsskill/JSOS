package jsos.rokid

import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import java.io.ByteArrayInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Rebuilds the JSOS compatibility jar from a vendor AAR at build time instead of checking a
 * binary in: takes `classes.jar` out of the AAR and drops the entries whose prefixes are listed
 * in [strip]. JSOS 2.x shipped this by hand as `client-l-1.0.1-jsos-stripped.aar`; the Rokid
 * `client-l` artifact carries the bridge classes and native libraries that `client-m` already
 * provides, and both together break the build with duplicate classes.
 */
abstract class StripAarClassesTask : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    abstract val aar: RegularFileProperty

    /** Class-path prefixes (`com/rokid/cxr/Caps`) to leave out of the jar. */
    @get:Input
    abstract val strip: ListProperty<String>

    @get:OutputFile
    abstract val jar: RegularFileProperty

    @TaskAction
    fun strip() {
        val prefixes = strip.get()
        val classesJar =
            ZipInputStream(aar.get().asFile.inputStream()).use { zip ->
                generateSequence { zip.nextEntry }
                    .firstOrNull { it.name == "classes.jar" }
                    ?.let { zip.readBytes() }
            } ?: error("${aar.get().asFile.name} has no classes.jar")
        var kept = 0
        var dropped = 0
        ZipOutputStream(jar.get().asFile.outputStream()).use { out ->
            ZipInputStream(ByteArrayInputStream(classesJar)).use { zip ->
                generateSequence { zip.nextEntry }.forEach { entry ->
                    if (entry.isDirectory) return@forEach
                    if (prefixes.any { entry.name.startsWith(it) }) {
                        dropped += 1
                        return@forEach
                    }
                    out.putNextEntry(ZipEntry(entry.name))
                    out.write(zip.readBytes())
                    out.closeEntry()
                    kept += 1
                }
            }
        }
        logger.lifecycle("${jar.get().asFile.name}: kept $kept entries, dropped $dropped duplicate(s)")
    }
}
