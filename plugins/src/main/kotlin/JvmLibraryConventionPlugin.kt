import com.embarrasdf.gradle.plugin.configureKotlinJvm
import com.embarrasdf.gradle.plugin.registerTestTasks
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.kotlin

class JvmLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            with(pluginManager) {
                apply("org.jetbrains.kotlin.jvm")
                apply("com.embarrasdf.gradle.plugin.format")
                apply("com.embarrasdf.gradle.plugin.static.analysis")
            }
            configureKotlinJvm()
            registerTestTasks()
            dependencies {
                "testImplementation"(kotlin("test"))
            }
        }
    }
}
