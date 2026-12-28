package com.embarrasdf.gradle.plugin

/** Stands in for a `$name` or `${expression}` template in [ScriptToken.Text.value]. */
internal const val TemplatePlaceholder = '\u0000'

/** A piece of a Kotlin script. Comments and whitespace have no tokens. */
internal sealed interface ScriptToken {
    val offset: Int

    data class Identifier(val name: String, override val offset: Int) : ScriptToken

    /** A string literal, with each template replaced by [TemplatePlaceholder]. */
    data class Text(val value: String, override val offset: Int) : ScriptToken

    data class Symbol(val char: Char, override val offset: Int) : ScriptToken
}

/** The line and column of [offset], both counted from 1. */
internal fun String.lineAndColumn(offset: Int): Pair<Int, Int> {
    val before = substring(startIndex = 0, endIndex = offset)
    return before.count { it == '\n' } + 1 to offset - before.lastIndexOf('\n')
}

/**
 * Splits a Kotlin script into tokens, so that string literals can be told apart from comments. The
 * code inside a string's `${}` templates follows the string's own token, between braces.
 */
internal class KotlinScriptLexer(private val source: String) {
    private val tokens = mutableListOf<ScriptToken>()
    private var position = 0

    fun tokenize(): List<ScriptToken> {
        while (position < source.length) next()
        return tokens
    }

    private fun next() {
        val char = source[position]
        when {
            char.isWhitespace() -> position++
            isAt("//") -> position = indexOfOrEnd(text = "\n", startIndex = position)
            isAt("/*") -> skipBlockComment()
            char == '"' -> string()
            char == '\'' -> skipCharLiteral()
            char == '`' -> quotedIdentifier()
            char.isJavaIdentifierStart() -> tokens += ScriptToken.Identifier(offset = position, name = identifier())
            else -> tokens += ScriptToken.Symbol(char = char, offset = position++)
        }
    }

    private fun indexOfOrEnd(
        text: String,
        startIndex: Int,
    ): Int = source.indexOf(string = text, startIndex = startIndex).takeIf { it >= 0 } ?: source.length

    private fun identifier(): String {
        val start = position
        while (position < source.length && source[position].isJavaIdentifierPart()) position++
        return source.substring(startIndex = start, endIndex = position)
    }

    private fun quotedIdentifier() {
        val start = position
        val end = indexOfOrEnd(text = "`", startIndex = start + 1)
        tokens +=
            ScriptToken.Identifier(name = source.substring(startIndex = start + 1, endIndex = end), offset = start)
        position = end + 1
    }

    private fun skipBlockComment() {
        var depth = 0
        do {
            when {
                isAt("/*") -> {
                    depth++
                    position += 2
                }
                isAt("*/") -> {
                    depth--
                    position += 2
                }
                else -> position++
            }
        } while (depth > 0 && position < source.length)
    }

    private fun skipCharLiteral() {
        position++
        while (position < source.length && source[position] != '\'') {
            position += if (source[position] == '\\') 2 else 1
        }
        position++
    }

    private fun string() {
        val start = position
        val raw = isAt(RawQuote)
        val quote = if (raw) RawQuote else "\""
        val value = StringBuilder()
        // The string's token goes before those of its templates.
        val index = tokens.size
        position += quote.length
        while (position < source.length && !isAt(quote)) value.append(stringPart(raw))
        position += quote.length
        // A raw string can end in extra quotes, which belong to it.
        while (raw && isAt("\"")) position++
        tokens.add(index = index, element = ScriptToken.Text(value = value.toString(), offset = start))
    }

    /** Reads a character, escape or template of a string. */
    private fun stringPart(raw: Boolean): String {
        val following = source.getOrNull(position + 1)
        return when (val char = source[position++]) {
            '\\' if !raw -> {
                position++
                following?.toString().orEmpty()
            }
            '$' if following == '{' -> {
                template()
                TemplatePlaceholder.toString()
            }
            '$' if following != '$' && following?.isJavaIdentifierStart() == true -> {
                identifier()
                TemplatePlaceholder.toString()
            }
            else -> char.toString()
        }
    }

    private fun isAt(text: String): Boolean = source.startsWith(prefix = text, startIndex = position)

    /** Reads `${expression}`, including its braces, as code. */
    private fun template() {
        var depth = 0
        do {
            when (source[position]) {
                '{' -> depth++
                '}' -> depth--
            }
            next()
        } while (depth > 0 && position < source.length)
    }

    private companion object {
        const val RawQuote = "\"\"\""
    }
}
