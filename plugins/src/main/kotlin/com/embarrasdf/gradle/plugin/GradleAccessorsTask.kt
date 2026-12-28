package com.embarrasdf.gradle.plugin

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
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
import org.gradle.kotlin.dsl.register
import java.io.File

const val GradleAccessorsTaskName = "embarrasdfGradleAccessors"

/** The extension that Gradle adds to every project when type-safe project accessors are enabled. */
private const val ProjectAccessorsExtension = "projects"

/** Fails if the project's build file has strings that type-safe accessors should replace. */
@CacheableTask
abstract class GradleAccessorsTask : DefaultTask() {
    /** The project's build file, or nothing if it has none or it's written in Groovy. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val buildFile: ConfigurableFileCollection

    /** The accessor of every project in the build, by project path. */
    @get:Input
    abstract val projects: MapProperty<String, String>

    /** Whether to report that the build doesn't enable project accessors. */
    @get:Input
    abstract val accessorsMissing: Property<Boolean>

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
        val inSettings = if (accessorsMissing.get()) listOf(AccessorsMissingFinding) else emptyList()
        val analyzer = AccessorAnalyzer(projects.get())
        val inBuildFile = buildFile.files.filter { it.isFile }.flatMap { analyzer.analyze(it.readText()) }
        val findings =
            inSettings.map { it.toSarif(SettingsFileName) } + inBuildFile.map { it.toSarif(buildFilePath.get()) }

        report.get().asFile.writeText(
            sarifReport(
                tool = "embarrasdf-gradle-accessors",
                rules = AccessorRule.entries.map { it.toSarif() },
                findings = findings,
            ),
        )
        if (findings.isNotEmpty()) {
            throw GradleException("Build files must use type-safe accessors:\n${findings.toConsoleList(rootDir.get())}")
        }
    }
}

private const val SettingsFileName = "settings.gradle.kts"

private val AccessorsMissingFinding = AccessorFinding(
    rule = AccessorRule.ProjectAccessorsDisabled,
    message = "Add enableFeaturePreview(\"TYPESAFE_PROJECT_ACCESSORS\") to the settings file.",
    line = 1,
    column = 1,
)

private fun AccessorRule.toSarif() = SarifRule(id = id, name = name, description = description)

private fun AccessorFinding.toSarif(path: String) = SarifFinding(
    rule = rule.toSarif(),
    message = message,
    path = path,
    line = line,
    column = column,
)

internal fun Project.registerGradleAccessorsTask(): TaskProvider<GradleAccessorsTask> {
    val target = this
    val rootName = rootProject.name
    return tasks.register<GradleAccessorsTask>(GradleAccessorsTaskName) {
        group = "verification"
        description = "Fails if the build file uses strings where it could use type-safe accessors."
        buildFile.from(target.buildFile.takeIf { it.name.endsWith(".gradle.kts") } ?: emptyList<File>())
        buildFilePath.set(target.buildFile.relativeTo(rootProject.projectDir).invariantSeparatorsPath)
        projects.set(
            rootProject.allprojects.associate {
                it.path to projectAccessor(path = it.path, rootName = rootName)
            },
        )
        // The setting applies to the whole build, so only the root project reports it.
        accessorsMissing.set(
            target == rootProject && subprojects.isNotEmpty() &&
                target.extensions.findByName(ProjectAccessorsExtension) == null,
        )
        rootDir.set(rootProject.projectDir)
        report.set(layout.buildDirectory.file("reports/detekt/gradle-accessors.sarif"))
    }
}
