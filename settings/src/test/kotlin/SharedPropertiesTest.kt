import org.gradle.api.GradleException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.File
import java.util.Properties

class SharedPropertiesTest {

    private val shared = "a=1\nb=2\n"
    private val block = withSharedProperties("", shared)

    @Test
    fun `adds the block above the repo's own properties`() {
        assertEquals("$block\nGROUP=repo\n", withSharedProperties("GROUP=repo\n", shared))
    }

    @Test
    fun `drops exact repeats but keeps overrides when adding the block`() {
        assertEquals("$block\nb=3\n\nGROUP=repo\n", withSharedProperties("a=1\nb=3\n\nGROUP=repo\n", shared))
    }

    @Test
    fun `replaces an outdated block and keeps the rest`() {
        val outdated = withSharedProperties("a=1\nGROUP=repo\n", "old=1\n")

        assertEquals("$block\na=1\nGROUP=repo\n", withSharedProperties(outdated, shared))
    }

    @Test
    fun `is stable when run again`() {
        val synced = withSharedProperties("# Repo\nGROUP=repo\n", shared)

        assertEquals(synced, withSharedProperties(synced, shared))
    }

    @Test
    fun `moves the block back above the overrides`() {
        assertEquals("$block\nb=3\n", withSharedProperties("b=3\n$block", shared))
    }

    @Test
    fun `properties below the block override it`() {
        val properties = Properties()
        properties.load(withSharedProperties("b=3\n", shared).reader())

        assertEquals(mapOf("a" to "1", "b" to "3"), properties.toMap())
    }

    @Test
    fun `fails on a damaged block`() {
        assertThrows<GradleException> { withSharedProperties(block.substringBefore("# <<<"), shared) }
        assertThrows<GradleException> { withSharedProperties(block + block, shared) }
    }

    // gradle-plugins can't apply its own settings plugin, so its copy is kept up to date by hand.
    @Test
    fun `this repo's own gradle properties are up to date`() {
        val own = File("../gradle.properties").readText()
        val current = File(
            "src/main/resources/com/embarrasdf/gradle/plugin/settings/shared-gradle.properties",
        ).readText()

        assertEquals(withSharedProperties(own, current), own)
    }
}
