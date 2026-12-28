import com.embarrasdf.gradle.plugin.TestDependencyAnalyzer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TestDependencyAnalyzerTest {

    private val analyzer = TestDependencyAnalyzer(
        provided = mapOf(
            "commonTest" to setOf("test"),
            "jvmTest" to setOf("test"),
            "commonTestImplementation" to setOf("test"),
            "testImplementation" to setOf("test", "test-junit"),
        ),
        accessors = mapOf("libs.kotlin.test" to "test", "libs.kotlin.test.junit" to "test-junit"),
    )

    private fun places(script: String) = analyzer.analyze(script).map { it.place }

    @Test
    fun `reports every way to configure a source set`() {
        val scripts = listOf(
            """kotlin { sourceSets { commonTest.dependencies { implementation(kotlin("test")) } } }""",
            """kotlin { sourceSets { commonTest { dependencies { implementation(kotlin("test")) } } } }""",
            """kotlin.sourceSets.commonTest.dependencies { implementation(kotlin("test")) }""",
            """kotlin { sourceSets { val commonTest by getting { dependencies { api(kotlin("test")) } } } }""",
            """kotlin { sourceSets { getByName("commonTest").dependencies { implementation(kotlin("test")) } } }""",
            """kotlin { sourceSets { named("commonTest") { dependencies { implementation(kotlin("test")) } } } }""",
        )
        scripts.forEach { assertEquals(listOf("commonTest"), places(it), it) }
    }

    @Test
    fun `reports configurations`() {
        assertEquals(
            listOf("testImplementation", "testImplementation", "testImplementation", "commonTestImplementation"),
            places(
                """
                dependencies {
                    testImplementation(kotlin("test"))
                    "testImplementation"(kotlin("test-junit"))
                    add("testImplementation", kotlin("test"))
                    commonTestImplementation(kotlin("test"))
                }
                """.trimIndent(),
            ),
        )
    }

    @Test
    fun `reports version catalog accessors`() {
        val findings = analyzer.analyze(
            """
            dependencies {
                testImplementation(libs.kotlin.test)
                testImplementation(libs.kotlin.test.asProvider())
                testImplementation(libs.kotlin.test.junit)
                testImplementation(libs.kotlin.test.junit5)
                testImplementation(libs.kotlinx.coroutines.test)
            }
            """.trimIndent(),
        )

        assertEquals(listOf("test", "test", "test-junit"), findings.map { it.library })
        assertEquals(listOf(2 to 24, 3 to 24, 4 to 24), findings.map { it.line to it.column })
    }

    @Test
    fun `allows kotlin test where no plugin adds it, and other libraries`() {
        val script =
            """
            plugins { kotlin("multiplatform") }
            kotlin {
                sourceSets {
                    commonMain.dependencies { api(kotlin("test")) }
                    commonTest.dependencies {
                        // implementation(kotlin("test"))
                        implementation(kotlin("reflect"))
                        implementation(kotlin("test-junit5"))
                        implementation(projects.model.testFixtures)
                    }
                    named("androidDeviceTest").dependencies { implementation(kotlin("test")) }
                }
            }
            dependencies { implementation(kotlin("test")) }
            """.trimIndent()

        assertEquals(emptyList<String>(), places(script))
    }
}
