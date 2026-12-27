import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.register
import org.jetbrains.kotlin.gradle.dsl.KotlinProjectExtension

class GenerateLibsPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        val generateLibs = target.tasks.register<GenerateLibsTask>("generateLibs") {
            libraries.set(target.provider { target.catalogLibraries() })
            outputFile.set(target.layout.buildDirectory.file("generated/kotlin/com/embarrasdf/gradle/plugin/Libs.kt"))
        }

        target.extensions.configure(KotlinProjectExtension::class.java) {
            sourceSets.named("main") {
                kotlin.srcDir(generateLibs.map { it.outputFile.get().asFile.parentFile.parentFile.parentFile })
            }
        }

        target.tasks.named("compileKotlin") {
            dependsOn(generateLibs)
        }
    }
}

private fun Project.catalogLibraries(): List<GenerateLibsTask.Library> {
    val libs = extensions.getByType(VersionCatalogsExtension::class.java).find("libs").get()
    return libs.libraryAliases.mapNotNull { alias ->
        libs.findLibrary(alias).orElse(null)?.let { provider ->
            val dep = provider.get()
            GenerateLibsTask.Library(
                alias = alias,
                group = dep.module.group,
                artifact = dep.module.name,
                version = dep.versionConstraint.requiredVersion,
            )
        }
    }
}
