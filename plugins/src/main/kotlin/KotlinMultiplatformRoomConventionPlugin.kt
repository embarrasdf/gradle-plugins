import androidx.room3.gradle.RoomExtension
import com.embarrasdf.gradle.plugin.Libs
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.jetbrains.kotlin.gradle.dsl.KotlinMultiplatformExtension
import org.jetbrains.kotlin.gradle.plugin.KotlinPlatformType

// Source sets that get the bundled SQLite driver. The web has its own driver, so the bundled one,
// which has no web variant, can't go in commonMain.
private val BundledSqliteSourceSets = setOf("androidMain", "jvmMain", "iosMain")
private const val WebSqliteSourceSet = "wasmJsMain"

/**
 * Configures Room 3 (`androidx.room3`) in a Kotlin Multiplatform module, for every target
 * the module enables, the web included.
 *
 * Apply it after `com.embarrasdf.gradle.plugin.kotlin.multiplatform.library`:
 * ```kotlin
 * plugins {
 *     id("com.embarrasdf.gradle.plugin.kotlin.multiplatform.library")
 *     id("com.embarrasdf.gradle.plugin.kotlin.multiplatform.room")
 * }
 *
 * kotlin {
 *     libraryTargets(
 *         androidNamespace = "com.embarrasdf.database",
 *         iosFrameworkBaseName = "Database",
 *     )
 * }
 * ```
 *
 * It applies the Room 3 Gradle plugin and KSP, and:
 * - sets the schema directory to `schemas/`, which auto-migrations need. Commit it.
 * - adds `room3-runtime` to `commonMain` as an `api` dependency, so modules that use the
 *   database also see `RoomDatabase` and the SQLite driver types.
 * - adds the bundled SQLite driver (`BundledSQLiteDriver`) to `androidMain`, `jvmMain` and
 *   `iosMain`. It has no web variant, so it can't go in `commonMain`.
 * - adds the web driver (`WebWorkerSQLiteDriver`) to `wasmJsMain`, with `kotlinx-browser` for
 *   the `Worker` it takes.
 * - adds the Room compiler to the KSP configuration of each target the module enables, such as
 *   `kspAndroid`, `kspJvm`, `kspIosArm64`, `kspIosSimulatorArm64` and `kspWasmJs`. Targets
 *   turned off with `libraryTargets(targets = ...)` or local.properties get no compiler.
 *
 * Room 3 only generates Kotlin, so it has no `room.generateKotlin` option to set.
 *
 * Pick the driver per platform, since the web needs its own:
 * ```kotlin
 * // commonMain
 * expect fun sqliteDriver(): SQLiteDriver
 *
 * // androidMain, jvmMain and iosMain
 * actual fun sqliteDriver(): SQLiteDriver = BundledSQLiteDriver()
 *
 * // wasmJsMain
 * actual fun sqliteDriver(): SQLiteDriver = WebWorkerSQLiteDriver(createWorker())
 *
 * private fun createWorker(): Worker =
 *     js("""new Worker(new URL("sqlite-web-worker/worker.js", import.meta.url))""")
 * ```
 *
 * ## The web
 * Room supports the wasmJs target from Room 3.0, and `androidx.sqlite` from 2.7.0. Room 2.x
 * has no web target. On the web:
 * - DAO functions must be `suspend`, or return a reactive type such as `Flow`. Room enforces
 *   this for every non-Android target, so write DAOs this way in `commonMain`.
 * - `WebWorkerSQLiteDriver` talks to a web worker that runs SQLite's wasm build and stores the
 *   database in the Origin Private File System. androidx.sqlite doesn't ship the worker yet, so
 *   the web app provides one: a small npm package with a `worker.js` that depends on
 *   `@sqlite.org/sqlite-wasm`, added with `implementation(npm("sqlite-web-worker", file(...)))`.
 *   See https://developer.android.com/jetpack/androidx/releases/room3#3.0.0-alpha01 and
 *   https://github.com/danysantiago/room-web-demo.
 *
 * ## Entities and DAOs in another module
 * A `@Database` can list entities and DAOs that a dependency module declares, such as a
 * `:database:api` module used by a `:database:impl` module. Both modules apply this plugin.
 * KSP in the module that declares the `@Database` generates the DAO implementations there, for
 * every target. The dependency module only needs the Room annotations, and KSP generates nothing
 * in it.
 */
class KotlinMultiplatformRoomConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        with(pluginManager) {
            apply("androidx.room3")
            apply("com.google.devtools.ksp")
        }

        extensions.configure<RoomExtension> {
            // The schemas directory contains a schema file for each version of the Room database.
            // This is required to enable Room auto migrations.
            // See https://developer.android.com/reference/kotlin/androidx/room3/AutoMigration.
            schemaDirectory("$projectDir/schemas")
        }

        pluginManager.withPlugin("org.jetbrains.kotlin.multiplatform") {
            configureRoom(extensions.getByType<KotlinMultiplatformExtension>())
        }
    }
}

private fun Project.configureRoom(kotlin: KotlinMultiplatformExtension) {
    kotlin.sourceSets.named("commonMain") {
        dependencies {
            api(Libs.room3Runtime)
        }
    }
    kotlin.sourceSets.matching { it.name in BundledSqliteSourceSets }.configureEach {
        dependencies {
            implementation(Libs.sqliteBundled)
        }
    }
    kotlin.sourceSets.matching { it.name == WebSqliteSourceSet }.configureEach {
        dependencies {
            implementation(Libs.sqliteWeb)
            // WebWorkerSQLiteDriver takes an org.w3c.dom.Worker, which sqlite-web only has at runtime.
            implementation(Libs.kotlinxBrowser)
        }
    }

    // Targets are added after this plugin is applied, by libraryTargets, and KSP adds a
    // configuration for each one, so both are matched lazily.
    kotlin.targets.matching { it.platformType != KotlinPlatformType.common }.configureEach {
        val kspConfigurationName = "ksp${name.replaceFirstChar(Char::uppercaseChar)}"
        configurations.matching { configuration -> configuration.name == kspConfigurationName }.configureEach {
            dependencies.add(project.dependencies.create(Libs.room3Compiler))
        }
    }
}
