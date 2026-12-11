import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class KotlinMultiplatformRoomConventionPluginTest {

    @TempDir
    lateinit var projectDir: File

    @BeforeEach
    fun setup() {
        File(projectDir, "settings.gradle.kts").writeText(
            """
            dependencyResolutionManagement {
                repositories {
                    google()
                    mavenCentral()
                }
            }

            rootProject.name = "test-project"
            include(":database:api")
            include(":database:impl")
            """.trimIndent(),
        )
        File(projectDir, "gradle.properties").writeText("org.gradle.jvmargs=-Xmx2g\n")
        File(projectDir, "database/api").mkdirs()
        File(projectDir, "database/impl").mkdirs()
    }

    @Test
    fun `adds the Room compiler to the KSP configuration of each enabled target`() {
        writeBuildFile(
            "database/api",
            targets = "KotlinTarget.ANDROID, KotlinTarget.JVM, KotlinTarget.WASM",
            extra = """
                tasks.register("printKspDependencies") {
                    val kspDependencies = configurations
                        .filter { it.name.startsWith("ksp") && !it.name.contains("Test") }
                        .associate { it.name to it.dependencies.map { dep -> "${'$'}{dep.group}:${'$'}{dep.name}" } }
                    doLast {
                        kspDependencies.forEach { (name, dependencies) -> println("${'$'}name=${'$'}dependencies") }
                    }
                }
            """.trimIndent(),
        )

        val output = runner(":database:api:printKspDependencies").build().output

        assertTrue("kspAndroid=[androidx.room3:room3-compiler]" in output, output)
        assertTrue("kspJvm=[androidx.room3:room3-compiler]" in output, output)
        assertTrue("kspWasmJs=[androidx.room3:room3-compiler]" in output, output)
        assertFalse("kspIosArm64=" in output, "Expected no iOS KSP configuration in $output")
    }

    @Test
    fun `a database in one module uses entities and DAOs from another`() {
        writeApiModule()
        writeImplModule()
        writeImplTest()

        val result = runner(":database:impl:jvmTest").build()

        assertEquals(TaskOutcome.SUCCESS, result.task(":database:impl:jvmTest")?.outcome, result.output)
        val generatedDao = "build/generated/ksp/jvm/jvmMain/kotlin/test/database/api/ItemDao_Impl.kt"
        assertTrue(File(projectDir, "database/impl/$generatedDao").exists(), "Expected the DAO in :database:impl")
        assertFalse(File(projectDir, "database/api/$generatedDao").exists(), "Expected no DAO in :database:api")
        assertTrue(
            File(projectDir, "database/impl/schemas/test.database.impl.AppDatabase/1.json").exists(),
            "Expected the exported schema",
        )
    }

    @Test
    fun `configures Room in an Android-only module`() {
        writeSource(
            "database/api/build.gradle.kts",
            """
            plugins {
                id("com.embarrasdf.gradle.plugin.android.library")
                id("com.embarrasdf.gradle.plugin.kotlin.multiplatform.room")
            }

            android {
                namespace = "test.database"
            }

            dependencies {
                testImplementation(roomMultiplatform.testing)
            }
            """.trimIndent(),
        )
        writeSource(
            "database/api/src/main/kotlin/test/database/AppDatabase.kt",
            """
            package test.database

            import androidx.room3.Dao
            import androidx.room3.Database
            import androidx.room3.Entity
            import androidx.room3.Insert
            import androidx.room3.PrimaryKey
            import androidx.room3.RoomDatabase

            @Entity
            data class Item(
                @PrimaryKey val id: Long,
                val name: String,
            )

            @Dao
            interface ItemDao {
                @Insert
                suspend fun insert(item: Item)
            }

            @Database(entities = [Item::class], version = 1)
            abstract class AppDatabase : RoomDatabase() {
                abstract fun itemDao(): ItemDao
            }
            """.trimIndent(),
        )

        val result = runner(":database:api:compileDebugKotlin").build()

        assertEquals(TaskOutcome.SUCCESS, result.task(":database:api:compileDebugKotlin")?.outcome, result.output)
        val generated = File(projectDir, "database/api/build/generated/ksp/debug/kotlin/test/database")
        assertTrue(File(generated, "AppDatabase_Impl.kt").exists(), "Expected the database in $generated")
        assertTrue(File(generated, "ItemDao_Impl.kt").exists(), "Expected the DAO in $generated")
        assertTrue(
            File(projectDir, "database/api/schemas/test.database.AppDatabase/1.json").exists(),
            "Expected the exported schema",
        )
    }

    private fun writeApiModule() {
        writeBuildFile("database/api", targets = "KotlinTarget.ANDROID, KotlinTarget.JVM")
        writeSource(
            "database/api/src/commonMain/kotlin/test/database/api/Item.kt",
            """
            package test.database.api

            import androidx.room3.Dao
            import androidx.room3.Entity
            import androidx.room3.Insert
            import androidx.room3.PrimaryKey
            import androidx.room3.Query

            @Entity
            data class Item(
                @PrimaryKey val id: Long,
                val name: String,
            )

            @Dao
            interface ItemDao {
                @Insert
                suspend fun insert(item: Item)

                @Query("SELECT * FROM Item ORDER BY id")
                suspend fun getAll(): List<Item>
            }
            """.trimIndent(),
        )
    }

    private fun writeImplModule() {
        writeBuildFile(
            "database/impl",
            targets = "KotlinTarget.ANDROID, KotlinTarget.JVM",
            extra = """
                kotlin {
                    sourceSets.commonMain.dependencies {
                        api(project(":database:api"))
                    }
                }
            """.trimIndent(),
        )
        writeSource(
            "database/impl/src/commonMain/kotlin/test/database/impl/AppDatabase.kt",
            """
            package test.database.impl

            import androidx.room3.ConstructedBy
            import androidx.room3.Database
            import androidx.room3.RoomDatabase
            import androidx.room3.RoomDatabaseConstructor
            import test.database.api.Item
            import test.database.api.ItemDao

            @Database(entities = [Item::class], version = 1)
            @ConstructedBy(AppDatabaseConstructor::class)
            abstract class AppDatabase : RoomDatabase() {
                abstract fun itemDao(): ItemDao
            }

            @Suppress("KotlinNoActualForExpect")
            expect object AppDatabaseConstructor : RoomDatabaseConstructor<AppDatabase> {
                override fun initialize(): AppDatabase
            }
            """.trimIndent(),
        )
    }

    private fun writeImplTest() {
        writeSource(
            "database/impl/src/jvmTest/kotlin/test/database/impl/AppDatabaseTest.kt",
            """
            package test.database.impl

            import androidx.room3.Room
            import androidx.sqlite.driver.bundled.BundledSQLiteDriver
            import kotlinx.coroutines.runBlocking
            import test.database.api.Item
            import kotlin.test.Test
            import kotlin.test.assertEquals

            class AppDatabaseTest {
                @Test
                fun insertsAndReadsItems() = runBlocking {
                    val database = Room.inMemoryDatabaseBuilder<AppDatabase>()
                        .setDriver(BundledSQLiteDriver())
                        .build()

                    database.itemDao().insert(Item(id = 1, name = "First"))
                    database.itemDao().insert(Item(id = 2, name = "Second"))

                    assertEquals(
                        listOf(Item(id = 1, name = "First"), Item(id = 2, name = "Second")),
                        database.itemDao().getAll(),
                    )
                    database.close()
                }
            }
            """.trimIndent(),
        )
    }

    private fun writeBuildFile(
        path: String,
        targets: String,
        extra: String = "",
    ) {
        val name = path.substringAfterLast('/')
        writeSource(
            "$path/build.gradle.kts",
            """
            plugins {
                id("com.embarrasdf.gradle.plugin.kotlin.multiplatform.library")
                id("com.embarrasdf.gradle.plugin.kotlin.multiplatform.room")
            }

            libraryTargets(
                androidNamespace = "test.database.$name",
                iosFrameworkBaseName = "Database",
                targets = setOf($targets),
            )

            """.trimIndent() + extra,
        )
    }

    private fun writeSource(
        path: String,
        content: String,
    ) {
        File(projectDir, path).apply {
            parentFile.mkdirs()
            writeText(content)
        }
    }

    private fun runner(vararg arguments: String) = GradleRunner.create()
        .withProjectDir(projectDir)
        .withArguments(*arguments, "--stacktrace")
        .withPluginClasspath()
}
