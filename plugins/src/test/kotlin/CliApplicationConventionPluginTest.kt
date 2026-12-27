import com.embarrasdf.gradle.plugin.NativeHostTarget
import org.gradle.testkit.runner.GradleRunner
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class CliApplicationConventionPluginTest {

    @TempDir
    lateinit var projectDir: File

    @Test
    fun `NativeHostTarget detects Linux x64, Linux arm64, and macOS arm64`() {
        assertEquals(
            NativeHostTarget.LINUX_X64,
            NativeHostTarget.current(osName = "Linux", osArch = "amd64"),
        )
        assertEquals(
            NativeHostTarget.LINUX_ARM64,
            NativeHostTarget.current(osName = "Linux", osArch = "aarch64"),
        )
        assertEquals(
            NativeHostTarget.MACOS_ARM64,
            NativeHostTarget.current(osName = "Mac OS X", osArch = "aarch64"),
        )
    }

    @Test
    fun `cli application plugin wires host native tests, warm caches, and installCli`() {
        setupCliAndModelProject()
        val host = NativeHostTarget.current()

        val result = GradleRunner.create()
            .withProjectDir(projectDir)
            .withArguments(":model:printWiring", ":cli:printWiring")
            .withPluginClasspath()
            .build()
        val output = result.output

        assertTrue("model.hasAndroidPlugin=false" in output, output)
        assertTrue("model.targets=[jvm, linuxArm64, linuxX64, macosArm64]" in output, output)
        assertTrue("model.embarrasdfTest=jvmTest" in output, output)
        if (host.isLinux) {
            assertTrue("cli.embarrasdfTest=${host.testTaskName}" in output, output)
            assertTrue("model.embarrasdfTestNative=${host.testTaskName}" in output, output)
        }
        assertTrue("cli.embarrasdfTestApple=macosArm64Test" in output, output)
        assertTrue("cli.warmCachesHasLink=true" in output, output)
        assertTrue("cli.installCliHasLink=true" in output, output)
        assertFalse("cli.hasAndroidPlugin=true" in output, output)
    }

    private fun setupCliAndModelProject() {
        File(projectDir, "settings.gradle.kts").writeText(
            """
            rootProject.name = "test-cli-project"
            include(":model")
            include(":cli")
            """.trimIndent(),
        )
        File(projectDir, "gradle.properties").writeText("kotlin.native.ignoreDisabledTargets=true\n")
        writeModelModule()
        writeCliModule()
    }

    private fun writeModelModule() {
        File(projectDir, "model").mkdirs()
        File(projectDir, "model/build.gradle.kts").writeText(
            """
            plugins {
                id("com.embarrasdf.gradle.plugin.kotlin.multiplatform.library")
            }

            libraryTargets(
                targets = setOf(KotlinTarget.JVM) + DesktopNativeTargets,
            )

            tasks.register("printWiring") {
                val hasAndroid = pluginManager.hasPlugin("com.android.kotlin.multiplatform.library")
                val targetNames = kotlin.targets.map { it.name }.filter { it != "metadata" }.sorted()
                val testDeps = tasks.named("embarrasdfTest").get().taskDependencies.getDependencies(null).map { it.name }
                doLast {
                    println("model.hasAndroidPlugin=${'$'}hasAndroid")
                    println("model.targets=${'$'}targetNames")
                    println("model.embarrasdfTest=${'$'}{testDeps.firstOrNull { it == "jvmTest" }}")
                    println("model.embarrasdfTestNative=${'$'}{testDeps.firstOrNull { it.endsWith("Test") && it != "jvmTest" }}")
                }
            }
            """.trimIndent(),
        )
    }

    private fun writeCliModule() {
        File(projectDir, "cli").mkdirs()
        File(projectDir, "cli/build.gradle.kts").writeText(
            """
            import com.embarrasdf.gradle.plugin.NativeHostTarget

            plugins {
                id("com.embarrasdf.gradle.plugin.cli.application")
            }

            cliAppTarget(
                baseName = "demo-cli",
                entryPoint = "com.embarrasdf.demo.main",
            )

            tasks.register("printWiring") {
                val host = NativeHostTarget.current()
                val hasAndroid = pluginManager.hasPlugin("com.android.kotlin.multiplatform.library")
                val testDeps = tasks.named("embarrasdfTest").get().taskDependencies.getDependencies(null).map { it.name }
                val appleDeps = tasks.named("embarrasdfTestApple").get().taskDependencies.getDependencies(null).map { it.name }
                val warmDeps = tasks.named("embarrasdfWarmCaches").get().taskDependencies.getDependencies(null).map { it.name }
                val installDeps = tasks.named("installCli").get().taskDependencies.getDependencies(null).map { it.name }
                doLast {
                    println("cli.hasAndroidPlugin=${'$'}hasAndroid")
                    println("cli.embarrasdfTest=${'$'}{testDeps.firstOrNull { it == host.testTaskName }}")
                    println("cli.embarrasdfTestApple=${'$'}{appleDeps.firstOrNull { it == "macosArm64Test" }}")
                    println("cli.warmCachesHasLink=${'$'}{host.linkReleaseTaskName in warmDeps}")
                    println("cli.installCliHasLink=${'$'}{host.linkReleaseTaskName in installDeps}")
                }
            }
            """.trimIndent(),
        )
    }
}
