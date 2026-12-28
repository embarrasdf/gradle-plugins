package com.embarrasdf.gradle.plugin

/** A place where a build file uses a string instead of a type-safe accessor. */
internal data class AccessorFinding(
    val rule: AccessorRule,
    val message: String,
    val line: Int,
    val column: Int,
)

internal enum class AccessorRule(val id: String, val description: String) {
    ProjectAccessorsDisabled(
        id = "embarrasdf.gradle.ProjectAccessorsDisabled",
        description = "A build with more than one project enables type-safe project accessors.",
    ),
    ProjectPathString(
        id = "embarrasdf.gradle.ProjectPathString",
        description = "Build files refer to projects through type-safe accessors, not path strings.",
    ),
    DependencyCoordinateString(
        id = "embarrasdf.gradle.DependencyCoordinateString",
        description = "Build files take dependencies from a version catalog, not coordinate strings.",
    ),
}

/**
 * Finds the strings in a build file that a type-safe accessor should replace:
 * - project paths: the argument of `project()`, and any other string that is, or starts with, the
 *   path of one of the build's projects, such as `":app:cli:test"`
 * - dependency coordinates, such as `"com.example:lib:1.0"`, in `dependencies`
 *
 * A path passed to `task()` belongs to an included build, which has no accessors here. A path of
 * one name passed to `dependsOn()` or the like is a task of the root project.
 *
 * @param projects the accessor of every project in the build, by project path
 */
internal class AccessorAnalyzer(private val projects: Map<String, String>) {

    fun analyze(script: String): List<AccessorFinding> {
        val tokens = KotlinScriptLexer(script).tokenize()
        val calls = ArrayDeque(listOf(Call(name = null, inDependencies = false)))
        // The call that just ended: in `create("name") { }`, the lambda belongs to `create`.
        var ended: Call? = null
        val findings = mutableListOf<AccessorFinding>()
        tokens.forEachIndexed { index, token ->
            when (token) {
                is ScriptToken.Symbol -> when (token.char) {
                    '(', '{', '[' -> calls.addLast(
                        openCall(tokens, index = index, parent = calls.last(), ended = ended),
                    )
                    ')', '}', ']' -> if (calls.size > 1) ended = calls.removeLast()
                }
                is ScriptToken.Text -> {
                    val isPath = tokens.isPathArgument(index)
                    check(value = token.value, call = calls.last(), isPathArgument = isPath)?.let { (rule, message) ->
                        findings += finding(script, rule = rule, message = message, offset = token.offset)
                    }
                }
                is ScriptToken.Identifier -> Unit
            }
        }
        return findings
    }

    private fun openCall(
        tokens: List<ScriptToken>,
        index: Int,
        parent: Call,
        ended: Call?,
    ): Call {
        val previous = tokens.getOrNull(index - 1)
        if (previous is ScriptToken.Symbol && previous.char == ')' && ended != null) return ended
        val names = tokens.qualifiedNameBefore(index)
        return Call(
            name = names.lastOrNull(),
            inDependencies = parent.inDependencies || DependenciesBlock in names,
        )
    }

    private fun check(
        value: String,
        call: Call,
        isPathArgument: Boolean,
    ): Pair<AccessorRule, String>? {
        val project = projectIn(value)
        return when {
            call.name in ProjectLookups && isPathArgument && value.any { it != TemplatePlaceholder } ->
                AccessorRule.ProjectPathString to projectCallMessage(call, accessor = projects[value])
            call.name == IncludedBuildTask -> null
            call.name in TaskDependencies && value.count { it == ':' } == 1 -> null
            project != null ->
                AccessorRule.ProjectPathString to pathMessage(value, project = project)
            call.inDependencies && call.name !in NotCoordinates && Coordinates.matches(value) ->
                AccessorRule.DependencyCoordinateString to
                    "Use a version catalog accessor, such as libs.example, instead of ${value.quoted()}."
            else -> null
        }
    }

    /** The longest project path that [value] is or starts with. */
    private fun projectIn(value: String): String? = projects.keys
        .filter { it != ":" && (value == it || value.startsWith("$it:")) }
        .maxByOrNull { it.length }

    private fun projectCallMessage(
        call: Call,
        accessor: String?,
    ): String {
        val example = accessor ?: "projects.example"
        val replacement = if (call.inDependencies) example else "${call.name}($example.path)"
        return "Use the type-safe accessor, ${if (accessor == null) "such as " else ""}$replacement, " +
            "instead of a project path string."
    }

    private fun pathMessage(
        value: String,
        project: String,
    ): String {
        val path = "${projects.getValue(project)}.path"
        val replacement = if (value == project) path else "\"\${$path}${value.removePrefix(project).readable()}\""
        return "Use the type-safe accessor, $replacement, instead of ${value.quoted()}."
    }

    private fun finding(
        script: String,
        rule: AccessorRule,
        message: String,
        offset: Int,
    ): AccessorFinding {
        val before = script.substring(startIndex = 0, endIndex = offset)
        return AccessorFinding(
            rule = rule,
            message = message,
            line = before.count { it == '\n' } + 1,
            column = offset - before.lastIndexOf('\n'),
        )
    }

    /** The call or block that a token is in. */
    private data class Call(val name: String?, val inDependencies: Boolean)

    private companion object {
        const val DependenciesBlock = "dependencies"
        const val IncludedBuildTask = "task"
        val ProjectLookups = setOf("project", "findProject", "evaluationDependsOn")
        val TaskDependencies = setOf("dependsOn", "finalizedBy", "mustRunAfter", "shouldRunAfter")

        /** Calls in `dependencies` whose strings can look like coordinates, but aren't. */
        val NotCoordinates = setOf("attribute", "because", "requireCapabilities", "requireCapability")

        /** `group:name`, then optionally a version, classifier and `@extension`. */
        val Coordinates = Regex("""[\w.\-\x00]+:[\w.\-\x00]+(:[^\s:/]*){0,2}""")
    }
}

/**
 * The accessor Gradle generates for the project at [path]: `:app:baseline-profile` is
 * `projects.app.baselineProfile`, and the root project goes by its name.
 */
internal fun projectAccessor(
    path: String,
    rootName: String,
): String {
    val names = if (path == ":") listOf(rootName) else path.removePrefix(":").split(':')
    return names.joinToString(separator = ".", prefix = "projects.") { name ->
        val words = name.split('-', '_', '.').filter { it.isNotEmpty() }
        words.first() + words.drop(1).joinToString("") { word -> word.replaceFirstChar { it.uppercase() } }
    }
}

/** Whether the string at [index] is the call's first argument, or its `path`. */
private fun List<ScriptToken>.isPathArgument(index: Int): Boolean {
    val previous = getOrNull(index - 1) as? ScriptToken.Symbol ?: return false
    val name = getOrNull(index - 2) as? ScriptToken.Identifier
    return previous.char == '(' || (previous.char == '=' && name?.name == "path")
}

/** The names in `a.b.c` right before [index]. */
private fun List<ScriptToken>.qualifiedNameBefore(index: Int): List<String> {
    val last = getOrNull(index - 1) as? ScriptToken.Identifier ?: return emptyList()
    val separator = getOrNull(index - 2) as? ScriptToken.Symbol
    val receiver = if (separator?.char == '.') qualifiedNameBefore(index - 2) else emptyList()
    return receiver + last.name
}

private fun String.readable() = replace(TemplatePlaceholder.toString(), "\${…}")

private fun String.quoted() = "\"${readable()}\""
