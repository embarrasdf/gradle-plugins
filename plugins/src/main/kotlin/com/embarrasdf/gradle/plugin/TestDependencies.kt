package com.embarrasdf.gradle.plugin

/** A place where a build file declares a test library that a convention plugin already adds. */
internal data class TestDependencyFinding(
    val library: String,
    val place: String,
    val line: Int,
    val column: Int,
)

/**
 * Finds declarations of kotlin.test, as `kotlin("test")` or a version catalog accessor, in the source
 * sets and configurations where convention plugins add it.
 *
 * @param provided the `kotlin()` names of the libraries that convention plugins add, by the source set
 *   or configuration they add them to, such as `commonTest` or `testImplementation`
 * @param accessors the `kotlin()` name of each kotlin.test library in a version catalog, by accessor
 */
internal class TestDependencyAnalyzer(
    private val provided: Map<String, Set<String>>,
    private val accessors: Map<String, String>,
) {

    fun analyze(script: String): List<TestDependencyFinding> {
        val tokens = KotlinScriptLexer(script).tokenize()
        val blocks = ArrayDeque<Block>()
        // The block that just ended: in `named("commonTest") { }`, the lambda belongs to `named`.
        var ended = Block()
        val findings = mutableListOf<TestDependencyFinding>()
        tokens.forEachIndexed { index, token ->
            when (token) {
                is ScriptToken.Symbol -> when (token.char) {
                    '(', '{', '[' -> blocks.addLast(tokens.openBlock(index = index, ended = ended))
                    ')', '}', ']' -> ended = blocks.removeLastOrNull() ?: Block()
                }
                is ScriptToken.Text -> blocks.lastOrNull()?.names?.add(token.value)
                is ScriptToken.Identifier -> {
                    val library = tokens.libraryAt(index)
                    val place = blocks.lastOrNull { block -> block.names.any { library in provided[it].orEmpty() } }
                        ?.names?.first { library in provided[it].orEmpty() }
                    if (library != null && place != null) {
                        val (line, column) = script.lineAndColumn(token.offset)
                        findings +=
                            TestDependencyFinding(library = library, place = place, line = line, column = column)
                    }
                }
            }
        }
        return findings
    }

    /** The `kotlin()` name of the kotlin.test library that the expression starting at [index] is, if any. */
    private fun List<ScriptToken>.libraryAt(index: Int): String? {
        if (isSymbol(index = index - 1, char = '.')) return null
        val name = (this[index] as ScriptToken.Identifier).name
        if (name == "kotlin" && isSymbol(index = index + 1, char = '(')) {
            return (getOrNull(index + 2) as? ScriptToken.Text)?.value
        }
        var last = index
        while (isSymbol(index = last + 1, char = '.') && getOrNull(last + 2) is ScriptToken.Identifier) last += 2
        val names = qualifiedNameBefore(last + 1).dropLastWhile { it in ProviderCalls }
        return accessors[names.joinToString(".")]
    }

    private fun List<ScriptToken>.openBlock(
        index: Int,
        ended: Block,
    ): Block {
        val previous = getOrNull(index - 1)
        // `"testImplementation"(…)`
        if (previous is ScriptToken.Text) return Block(mutableSetOf(previous.value))
        if (previous !is ScriptToken.Identifier) return if (isSymbol(index = index - 1, char = ')')) ended else Block()

        val names = qualifiedNameBefore(index)
        val start = index - (names.size * 2 - 1)
        val block = Block(names.toMutableSet())
        // `getByName("commonTest").dependencies { }`
        if (isSymbol(index = start - 1, char = '.') &&
            isSymbol(index = start - 2, char = ')')
        ) {
            block.names += ended.names
        }
        // `val commonTest by getting { }`
        val delegate = getOrNull(start - 1) as? ScriptToken.Identifier
        val property = getOrNull(start - 2) as? ScriptToken.Identifier
        if (delegate?.name == "by" && property != null) block.names += property.name
        return block
    }

    /** What's before a bracket, and the strings directly inside it: any of them can name a source set. */
    private class Block(val names: MutableSet<String> = mutableSetOf())

    private companion object {
        /** Calls on an accessor that return the same library. */
        val ProviderCalls = setOf("asProvider", "get")
    }
}

private fun List<ScriptToken>.isSymbol(
    index: Int,
    char: Char,
): Boolean = (getOrNull(index) as? ScriptToken.Symbol)?.char == char
