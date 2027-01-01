package com.embarrasdf.gradle.plugin

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.MapProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.TaskProvider
import org.gradle.kotlin.dsl.findByType
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.register
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinSourceSet
import java.io.File

const val TestDependenciesTaskName = "embarrasdfTestDependencies"

/** Fails if the project's build file declares test libraries that a convention plugin adds. */
@CacheableTask
abstract class TestDependenciesTask : DefaultTask() {
    /** The project's build file, or nothing if it has none or it's written in Groovy. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val buildFile: ConfigurableFileCollection

    /** The `kotlin()` names of the libraries that convention plugins add, by source set or configuration. */
    @get:Input
    abstract val provided: MapProperty<String, Set<String>>

    /** The `kotlin()` name of each kotlin.test library in a version catalog, by accessor. */
    @get:Input
    abstract val accessors: MapProperty<String, String>

    /** Says which convention plugins add the libraries to this kind of project. */
    @get:Input
    abstract val conventionPlugins: Property<String>

    /** [buildFile]'s path from the root project, which the report uses. */
    @get:Input
    abstract val buildFilePath: Property<String>

    @get:Internal
    abstract val rootDir: Property<File>

    /** SARIF, in the format and place of detekt's reports, so that CI collects it with them. */
    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val analyzer = TestDependencyAnalyzer(provided = provided.get(), accessors = accessors.get())
        val findings = buildFile.files.filter { it.isFile }
            .flatMap { analyzer.analyze(it.readText()) }
            .map { finding ->
                SarifFinding(
                    rule = RepeatedTestDependencyRule,
                    message = "Remove kotlin(\"${finding.library}\") from ${finding.place}. " +
                        "${conventionPlugins.get()}, so use that if this module doesn't.",
                    path = buildFilePath.get(),
                    line = finding.line,
                    column = finding.column,
                )
            }

        report.get().asFile.writeText(
            sarifReport(
                tool = "embarrasdf-test-dependencies",
                rules = listOf(RepeatedTestDependencyRule),
                findings = findings,
            ),
        )
        if (findings.isNotEmpty()) {
            val list = findings.toConsoleList(rootDir.get())
            throw GradleException("Test dependencies that convention plugins add must not be repeated:\n$list")
        }
    }
}

private val RepeatedTestDependencyRule = SarifRule(
    id = "embarrasdf.gradle.RepeatedTestDependency",
    name = "RepeatedTestDependency",
    description = "Build files don't declare test dependencies that a convention plugin adds.",
)

internal fun Project.registerTestDependenciesTask(): TaskProvider<TestDependenciesTask> {
    val target = this
    return tasks.register<TestDependenciesTask>(TestDependenciesTaskName) {
        group = "verification"
        description = "Fails if the build file declares test dependencies that a convention plugin adds."
        buildFile.from(target.buildFile.takeIf { it.name.endsWith(".gradle.kts") } ?: emptyList<File>())
        buildFilePath.set(target.buildFile.relativeTo(rootProject.projectDir).invariantSeparatorsPath)
        // Read lazily: the build file can apply plugins and add source sets after this one.
        provided.set(provider { target.testLibrariesFromConventions() })
        accessors.set(provider { target.kotlinTestAccessors() })
        conventionPlugins.set(
            provider {
                if (target.pluginManager.hasPlugin(MultiplatformPlugin)) {
                    "libraryTargets() in the kotlin.multiplatform.library convention plugin adds it, and so does " +
                        "cliAppTarget() in cli.application"
                } else if (target.pluginManager.hasPlugin(JvmLibraryPlugin)) {
                    "The jvm.library convention plugin adds it"
                } else {
                    "The android.library convention plugin adds it"
                }
            },
        )
        rootDir.set(rootProject.projectDir)
        report.set(layout.buildDirectory.file("reports/detekt/test-dependencies.sarif"))
    }
}

/**
 * The libraries that this kind of project gets from a convention plugin, whether or not it applies
 * that plugin. Other kinds, such as desktop.application, have none, so they declare their own.
 */
private fun Project.testLibrariesFromConventions(): Map<String, Set<String>> = when {
    pluginManager.hasPlugin(MultiplatformPlugin) -> if (isAppWithoutTestLibraries()) {
        emptyMap()
    } else {
        extensions.getByType<KotlinMultiplatformExtension>().sourceSets
            .filter { it.includesCommonTest() }
            .flatMap { listOf(it.name, "${it.name}Implementation") }
            .associateWith { setOf("test") }
    }
    pluginManager.hasPlugin("com.android.library") -> mapOf(
        "testImplementation" to setOf("test", "test-junit"),
        "androidTestImplementation" to setOf("test"),
    )
    pluginManager.hasPlugin(JvmLibraryPlugin) -> mapOf("testImplementation" to setOf("test"))
    else -> emptyMap()
}

/** Whether a convention plugin that adds no test library sets up this multiplatform project. */
private fun Project.isAppWithoutTestLibraries(): Boolean =
    listOf("desktop.application", "web.application").any { pluginManager.hasPlugin("$ConventionPluginPrefix.$it") } &&
        !pluginManager.hasPlugin("$ConventionPluginPrefix.kotlin.multiplatform.library")

private fun KotlinSourceSet.includesCommonTest(): Boolean =
    name == KotlinSourceSet.COMMON_TEST_SOURCE_SET_NAME || dependsOn.any { it.includesCommonTest() }

/** `libs.kotlin.test` to `test`, for a catalog with `kotlin-test = "org.jetbrains.kotlin:kotlin-test"`. */
private fun Project.kotlinTestAccessors(): Map<String, String> =
    extensions.findByType<VersionCatalogsExtension>()?.toList().orEmpty().flatMap { catalog ->
        catalog.libraryAliases.mapNotNull { alias ->
            val module = catalog.findLibrary(alias).get().get().module
            val isKotlinTest = module.group == "org.jetbrains.kotlin" && module.name.startsWith("kotlin-test")
            if (isKotlinTest) "${catalog.name}.$alias" to module.name.removePrefix("kotlin-") else null
        }
    }.toMap()

private const val MultiplatformPlugin = "org.jetbrains.kotlin.multiplatform"
private const val ConventionPluginPrefix = "com.embarrasdf.gradle.plugin"
private const val JvmLibraryPlugin = "$ConventionPluginPrefix.jvm.library"
