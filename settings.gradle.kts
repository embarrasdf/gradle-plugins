pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    // Finds the JDK download URLs that updateDaemonJvm writes to gradle-daemon-jvm.properties.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_PROJECT)
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    versionCatalogs {
        create("embarrasdfPluginLibs") {
            from(files("gradle/libs.versions.toml"))
        }
    }
}

rootProject.name = "gradle-plugins"

include(":plugins")
include(":settings")
