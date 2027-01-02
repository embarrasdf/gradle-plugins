import com.android.build.api.dsl.LibraryExtension
import com.android.build.api.variant.LibraryAndroidComponentsExtension
import com.embarrasdf.gradle.plugin.AndroidMinSdk
import com.embarrasdf.gradle.plugin.Libs
import com.embarrasdf.gradle.plugin.configureKotlinAndroid
import com.embarrasdf.gradle.plugin.configureTests
import com.embarrasdf.gradle.plugin.disableUnnecessaryAndroidTests
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.dependencies

class AndroidLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) {
        with(target) {
            with(pluginManager) {
                apply("com.android.library")
                apply("com.embarrasdf.gradle.plugin.format")
                apply("com.embarrasdf.gradle.plugin.static.analysis")
            }
            configureTests()

            extensions.configure<LibraryExtension> {
                configureKotlinAndroid(this)
                defaultConfig.minSdk = AndroidMinSdk
                testOptions {
                    unitTests {
                        isReturnDefaultValues = true
                    }
                }
            }
            extensions.configure<LibraryAndroidComponentsExtension> {
                disableUnnecessaryAndroidTests(target)
            }
            dependencies {
                "androidTestImplementation"(Libs.androidxTestCore)
                "androidTestImplementation"(Libs.androidxTestRunner)
                "androidTestImplementation"(Libs.androidxTestExtJunit)
            }
        }
    }
}
