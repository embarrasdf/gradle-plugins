import com.embarrasdf.gradle.plugin.NativeHostTarget
import com.embarrasdf.gradle.plugin.addToWarmCachesTask
import com.embarrasdf.gradle.plugin.configureKotlin
import com.embarrasdf.gradle.plugin.registerTestTasks
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.tasks.Copy
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.invoke
import org.gradle.kotlin.dsl.register
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

/**
 * Configures a Kotlin Multiplatform CLI application module built as host-native executables.
 *
 * Example usage:
 * ```kotlin
 * plugins {
 *     id(libs.plugins.embarrasdf.cli.application.get().pluginId)
 * }
 *
 * cliAppTarget(
 *     baseName = "harness-cli",
 *     entryPoint = "com.embarrasdf.harness.cli.main",
 * )
 * ```
 */
class CliApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        with(pluginManager) {
            apply("org.jetbrains.kotlin.multiplatform")
            apply("com.embarrasdf.gradle.plugin.format")
            apply("com.embarrasdf.gradle.plugin.static.analysis")
        }
        configureKotlin()
        registerTestTasks()
        addToWarmCachesTask(NativeHostTarget.current().linkReleaseTaskName)
    }
}

fun Project.cliAppTarget(
    baseName: String,
    entryPoint: String,
    installDir: String = "tools",
    installTaskName: String = "installCli",
) {
    extensions.configure<KotlinMultiplatformExtension> {
        listOf(
            linuxX64(),
            linuxArm64(),
            macosArm64(),
        ).forEach { target ->
            target.binaries {
                executable {
                    this.baseName = baseName
                    this.entryPoint = entryPoint
                }
            }
        }

        compilerOptions {
            optIn.add("kotlin.time.ExperimentalTime")
            optIn.add("kotlinx.cinterop.ExperimentalForeignApi")
        }

        sourceSets {
            commonTest {
                dependencies {
                    implementation(kotlin("test"))
                }
            }
        }
    }

    val hostTarget = NativeHostTarget.current()
    tasks.register<Copy>(installTaskName) {
        group = "distribution"
        description = "Builds the $baseName CLI executable for the current host and installs it into $installDir/."
        dependsOn(hostTarget.linkReleaseTaskName)
        from(layout.buildDirectory.file("bin/${hostTarget.dirName}/releaseExecutable/$baseName.kexe"))
        into(rootProject.layout.projectDirectory.dir(installDir))
        rename { baseName }
        filePermissions {
            unix("rwxr-xr-x")
        }
    }
}
