package com.embarrasdf.gradle.plugin

import org.gradle.api.Project
import org.gradle.kotlin.dsl.kotlin

private const val MultiplatformPlugin = "org.jetbrains.kotlin.multiplatform"
private const val AndroidLibraryPlugin = "com.android.library"
private const val JvmPlugin = "org.jetbrains.kotlin.jvm"

/**
 * Registers the shared test tasks with [registerTestTasks], and adds kotlin.test to the module's tests.
 * Call it after applying the module's Kotlin or Android plugin, which decides where kotlin.test goes.
 *
 * [TestDependenciesTask] fails if a build file repeats what this adds.
 */
internal fun Project.configureTests() {
    registerTestTasks()

    pluginManager.withPlugin(MultiplatformPlugin) {
        dependencies.add("commonTestImplementation", dependencies.kotlin("test"))
    }
    pluginManager.withPlugin(AndroidLibraryPlugin) {
        dependencies.add("testImplementation", dependencies.kotlin("test-junit"))
        dependencies.add("androidTestImplementation", dependencies.kotlin("test"))
    }
    pluginManager.withPlugin(JvmPlugin) {
        dependencies.add("testImplementation", dependencies.kotlin("test"))
    }
}
