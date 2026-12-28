package com.embarrasdf.gradle.plugin

/** The name of a module that holds the fakes and other test data for the module next to it. */
internal const val TestFixturesModuleName = "test-fixtures"

internal val FakeOutsideTestFixturesRule = SarifRule(
    id = "embarrasdf.test.FakeOutsideTestFixtures",
    name = "FakeOutsideTestFixtures",
    description = "Fakes live in a test-fixtures module, not in a test source set.",
)

internal val TestFixturesNotAlongsideRule = SarifRule(
    id = "embarrasdf.test.TestFixturesNotAlongside",
    name = "TestFixturesNotAlongside",
    description = "A test-fixtures module lives next to the module it supports.",
)

/** A fake that a Kotlin file declares. */
internal data class FakeDeclaration(
    val name: String,
    val line: Int,
    val column: Int,
)

/**
 * Finds the classes and objects in a Kotlin file whose names mark them as fakes, such as
 * `FakeFileSystem`, at any level of nesting. A test of a fake, such as `FakeFileSystemTest`, isn't one.
 */
internal fun findFakes(source: String): List<FakeDeclaration> {
    val tokens = KotlinScriptLexer(source).tokenize()
    return tokens.zipWithNext().mapNotNull { (keyword, name) ->
        if (keyword !is ScriptToken.Identifier || name !is ScriptToken.Identifier) return@mapNotNull null
        if (keyword.name !in DeclarationKeywords || !FakeName.matches(name.name)) return@mapNotNull null
        val before = source.substring(startIndex = 0, endIndex = name.offset)
        FakeDeclaration(
            name = name.name,
            line = before.count { it == '\n' } + 1,
            column = name.offset - before.lastIndexOf('\n'),
        )
    }
}

/**
 * Whether the test-fixtures module at [path] is next to a module it supports: it depends on its
 * parent, as `:model:test-fixtures` does on `:model`, or on a sibling, as `:graph:test-fixtures`
 * does on `:graph:impl`.
 */
internal fun isAlongsideDependency(
    path: String,
    dependencies: Set<String>,
): Boolean {
    val parent = path.parentPath()
    return dependencies.any { it != path && (it == parent || it.parentPath() == parent) }
}

private fun String.parentPath() = substringBeforeLast(delimiter = ':').ifEmpty { ":" }

private val DeclarationKeywords = setOf("class", "object")

/** `Fake` as a whole word at the start, so not `Faker`. */
private val FakeName = Regex("""Fake(?![a-z])(?!\w*Tests?$)\w*""")
