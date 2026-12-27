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

Run from the root, a task runs in every project that has it; with a project
path, such as `:apps:foo:androidApp:embarrasdfTest`, in that project only.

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
