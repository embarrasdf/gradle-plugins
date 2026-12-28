import groovy.json.JsonSlurper
import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class GradleAccessorsTaskTest {

    @TempDir
    lateinit var projectDir: File

    @BeforeEach
    fun setup() {
        writeSettings(accessors = true)
        File(projectDir, "gradle.properties").writeText("org.gradle.configuration-cache=true\n")
        File(projectDir, "build.gradle.kts").writeText(StaticAnalysisPlugin)
        File(projectDir, "lib").mkdirs()
        File(projectDir, "app-one").mkdirs()
        File(projectDir, "lib/build.gradle.kts").writeText(StaticAnalysisPlugin)
        writeApp("projects.lib.path")
    }

    private fun writeSettings(accessors: Boolean) {
        val feature = if (accessors) "enableFeaturePreview(\"TYPESAFE_PROJECT_ACCESSORS\")" else ""
        File(projectDir, "settings.gradle.kts").writeText(
            """
            rootProject.name = "test-project"
            $feature
            include(":lib", ":app-one")
            """.trimIndent(),
        )
    }

    private fun writeApp(libPath: String) {
        File(projectDir, "app-one/build.gradle.kts").writeText("$StaticAnalysisPlugin\nval libPath = $libPath\n")
    }

    private fun runner(vararg arguments: String) = GradleRunner.create()
        .withProjectDir(projectDir)
        .withArguments(*arguments)
        .withPluginClasspath()

    @Test
    fun `passes with accessors, also from the configuration cache`() {
        val result = runner("embarrasdfGradleAccessors").build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":app-one:embarrasdfGradleAccessors")?.outcome)

        val reused = runner("embarrasdfGradleAccessors").build()
        assertTrue("Configuration cache entry reused" in reused.output, reused.output)
        assertEquals(TaskOutcome.UP_TO_DATE, reused.task(":app-one:embarrasdfGradleAccessors")?.outcome)
    }

    @Test
    fun `fails on a path string, and reports it with the other findings`() {
        writeApp("\":lib\"")

        val result = runner("embarrasdfGradleAccessors", "--continue").buildAndFail()

        assertTrue(
            "app-one/build.gradle.kts:4:15: Use the type-safe accessor, projects.lib.path" in result.output,
            result.output,
        )
        val module = resultUris(File(projectDir, "app-one/build/reports/detekt/gradle-accessors.sarif"))
        assertEquals(listOf("app-one/build.gradle.kts"), module)
        val merged = resultUris(File(projectDir, "build/reports/detekt/static-analysis.sarif"))
        assertEquals(listOf("app-one/build.gradle.kts"), merged)
    }

    @Test
    fun `fails when project accessors aren't enabled`() {
        writeSettings(accessors = false)
        writeApp("\"\"")

        val result = runner("embarrasdfGradleAccessors", "--continue").buildAndFail()

        assertTrue("settings.gradle.kts:1:1: Add enableFeaturePreview" in result.output, result.output)
        assertEquals(TaskOutcome.SUCCESS, result.task(":app-one:embarrasdfGradleAccessors")?.outcome)
    }

    @Test
    fun `runs as part of static analysis`() {
        val result = runner(":lib:embarrasdfStaticAnalysis", "--dry-run").build()

        assertTrue(":lib:embarrasdfGradleAccessors SKIPPED" in result.output, result.output)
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
