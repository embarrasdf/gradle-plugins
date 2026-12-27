import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import org.gradle.kotlin.dsl.register
import org.gradle.kotlin.dsl.withType
import org.gradle.work.DisableCachingByDefault
import java.io.File

internal const val SyncGradleTaskName = "embarrasdfSyncGradle"
internal const val SyncGradleCheckTaskName = "embarrasdfSyncGradleCheck"

/**
 * Registers the tasks that keep a repo's Gradle configuration files the same as every other repo's.
 *
 * Gradle reads these files before it loads any plugin, so a plugin can't apply the settings itself:
 * each repo has to have them committed.
 */
internal fun Project.registerSyncGradleTasks() {
    tasks.register<SyncGradleTask>(SyncGradleTaskName) {
        group = "build setup"
        description = "Updates the shared Gradle properties and daemon JVM criteria."
    }
    tasks.register<SyncGradleCheckTask>(SyncGradleCheckTaskName) {
        group = "verification"
        description = "Fails if the shared Gradle properties or daemon JVM criteria are out of date."
    }
    tasks.withType<SyncGradleBaseTask>().configureEach {
        sharedProperties.set(sharedResource("shared-gradle.properties"))
        sharedDaemonJvm.set(sharedResource("gradle-daemon-jvm.properties"))
        propertiesFile.set(layout.projectDirectory.file("gradle.properties"))
        daemonJvmFile.set(layout.projectDirectory.file("gradle/gradle-daemon-jvm.properties"))
    }
}

private fun sharedResource(name: String): String {
    val path = "com/embarrasdf/gradle/plugin/settings/$name"
    val resource = checkNotNull(SettingsConventionPlugin::class.java.classLoader.getResourceAsStream(path)) {
        "$path is missing from the plugin jar"
    }
    return resource.use { it.reader().readText() }
}

@DisableCachingByDefault(because = "Compares a few lines of files in the source tree")
abstract class SyncGradleBaseTask : DefaultTask() {
    @get:Input
    abstract val sharedProperties: Property<String>

    @get:Input
    abstract val sharedDaemonJvm: Property<String>

    @get:Internal
    abstract val propertiesFile: RegularFileProperty

    @get:Internal
    abstract val daemonJvmFile: RegularFileProperty

    /** The files that differ from what they should be, with the content they should have. */
    protected fun outdatedFiles(): Map<File, String> {
        val properties = propertiesFile.get().asFile
        val daemonJvm = daemonJvmFile.get().asFile
        return mapOf(
            properties to withSharedProperties(
                existing = properties.readTextOrEmpty(),
                shared = sharedProperties.get(),
            ),
            daemonJvm to sharedDaemonJvm.get(),
        ).filter { (file, expected) -> file.readTextOrEmpty().lines() != expected.lines() }
    }

    private fun File.readTextOrEmpty() = if (isFile) readText() else ""
}

@DisableCachingByDefault(because = "Edits files in the source tree")
abstract class SyncGradleTask : SyncGradleBaseTask() {
    @TaskAction
    fun sync() {
        outdatedFiles().forEach { (file, expected) ->
            file.parentFile.mkdirs()
            file.writeText(expected)
            logger.lifecycle("Updated $file")
        }
    }
}

@DisableCachingByDefault(because = "Compares a few lines of files in the source tree")
abstract class SyncGradleCheckTask : SyncGradleBaseTask() {
    @TaskAction
    fun check() {
        val outdated = outdatedFiles().keys
        if (outdated.isNotEmpty()) {
            throw GradleException(
                "Shared Gradle configuration is out of date. Run ./gradlew $SyncGradleTaskName and commit:\n" +
                    outdated.joinToString("\n") { "  $it" },
            )
        }
    }
}
