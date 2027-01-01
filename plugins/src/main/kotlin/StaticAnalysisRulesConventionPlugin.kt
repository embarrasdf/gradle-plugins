import com.embarrasdf.gradle.plugin.Libs
import org.gradle.api.Plugin
import org.gradle.api.Project

/**
 * Configures a JVM module that holds a repo's own static analysis rules, and runs them as part of
 * `embarrasdfStaticAnalysis` in every other module. Apply it to one module, which then needs no build
 * configuration of its own:
 * ```kotlin
 * plugins {
 *     alias(libs.plugins.embarrasdf.static.analysis.rules)
 * }
 * ```
 *
 * The rules are written against detekt's API, which this plugin adds at the version that
 * [StaticAnalysisConventionPlugin] runs, so that the repo's build files and version catalog don't
 * depend on detekt. The module registers them in a `dev.detekt.api.RuleSetProvider` service file, and
 * turns each one on in `src/main/resources/config/config.yml`.
 *
 * Rules that any repo could use belong in gradle-plugins instead.
 */
class StaticAnalysisRulesConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            pluginManager.apply("com.embarrasdf.gradle.plugin.jvm.library")
            dependencies.add("compileOnly", Libs.detektApi)
            dependencies.add("testImplementation", Libs.detektApi)
            dependencies.add("testImplementation", Libs.detektTest)
            addRulesToOtherProjects()
        }
    }

    private fun Project.addRulesToOtherProjects() {
        val rules = this
        rootProject.allprojects.filter { it != rules }.forEach { project ->
            project.pluginManager.withPlugin("com.embarrasdf.gradle.plugin.static.analysis") {
                project.dependencies.add("detektPlugins", rules)
            }
        }
    }
}
