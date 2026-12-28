package com.embarrasdf.gradle.plugin

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.artifacts.ProjectDependency
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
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
import org.gradle.kotlin.dsl.withType
import java.io.File

const val TestFakesTaskName = "embarrasdfTestFakes"

/** Fails if the project's test source sets declare fakes, or if it's a misplaced test-fixtures module. */
@CacheableTask
abstract class TestFakesTask : DefaultTask() {
    /** The Kotlin files of the project's test source sets. Empty for a test-fixtures module. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val testSources: ConfigurableFileCollection

    /** Whether the project is a test-fixtures module that isn't next to a module it supports. */
    @get:Input
    abstract val misplaced: Property<Boolean>

    /** The project directory's path from the root project, which the report uses. */
    @get:Input
    abstract val projectPath: Property<String>

    /** The build file's path from the root project, which the report uses. */
    @get:Input
    abstract val buildFilePath: Property<String>

    @get:Internal
    abstract val projectDir: Property<File>

    @get:Internal
    abstract val rootDir: Property<File>

    /** SARIF, in the format and place of detekt's reports, so that CI collects it with them. */
    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val findings = misplacedFindings() + testSources.files.sorted().flatMap(::fakeFindings)

        report.get().asFile.writeText(
            sarifReport(
                tool = "embarrasdf-test-fakes",
                rules = listOf(FakeOutsideTestFixturesRule, TestFixturesNotAlongsideRule),
                findings = findings,
            ),
        )
        if (findings.isNotEmpty()) {
            val list = findings.toConsoleList(rootDir.get())
            throw GradleException("Fakes must live in a test-fixtures module next to the code they support:\n$list")
        }
    }

    private fun misplacedFindings(): List<SarifFinding> {
        if (!misplaced.get()) return emptyList()
        val finding = SarifFinding(
            rule = TestFixturesNotAlongsideRule,
            message = "Move this module next to the module it supports: its parent or a sibling.",
            path = buildFilePath.get(),
            line = 1,
            column = 1,
        )
        return listOf(finding)
    }

    private fun fakeFindings(file: File): List<SarifFinding> {
        val path = File(projectPath.get(), file.relativeTo(projectDir.get()).path).invariantSeparatorsPath
        return findFakes(file.readText()).map { fake ->
            SarifFinding(
                rule = FakeOutsideTestFixturesRule,
                message = "Move ${fake.name} to a $TestFixturesModuleName module next to the module it supports.",
                path = path,
                line = fake.line,
                column = fake.column,
            )
        }
    }
}

internal fun Project.registerTestFakesTask(): TaskProvider<TestFakesTask> {
    val target = this
    val isTestFixtures = name == TestFixturesModuleName
    return tasks.register<TestFakesTask>(TestFakesTaskName) {
        group = "verification"
        description = "Fails if a test source set declares a fake, or a test-fixtures module is misplaced."
        if (!isTestFixtures) {
            testSources.from(
                target.fileTree("src") {
                    include(TestSourceSetSources)
                    exclude("$GradleTestFixturesSourceSets/**")
                },
            )
        }
        misplaced.set(
            provider {
                isTestFixtures && !isAlongsideDependency(path = target.path, dependencies = projectDependencies())
            },
        )
        projectPath.set(target.projectDir.relativeTo(rootProject.projectDir).invariantSeparatorsPath)
        buildFilePath.set(target.buildFile.relativeTo(rootProject.projectDir).invariantSeparatorsPath)
        projectDir.set(target.projectDir)
        rootDir.set(rootProject.projectDir)
        report.set(layout.buildDirectory.file("reports/detekt/test-fakes.sarif"))
    }
}

/** The paths of the projects that this one declares dependencies on, in any configuration. */
private fun Project.projectDependencies(): Set<String> = configurations
    .flatMap { it.dependencies.withType<ProjectDependency>() }
    .map { it.path }
    .toSet()

/** Kotlin files of source sets such as `test`, `testDebug`, `commonTest` and `androidTestDebug`. */
private val TestSourceSetSources = listOf("test*/**/*.kt", "*Test*/**/*.kt")

/** The source sets of Gradle's and AGP's own test fixtures, which sit beside the code they support. */
private const val GradleTestFixturesSourceSets = "testFixtures*"
