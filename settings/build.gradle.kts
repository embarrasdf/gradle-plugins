import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Kept apart from :plugins and free of dependencies. A settings plugin's jar
// goes on the settings classpath, which every project's classpath inherits; if
// it carried the convention plugins, the published ones would shadow those
// built from ../gradle-plugins.
plugins {
    `java-gradle-plugin`
    `kotlin-dsl`
    alias(embarrasdfPluginLibs.plugins.maven.publish)
    alias(embarrasdfPluginLibs.plugins.embarrasdf.static.analysis)
}

group = "com.embarrasdf.gradle.plugin"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

dependencies {
    testImplementation(embarrasdfPluginLibs.junit.jupiter)
    testImplementation(embarrasdfPluginLibs.junit.platform.launcher)
    testImplementation(gradleTestKit())
}

tasks {
    processResources {
        // This repo's own daemon JVM criteria are the ones every repo gets.
        from(rootProject.file("gradle/gradle-daemon-jvm.properties")) {
            into("com/embarrasdf/gradle/plugin/settings")
        }
    }

    validatePlugins {
        enableStricterValidation = true
        failOnWarning = true
    }

    test {
        useJUnitPlatform()
        // SharedPropertiesTest checks this repo's own copy.
        inputs.file(rootProject.file("gradle.properties")).withPathSensitivity(PathSensitivity.NONE)
    }
}

gradlePlugin {
    plugins {
        register("settings") {
            id = "com.embarrasdf.gradle.plugin.settings"
            implementationClass = "SettingsConventionPlugin"
        }
    }
}
