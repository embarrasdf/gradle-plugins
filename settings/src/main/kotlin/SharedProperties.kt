import org.gradle.api.GradleException

// Found by prefix, so the rest of the wording can change.
private const val BlockStartPrefix = "# >>> embarrasdf shared"
private const val BlockEndPrefix = "# <<< embarrasdf shared"
private const val BlockStart = "$BlockStartPrefix: synced from gradle-plugins by $SyncGradleTaskName. Override below."
private const val BlockEnd = BlockEndPrefix

/**
 * Returns the gradle.properties content [existing] with [shared] in a marked block at the top,
 * replacing the block that's there. The last value of a repeated key wins, so the repo's own
 * properties below the block override it.
 *
 * When there's no block yet, lines that repeat a shared one exactly are dropped.
 */
internal fun withSharedProperties(
    existing: String,
    shared: String,
): String {
    val lines = existing.trimEnd().lines()
    val sharedLines = shared.trim().lines()
    val starts = lines.indices.filter { lines[it].startsWith(BlockStartPrefix) }
    val ends = lines.indices.filter { lines[it].startsWith(BlockEndPrefix) }

    val ownLines = when {
        starts.isEmpty() && ends.isEmpty() -> lines.filter { it.isBlank() || it.trim() !in sharedLines }
        starts.size == 1 && ends.size == 1 && starts.single() < ends.single() ->
            lines.take(starts.single()) + lines.drop(ends.single() + 1)
        else -> throw GradleException(
            "gradle.properties needs one \"$BlockStartPrefix\" line followed by one \"$BlockEndPrefix\" line, " +
                "or neither. Remove the leftover lines and run $SyncGradleTaskName again.",
        )
    }.dropWhile { it.isBlank() }

    val block = listOf(BlockStart) + sharedLines + BlockEnd
    val content = if (ownLines.isEmpty()) block else block + "" + ownLines
    return content.joinToString(separator = "\n", postfix = "\n")
}
