import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class TestLocaleTest {

    @TempDir
    lateinit var projectDir: File

    @Test
    fun `JVM tests of a JVM library use a UTF-8 locale`() {
        assertUsesUtf8(plugin = "com.embarrasdf.gradle.plugin.jvm.library", testTask = "test")
    }

    @Test
    fun `JVM tests of a multiplatform library use a UTF-8 locale`() {
        assertUsesUtf8(
            plugin = "com.embarrasdf.gradle.plugin.kotlin.multiplatform.library",
            testTask = "jvmTest",
            configuration = "libraryTargets(targets = setOf(KotlinTarget.JVM))",
        )
    }

    private fun assertUsesUtf8(
        plugin: String,
        testTask: String,
        configuration: String = "",
    ) {
        File(projectDir, "settings.gradle.kts").writeText("rootProject.name = \"test-project\"\n")
        File(projectDir, "build.gradle.kts").writeText(
            """
            plugins {
                id("$plugin")
            }

            $configuration

            tasks.register("printLocale") {
                val locale = tasks.named<Test>("$testTask").map { it.environment["LC_ALL"].toString() }
                doLast { println("LC_ALL=" + locale.get()) }
            }
            """.trimIndent(),
        )

        val result = GradleRunner.create()
            .withProjectDir(projectDir)
            .withArguments("printLocale")
            .withPluginClasspath()
            .withEnvironment(System.getenv() - "LC_ALL")
            .build()

        assertTrue("LC_ALL=C.UTF-8" in result.output.lines(), result.output)
    }
}
