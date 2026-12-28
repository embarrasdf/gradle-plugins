import groovy.json.JsonSlurper
import org.gradle.testkit.runner.BuildResult
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class TestFakesTaskTest {

    @TempDir
    lateinit var projectDir: File

    @BeforeEach
    fun setup() {
        write(
            "settings.gradle.kts",
            """
            enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")
            rootProject.name = "test-project"
            include(":clock:impl", ":clock:test-fixtures", ":other")
            """.trimIndent(),
        )
        write("gradle.properties", "org.gradle.configuration-cache=true\n")
        write("build.gradle.kts", StaticAnalysisPlugin)
        write("clock/impl/build.gradle.kts", StaticAnalysisPlugin)
        write("other/build.gradle.kts", StaticAnalysisPlugin)
        writeFixtures(dependency = "projects.clock.impl")
        write("clock/test-fixtures/src/commonMain/kotlin/FakeClock.kt", "class FakeClock")
    }

    private fun write(
        path: String,
        text: String,
    ) {
        File(projectDir, path).apply { parentFile.mkdirs() }.writeText(text)
    }

    private fun writeFixtures(dependency: String) {
        write(
            "clock/test-fixtures/build.gradle.kts",
            """
            $StaticAnalysisPlugin
            val api = configurations.create("api")
            dependencies { api($dependency) }
            """.trimIndent(),
        )
    }

    private fun runner(vararg arguments: String) = GradleRunner.create()
        .withProjectDir(projectDir)
        .withArguments(*arguments)
        .withPluginClasspath()

    private fun BuildResult.fixturesOutcome() = task(":clock:test-fixtures:embarrasdfTestFakes")?.outcome

    @Test
    fun `passes with fakes in fixtures, also from the configuration cache`() {
        write("clock/impl/src/main/kotlin/FakeClock.kt", "class FakeClock")
        write("clock/impl/src/testFixtures/kotlin/FakeClock.kt", "class FakeClock")

        val result = runner("embarrasdfTestFakes").build()
        assertEquals(TaskOutcome.SUCCESS, result.fixturesOutcome())

        val reused = runner("embarrasdfTestFakes").build()
        assertTrue("Configuration cache entry reused" in reused.output, reused.output)
        assertEquals(TaskOutcome.UP_TO_DATE, reused.fixturesOutcome())
    }

    @Test
    fun `fails on a fake in any test source set, and reports it with the other findings`() {
        val sourceSets = listOf("androidHostTest", "commonTest", "jvmTest", "test", "testDebug")
        sourceSets.forEach { write("clock/impl/src/$it/kotlin/FakeClock.kt", "\nclass FakeClock") }

        val result = runner("embarrasdfTestFakes", "--continue").buildAndFail()

        val paths = sourceSets.map { "clock/impl/src/$it/kotlin/FakeClock.kt" }
        paths.forEach {
            assertTrue("$it:2:7: Move FakeClock to a test-fixtures module" in result.output, result.output)
        }
        assertEquals(paths, resultUris(File(projectDir, "clock/impl/build/reports/detekt/test-fakes.sarif")))
        assertEquals(paths, resultUris(File(projectDir, "build/reports/detekt/static-analysis.sarif")))
    }

    @Test
    fun `merges its report with detekt's`() {
        val repositories = "repositories { mavenCentral() }"
        write("clock/impl/build.gradle.kts", "$StaticAnalysisPlugin\n$repositories")
        write("clock/impl/src/main/kotlin/Clock.kt", "class Clock {\n    fun stop() {}\n}\n")
        write("clock/impl/src/test/kotlin/FakeClock.kt", "class FakeClock\n")

        val result = runner(
            ":clock:impl:embarrasdfStaticAnalysis",
            "-Pembarrasdf.staticAnalysis.typeResolution=false",
            "--continue",
        ).buildAndFail()

        assertEquals(TaskOutcome.SUCCESS, result.task(":embarrasdfStaticAnalysisReport")?.outcome, result.output)
        val merged = resultUris(File(projectDir, "build/reports/detekt/static-analysis.sarif"))
        assertTrue("clock/impl/src/test/kotlin/FakeClock.kt" in merged, merged.toString())
        assertTrue(merged.any { it.endsWith("Clock.kt") && "/main/" in it }, merged.toString())
    }

    @Test
    fun `fails when fixtures aren't next to the module they support`() {
        writeFixtures(dependency = "projects.other")

        val result = runner("embarrasdfTestFakes", "--continue").buildAndFail()

        assertTrue("clock/test-fixtures/build.gradle.kts:1:1: Move this module" in result.output, result.output)
        assertFalse("Move FakeClock" in result.output, result.output)
    }

    @Test
    fun `runs as part of static analysis`() {
        val result = runner(":other:embarrasdfStaticAnalysis", "--dry-run").build()

        assertTrue(":other:embarrasdfTestFakes SKIPPED" in result.output, result.output)
    }

    private fun resultUris(sarif: File): List<String> {
        val report = JsonSlurper().parse(sarif) as Map<*, *>
        return (report["runs"] as List<*>)
            .flatMap { run -> (run as Map<*, *>)["results"] as List<*> }
            .map { result ->
                val location = ((result as Map<*, *>)["locations"] as List<*>).single() as Map<*, *>
                val physical = location["physicalLocation"] as Map<*, *>
                (physical["artifactLocation"] as Map<*, *>)["uri"] as String
            }
    }

    private companion object {
        val StaticAnalysisPlugin = """
            plugins {
                id("com.embarrasdf.gradle.plugin.static.analysis")
            }
        """.trimIndent()
    }
}
