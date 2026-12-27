import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryExtension
import com.embarrasdf.gradle.plugin.AndroidLibraryTargetConfiguration
import com.embarrasdf.gradle.plugin.IosFrameworkConfiguration
import com.embarrasdf.gradle.plugin.IosLibraryTargetConfiguration
import com.embarrasdf.gradle.plugin.configure
import com.embarrasdf.gradle.plugin.configureBrowserTests
import com.embarrasdf.gradle.plugin.configureKotlin
import com.embarrasdf.gradle.plugin.configureKotlinMultiplatformAndroidLibrary
import com.embarrasdf.gradle.plugin.registerTestTasks
import com.embarrasdf.gradle.plugin.useNpmForKotlinWeb
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.plugins.ExtensionAware
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.invoke
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension

enum class KotlinTarget {
    ANDROID,
    JVM,
    IOS,
    WASM,
    LINUX_X64,
    LINUX_ARM64,
    MACOS_ARM64,
}

val DefaultLibraryTargets: Set<KotlinTarget> = setOf(
    KotlinTarget.ANDROID,
    KotlinTarget.JVM,
    KotlinTarget.IOS,
    KotlinTarget.WASM,
)

val DesktopNativeTargets: Set<KotlinTarget> = setOf(
    KotlinTarget.LINUX_X64,
    KotlinTarget.LINUX_ARM64,
    KotlinTarget.MACOS_ARM64,
)

/**
 * Configure a Kotlin multiplatform library project.
 *
 * Example usage:
 * ```kotlin
 * kotlin {
 *     libraryTargets(
 *         androidNamespace = "com.embarrasdf.library",
 *         iosFrameworkBaseName = "MyLibrary",
 *     )
 * ...
 * }
 * ```
 *
 * For non-Android/non-iOS libraries (such as shared CLI/JVM models):
 * ```kotlin
 * kotlin {
 *     libraryTargets(
 *         targets = setOf(KotlinTarget.JVM) + DesktopNativeTargets,
 *     )
 * }
 * ```
 *
 * Or override defaults via local.properties:
 * ```
 * kotlin.target.android=true
 * kotlin.target.ios=false
 * ```
 *
 * Defaults to [DefaultLibraryTargets] if not specified.
 */
class KotlinMultiplatformLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        useNpmForKotlinWeb()

        with(pluginManager) {
            apply("org.jetbrains.kotlin.multiplatform")
            apply("com.embarrasdf.gradle.plugin.format")
            apply("com.embarrasdf.gradle.plugin.static.analysis")
        }

        configureKotlin()
        registerTestTasks()
    }
}

fun Project.libraryTargets(
    androidNamespace: String,
    iosFrameworkBaseName: String,
    iosFrameworkIsStatic: Boolean = true,
    targets: Set<KotlinTarget>? = null,
) {
    libraryTargets(
        androidConfiguration = AndroidLibraryTargetConfiguration(
            namespace = androidNamespace,
        ),
        iosConfiguration = IosLibraryTargetConfiguration(
            framework = IosFrameworkConfiguration(
                baseName = iosFrameworkBaseName,
                isStatic = iosFrameworkIsStatic,
            ),
        ),
        targets = targets,
    )
}

fun Project.libraryTargets(
    androidConfiguration: AndroidLibraryTargetConfiguration? = null,
    iosConfiguration: IosLibraryTargetConfiguration? = null,
    targets: Set<KotlinTarget>? = null,
) {
    val enabledTargets = targets ?: loadTargetsFromProperties()

    if (KotlinTarget.ANDROID in enabledTargets) {
        pluginManager.apply("com.android.kotlin.multiplatform.library")
    }

    extensions.configure<KotlinMultiplatformExtension> {
        applyDefaultHierarchyTemplate()

        configureAndroidAndJvmTargets(
            enabledTargets = enabledTargets,
            androidConfiguration = androidConfiguration,
        )
        configureAppleAndNativeTargets(
            enabledTargets = enabledTargets,
            iosConfiguration = iosConfiguration,
        )
        configureWebTarget(enabledTargets = enabledTargets)

        sourceSets {
            commonTest {
                dependencies {
                    implementation(kotlin("test"))
                }
            }
        }
    }
}

private fun Project.configureAndroidAndJvmTargets(
    enabledTargets: Set<KotlinTarget>,
    androidConfiguration: AndroidLibraryTargetConfiguration?,
) {
    extensions.configure<KotlinMultiplatformExtension> {
        if (KotlinTarget.ANDROID in enabledTargets) {
            val config = requireNotNull(androidConfiguration) {
                "androidConfiguration is required when KotlinTarget.ANDROID is enabled."
            }
            val androidLibrary = (this as ExtensionAware).extensions
                .getByType<KotlinMultiplatformAndroidLibraryExtension>()
            configureKotlinMultiplatformAndroidLibrary(
                androidLibraryExtension = androidLibrary,
                configuration = config,
            )
        }

        if (KotlinTarget.JVM in enabledTargets) {
            jvm()
        }
    }
}

private fun Project.configureAppleAndNativeTargets(
    enabledTargets: Set<KotlinTarget>,
    iosConfiguration: IosLibraryTargetConfiguration?,
) {
    extensions.configure<KotlinMultiplatformExtension> {
        if (KotlinTarget.IOS in enabledTargets) {
            val iosFrameworkConfiguration = requireNotNull(iosConfiguration) {
                "iosConfiguration is required when KotlinTarget.IOS is enabled."
            }.framework
            iosArm64 {
                binaries.framework {
                    configure(iosFrameworkConfiguration)
                }
            }
            iosSimulatorArm64 {
                binaries.framework {
                    configure(iosFrameworkConfiguration)
                }
            }
        }

        if (KotlinTarget.LINUX_X64 in enabledTargets) {
            linuxX64()
        }
        if (KotlinTarget.LINUX_ARM64 in enabledTargets) {
            linuxArm64()
        }
        if (KotlinTarget.MACOS_ARM64 in enabledTargets) {
            macosArm64()
        }
    }
}

private fun Project.configureWebTarget(enabledTargets: Set<KotlinTarget>) {
    if (KotlinTarget.WASM !in enabledTargets) return
    extensions.configure<KotlinMultiplatformExtension> {
        @OptIn(ExperimentalWasmDsl::class)
        wasmJs {
            browser {
                configureBrowserTests()
            }
            binaries.executable()
        }
    }
}

private fun Project.loadTargetsFromProperties(): Set<KotlinTarget> {
    val localPropsFile = rootProject.file("local.properties")
    if (!localPropsFile.exists()) {
        return DefaultLibraryTargets
    }

    val localProps = java.util.Properties()
    localPropsFile.inputStream().use { localProps.load(it) }

    // Start with default targets, remove explicitly disabled ones
    return DefaultLibraryTargets.toMutableSet().apply {
        if (localProps.getProperty("kotlin.target.android") == "false") remove(KotlinTarget.ANDROID)
        if (localProps.getProperty("kotlin.target.jvm") == "false") remove(KotlinTarget.JVM)
        if (localProps.getProperty("kotlin.target.ios") == "false") remove(KotlinTarget.IOS)
        if (localProps.getProperty("kotlin.target.wasm") == "false") remove(KotlinTarget.WASM)
    }
}
