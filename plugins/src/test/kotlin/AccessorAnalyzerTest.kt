import com.embarrasdf.gradle.plugin.AccessorAnalyzer
import com.embarrasdf.gradle.plugin.AccessorRule
import com.embarrasdf.gradle.plugin.AccessorRule.DependencyCoordinateString
import com.embarrasdf.gradle.plugin.AccessorRule.ProjectPathString
import com.embarrasdf.gradle.plugin.projectAccessor
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AccessorAnalyzerTest {

    private val projects = listOf(":", ":app", ":app:cli", ":app:baseline-profile", ":data", ":data:api")
        .associateWith { projectAccessor(it, rootName = "my-repo") }

    private fun analyze(script: String) = AccessorAnalyzer(projects).analyze(script)

    private fun assertRules(
        script: String,
        vararg expected: AccessorRule,
    ) {
        assertEquals(expected.toList(), analyze(script).map { it.rule }, script)
    }

    @Test
    fun `accessor names match the ones Gradle generates`() {
        assertEquals("projects.app.baselineProfile", projects[":app:baseline-profile"])
        assertEquals("projects.myRepo", projects[":"])
    }

    @Test
    fun `reports project calls with a path string`() {
        assertRules("""dependencies { api(project(":data:api")) }""", ProjectPathString)
        assertRules("""dependencies { api(project(path = ":data:api", configuration = "x")) }""", ProjectPathString)
        assertRules("""dependencies { api(project(mapOf("path" to ":data:api"))) }""", ProjectPathString)
        assertRules("""dependencies { api(project(":")) }""", ProjectPathString)
        assertRules("""kotlin { commonMain.dependencies { api(project(":data:${'$'}name")) } }""", ProjectPathString)
        assertRules("""evaluationDependsOn(":unknown")""", ProjectPathString)
        assertRules("dependencies { api(project(\"\"\":data:api\"\"\")) }", ProjectPathString)
    }

    @Test
    fun `reports project paths in other strings`() {
        assertRules("""targetProjectPath = ":app"""", ProjectPathString)
        assertRules("""tasks.register("all") { dependsOn(":app:cli:test") }""", ProjectPathString)
        assertRules("""dependsOn(":app:cli:${'$'}{host}Test")""", ProjectPathString)
        assertRules("""val path = "${'$'}{project(":app").path}:test"""", ProjectPathString)
    }

    @Test
    fun `reports coordinate strings in dependencies`() {
        assertRules("""dependencies { implementation("com.example:lib:1.0") }""", DependencyCoordinateString)
        assertRules("""dependencies { implementation(platform("com.example:bom:1.0")) }""", DependencyCoordinateString)
        assertRules("""dependencies { implementation("com.example:lib:${'$'}version") }""", DependencyCoordinateString)
        assertRules("""dependencies { "implementation"("com.example:lib") { } }""", DependencyCoordinateString)
        assertRules("""dependencies.constraints { add("api", "com.example:lib") { } }""", DependencyCoordinateString)
        assertRules("""dependencies.add("api", "com.example:lib")""", DependencyCoordinateString)
    }

    @Test
    fun `allows accessors`() {
        assertRules(
            """
            dependencies {
                api(projects.data.api)
                implementation(libs.example.lib)
            }
            targetProjectPath = projects.app.path
            tasks.register("all") { dependsOn("${'$'}{projects.app.cli.path}:test") }
            project(projects.app.path).tasks
            """,
        )
    }

    @Test
    fun `allows strings that no accessor can replace`() {
        // Tasks of an included build and of the root project.
        assertRules("""gradle.includedBuild("logic").task(":data:test")""")
        assertRules("""dependsOn(":app")""")
        // Only starts with the same characters as a project.
        assertRules("""val name = ":application"""")
        assertRules("""val image = "ubuntu:latest"""")
        assertRules("""repositories { maven("https://example.com:80/maven") }""")
        assertRules("""dependencies { implementation(libs.a) { because("x:y") } }""")
        assertRules("""dependencies { api(projects.data) { capabilities { requireCapability("a:b") } } }""")
    }

    @Test
    fun `ignores comments and code after quote characters`() {
        assertRules(
            """
            // project(":app")
            /* outer /* project(":app") */ project(":app") */
            val quote = '"' // project(":app")
            val escaped = "\"" // project(":app")
            """,
        )
    }

    @Test
    fun `points to the string and names the accessor`() {
        val finding = analyze("plugins {}\n\nval p = \":app:baseline-profile:run\"").single()

        assertEquals(3 to 9, finding.line to finding.column)
        assertTrue("\"\${projects.app.baselineProfile.path}:run\"" in finding.message, finding.message)
    }
}
