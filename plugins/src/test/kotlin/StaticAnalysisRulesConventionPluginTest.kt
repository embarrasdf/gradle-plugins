import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/** Checks declared dependencies, so that the tests don't download detekt. */
class StaticAnalysisRulesConventionPluginTest {

    @TempDir
    lateinit var projectDir: File

    /** `:before` and `:zafter` are configured before and after `:rules`. */
    @BeforeEach
    fun setup() {
        write(
            path = "settings.gradle.kts",
            content = """
                rootProject.name = "test-project"
                include(":before", ":plain", ":rules", ":zafter")
            """,
        )
        write(
            path = "build.gradle.kts",
            content = """
                plugins { id("com.embarrasdf.gradle.plugin.static.analysis") }

                allprojects {
                    tasks.register("declared") {
                        val lines = provider {
                            configurations.flatMap { configuration ->
                                configuration.dependencies.map { "${'$'}{project.path} ${'$'}{configuration.name} ${'$'}{it.name}" }
                            }
                        }
                        doLast { lines.get().forEach { println("declared: ${'$'}it") } }
                    }
                }
            """,
        )
        for (module in listOf("before", "zafter")) {
            write(
                path = "$module/build.gradle.kts",
                content = """plugins { id("com.embarrasdf.gradle.plugin.jvm.library") }""",
            )
        }
        write(path = "plain/build.gradle.kts", content = "")
        write(
            path = "rules/build.gradle.kts",
            content = """plugins { id("com.embarrasdf.gradle.plugin.static.analysis.rules") }""",
        )
    }

    private fun write(
        path: String,
        content: String,
    ) {
        val file = File(projectDir, path)
        file.parentFile.mkdirs()
        file.writeText(content.trimIndent())
    }

    private fun declaredDependencies(): List<String> = GradleRunner.create()
        .withProjectDir(projectDir)
        .withArguments("declared")
        .withPluginClasspath()
        .build()
        .output
        .lines()
        .filter { it.startsWith("declared: ") }
        .map { it.removePrefix("declared: ") }

    @Test
    fun `adds the rules to every other module with static analysis, whichever is configured first`() {
        val modules = declaredDependencies()
            .filter { it.endsWith(" detektPlugins rules") }
            .map { it.substringBefore(" ") }

        assertEquals(setOf(":", ":before", ":zafter"), modules.toSet())
    }

    @Test
    fun `gives the rules module what it needs to write and test rules`() {
        val declared = declaredDependencies()

        val expected = listOf(
            ":rules compileOnly detekt-api",
            ":rules testImplementation detekt-api",
            ":rules testImplementation detekt-test",
            ":rules testImplementation kotlin-test",
        )
        assertTrue(declared.containsAll(expected), declared.toString())
    }
}
