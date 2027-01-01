# gradle-plugins

Convention plugins for the embarrasdf Kotlin Multiplatform repos, published to
Maven Central as `com.embarrasdf.gradle.plugin:plugins`.

## Working on these plugins from another repo

Repos apply the settings plugin in their `settings.gradle.kts`:

```kotlin
plugins {
    id("com.embarrasdf.gradle.plugin.settings") version "<version>"
}
```

With a gradle-plugins checkout beside the repo, add `includeGradlePlugins=true`
to the repo's `local.properties` and it builds against these plugins from source.
Without that line it uses the published plugins, the same ones its CI uses.

## CI tasks

The convention plugins register the same tasks in every repo, so the shared
workflows in [embarrasdf/devops](https://github.com/embarrasdf/devops) can run
one command everywhere:

| Task | Runs |
| --- | --- |
| `embarrasdfTest` | JVM, Android unit (debug), Linux native, and browser tests |
| `embarrasdfTestApple` | iOS simulator and macOS native tests |
| `embarrasdfWarmCaches` | Builds what `embarrasdfTest` needs without running the tests, plus the Android (debug), CLI, desktop and web apps, to fill the Gradle caches for workspace images |
| `embarrasdfRelease` | Maven Central publishing, the templated README and the GitHub release |
| `embarrasdfFormat`, `embarrasdfFormatCheck` | ktlint fixes and checks |
| `embarrasdfStaticAnalysis` | detekt, and the type-safe accessor, test fake and test dependency checks |
| `embarrasdfWriteLocks` | Rewrites the lockfiles, in a repo that locks dependencies |

Run from the root, a task runs in every project that has it; with a project
path, such as `:apps:foo:androidApp:embarrasdfTest`, in that project only.

JVM tests run with `LC_ALL=C.UTF-8`, so file names and command arguments outside ASCII work on machines
without a locale, such as containers and CI runners.

## Type-safe accessors

`embarrasdfStaticAnalysis` fails if a `build.gradle.kts` uses a string where Gradle generates an
accessor, or if a build with more than one project doesn't enable `TYPESAFE_PROJECT_ACCESSORS`:

| Instead of | Use |
| --- | --- |
| `project(":data:api")` | `projects.data.api` |
| `targetProjectPath = ":app"` | `projects.app.path` |
| `dependsOn(":app:cli:test")` | `dependsOn("${projects.app.cli.path}:test")` |
| `implementation("com.example:lib:1.0")` | a version catalog accessor, such as `libs.example` |

Settings files and plugin classes aren't checked, since Gradle has no accessors there. To run only
this check, use `embarrasdfGradleAccessors`.

## Test fakes

`embarrasdfStaticAnalysis` also fails if:

- a test source set, such as `commonTest`, `jvmTest` or `test`, declares a class or object named
  `Fake…`, or a top-level function named `fake…` that isn't private. Move it to a module named
  `test-fixtures`.
- a `test-fixtures` module isn't next to a module it supports. It has to depend on its parent, as
  `:model:test-fixtures` does on `:model`, or on a sibling, as `:graph:test-fixtures` does on
  `:graph:impl`.

The check goes by name, so it doesn't see fakes called something else. Anonymous objects, tests of a
fake, such as `FakeClockTest`, and Gradle's own `testFixtures` source sets are fine. To run only this
check, use `embarrasdfTestFakes`.

## Test dependencies

The convention plugins add `kotlin("test")`, so `embarrasdfStaticAnalysis` also fails if a
`build.gradle.kts` repeats it:

| In a module that uses | The plugin that adds it | Don't declare it in |
| --- | --- | --- |
| Kotlin Multiplatform | `kotlin.multiplatform.library`, through `libraryTargets()`, or `cli.application`, through `cliAppTarget()` | `commonTest`, and source sets that depend on it |
| `com.android.library` | `android.library` | `testImplementation`, `androidTestImplementation` |
| `jvm.library` | `jvm.library`, which `static.analysis.rules` applies | `testImplementation` |

A module that applies the Kotlin Multiplatform or Android library plugin directly fails too. Apply
the convention plugin instead. The other convention plugins, such as `desktop.application`, don't
add it, so their modules declare it themselves. To run only this check, use
`embarrasdfTestDependencies`.

## A repo's own rules

Rules that only one repo needs live in a module of that repo, and run in all its other modules as part
of `embarrasdfStaticAnalysis`. Apply the plugin to that module, which then needs no other build
configuration:

```kotlin
plugins {
    alias(libs.plugins.embarrasdf.static.analysis.rules)
}
```

It adds detekt's API at the version these plugins run, so only the rules themselves depend on detekt.
Register them in a `dev.detekt.api.RuleSetProvider` service file, and turn each one on in
`src/main/resources/config/config.yml`. Put a rule that any repo could use here instead.

## Shared Gradle configuration

Gradle reads `gradle.properties` and `gradle/gradle-daemon-jvm.properties` before it loads any
plugin, so a plugin can't set flags like `org.gradle.parallel`. Instead, each repo commits its own
copy, and the settings plugin adds root tasks that keep the copies the same:

| Task | Does |
| --- | --- |
| `embarrasdfSyncGradle` | Updates both files |
| `embarrasdfSyncGradleCheck` | Fails if either is out of date |

In `gradle.properties` the task only owns the marked block at the top. Properties below it are the
repo's own, and override the block if they repeat a key. `gradle-daemon-jvm.properties` is replaced
whole.

To change what every repo gets, edit the source here, then release:

- **Properties:** `settings/src/main/resources/com/embarrasdf/gradle/plugin/settings/shared-gradle.properties`.
  Copy the change into the block in this repo's `gradle.properties` too; a test compares them.
- **JDK that runs Gradle:** the version in `build.gradle.kts`, then run `./gradlew updateDaemonJvm`.
  Keep it the same as `toolchain/versions.env` in embarrasdf/devops.

Each repo then runs `embarrasdfSyncGradle` when it updates to that release. With `gradle-sync: true`,
the shared CI workflow in embarrasdf/devops fails until it does.

## Dependency locking

With this line in a repo's `gradle.properties`, the settings plugin locks every
configuration of every project, and each project's build script classpath, with
Gradle's [dependency locking](https://docs.gradle.org/current/userguide/dependency_locking.html):

```properties
embarrasdf.dependencyLocking=true
```

Each project then has a `gradle.lockfile`, and a `buildscript-gradle.lockfile`
for its Gradle plugins, listing every resolved version, transitive ones
included. Commit them. When a dependency change moves a locked version, the
build fails until the lockfiles are rewritten, so the change shows in the pull
request. To rewrite them after changing a dependency:

```sh
./gradlew embarrasdfWriteLocks
```

It resolves every configuration with `--write-locks`, which it turns on itself.
On pull requests, CI's Dependency Locks job from
[embarrasdf/devops](https://github.com/embarrasdf/devops#dependency-changes)
rewrites them too, commits them to Renovate's branches, and reports what moved.

Locking isn't strict. AGP and the Kotlin plugin create a few configurations
only when a task needs them, such as AGP's `androidApis`, so
`embarrasdfWriteLocks` never sees them. In strict mode those would fail the
build; here they resolve unlocked. Every configuration that exists when the
project is configured is locked, and that includes all the compile, runtime,
test and tooling classpaths.
