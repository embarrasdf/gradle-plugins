import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class TestDependenciesTaskTest {

    @TempDir
    lateinit var projectDir: File

    @BeforeEach
    fun setup() {
        File(projectDir, "settings.gradle.kts").writeText("rootProject.name = \"test-project\"\n")
        File(projectDir, "gradle.properties").writeText(
            "org.gradle.configuration-cache=true\nkotlin.native.ignoreDisabledTargets=true\n",
        )
        File(projectDir, "gradle").mkdirs()
        File(projectDir, "gradle/libs.versions.toml").writeText(
            "[libraries]\nkotlin-test = { module = \"org.jetbrains.kotlin:kotlin-test\" }\n",
        )
    }

    private fun writeBuildFile(
        plugins: List<String>,
        body: String,
    ) {
        val block = plugins.joinToString(separator = "\n", prefix = "plugins {\n", postfix = "\n}\n") { "id(\"$it\")" }
        File(projectDir, "build.gradle.kts").writeText(block + body)
    }

    private fun runner(vararg arguments: String) = GradleRunner.create()
        .withProjectDir(projectDir)
        .withArguments(*arguments)
        .withPluginClasspath()

    @Test
    fun `passes when the convention plugin adds the dependency, also from the configuration cache`() {
        writeBuildFile(listOf(Library), "libraryTargets(targets = setOf(KotlinTarget.JVM))")

        val result = runner(TaskName).build()
        assertEquals(TaskOutcome.SUCCESS, result.task(":$TaskName")?.outcome)

        val reused = runner(TaskName).build()
        assertTrue("Configuration cache entry reused" in reused.output, reused.output)
        assertEquals(TaskOutcome.UP_TO_DATE, reused.task(":$TaskName")?.outcome)
    }

    @Test
    fun `fails when a library repeats it, in commonTest or a source set that depends on it`() {
        writeBuildFile(
            listOf(Library),
            """
            libraryTargets(targets = setOf(KotlinTarget.JVM))
            kotlin {
                sourceSets {
                    commonTest.dependencies { implementation(kotlin("test")) }
                    jvmTest.dependencies { implementation(libs.kotlin.test) }
                    jvmMain.dependencies { implementation(kotlin("test")) }
                }
            }
            """.trimIndent(),
        )

        val output = runner(TaskName).buildAndFail().output

        assertTrue("build.gradle.kts:7:50: Remove kotlin(\"test\") from commonTest" in output, output)
        assertTrue("build.gradle.kts:8:47: Remove kotlin(\"test\") from jvmTest" in output, output)
        assertTrue("jvmMain" !in output, output)
        val merged = File(projectDir, "build/reports/detekt/static-analysis.sarif").readText()
        assertTrue("embarrasdf.gradle.RepeatedTestDependency" in merged, merged)
    }

    @Test
    fun `fails when a multiplatform module declares it instead of applying a convention plugin`() {
        writeBuildFile(
            listOf("org.jetbrains.kotlin.multiplatform", StaticAnalysis),
            """
            kotlin {
                jvm()
                sourceSets { commonTest.dependencies { implementation(kotlin("test")) } }
            }
            """.trimIndent(),
        )

        val output = runner(TaskName).buildAndFail().output

        assertTrue("libraryTargets() in the kotlin.multiplatform.library convention plugin adds it" in output, output)
    }

    @Test
    fun `fails when an Android library repeats it`() {
        writeBuildFile(
            listOf("com.embarrasdf.gradle.plugin.android.library"),
            """
            android { namespace = "com.example" }
            dependencies { testImplementation(kotlin("test")) }
            """.trimIndent(),
        )

        val output = runner(TaskName).buildAndFail().output

        assertTrue("from testImplementation. The android.library convention plugin adds it" in output, output)
    }

    @Test
    fun `fails when a JVM library repeats it`() {
        writeBuildFile(
            listOf("com.embarrasdf.gradle.plugin.jvm.library"),
            """dependencies { testImplementation(kotlin("test")) }""",
        )

        val output = runner(TaskName).buildAndFail().output

        assertTrue("from testImplementation. The jvm.library convention plugin adds it" in output, output)
    }

    @Test
    fun `allows it in modules whose convention plugin doesn't add it`() {
        writeBuildFile(
            listOf("com.embarrasdf.gradle.plugin.desktop.application"),
            """
            kotlin {
                jvm()
                sourceSets { commonTest.dependencies { implementation(kotlin("test")) } }
            }
            """.trimIndent(),
        )
        assertEquals(TaskOutcome.SUCCESS, runner(TaskName).build().task(":$TaskName")?.outcome)
    }

    @Test
    fun `runs as part of static analysis`() {
        writeBuildFile(listOf(StaticAnalysis), "")

        val result = runner("embarrasdfStaticAnalysis", "--dry-run").build()

        assertTrue(":$TaskName SKIPPED" in result.output, result.output)
    }

    private companion object {
        const val TaskName = "embarrasdfTestDependencies"
        const val Library = "com.embarrasdf.gradle.plugin.kotlin.multiplatform.library"
        const val StaticAnalysis = "com.embarrasdf.gradle.plugin.static.analysis"
    }
}
