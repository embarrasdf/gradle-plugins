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

/** A fake, or a function that builds one, that a Kotlin file declares. */
internal data class FakeDeclaration(
    val name: String,
    val line: Int,
    val column: Int,
)

/**
 * Finds the declarations in a Kotlin file whose names mark them as fakes:
 * - classes and objects such as `FakeFileSystem`, at any level of nesting. A test of a fake, such as
 *   `FakeFileSystemTest`, isn't one.
 * - functions such as `fakeRule`, which build sample values, if other files can call them: top-level
 *   ones that aren't private
 */
internal fun findFakes(source: String): List<FakeDeclaration> {
    val tokens = KotlinScriptLexer(source).tokenize()
    var depth = 0
    return tokens.mapIndexedNotNull { index, token ->
        when (token) {
            is ScriptToken.Symbol -> {
                if (token.char == '{') depth++
                if (token.char == '}') depth--
                null
            }
            is ScriptToken.Identifier -> when (token.name) {
                in TypeKeywords -> tokens.getOrNull(index + 1).takeIfNamed(FakeTypeName)
                "fun" if depth == 0 && !tokens.isPrivate(index) ->
                    tokens.functionNameAfter(index).takeIfNamed(FakeFunctionName)
                else -> null
            }
            is ScriptToken.Text -> null
        }?.let { name -> declaration(source, name = name) }
    }
}

private fun declaration(
    source: String,
    name: ScriptToken.Identifier,
): FakeDeclaration {
    val before = source.substring(startIndex = 0, endIndex = name.offset)
    return FakeDeclaration(
        name = name.name,
        line = before.count { it == '\n' } + 1,
        column = name.offset - before.lastIndexOf('\n'),
    )
}

private fun ScriptToken.isSymbol(char: Char) = this is ScriptToken.Symbol && this.char == char

private fun ScriptToken?.takeIfNamed(pattern: Regex): ScriptToken.Identifier? =
    (this as? ScriptToken.Identifier)?.takeIf { pattern.matches(it.name) }

/** Whether the function whose `fun` is at [index] has the `private` modifier. */
private fun List<ScriptToken>.isPrivate(index: Int): Boolean = subList(fromIndex = 0, toIndex = index)
    .asReversed()
    .asSequence()
    .map { (it as? ScriptToken.Identifier)?.name }
    .takeWhile { it in FunctionModifiers }
    .contains("private")

/**
 * The name before the parameters of the function whose `fun` is at [index], after any type
 * parameters and receiver. Null for a `fun interface`.
 */
private fun List<ScriptToken>.functionNameAfter(index: Int): ScriptToken? {
    val end = (index + 1..lastIndex).firstOrNull { this[it].isSymbol('(') || this[it].isSymbol('{') } ?: return null
    return if (this[end].isSymbol('(')) this[end - 1] else null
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

private val TypeKeywords = setOf("class", "object")

private val FunctionModifiers = setOf(
    "actual",
    "expect",
    "external",
    "infix",
    "inline",
    "internal",
    "operator",
    "private",
    "public",
    "suspend",
    "tailrec",
)

/** `Fake` as a whole word at the start, so not `Faker`. */
private val FakeTypeName = Regex("""Fake(?![a-z])(?!\w*Tests?$)\w*""")

private val FakeFunctionName = Regex("""fake(?![a-z])\w*""")
