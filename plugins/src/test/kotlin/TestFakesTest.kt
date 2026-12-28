import com.embarrasdf.gradle.plugin.findFakes
import com.embarrasdf.gradle.plugin.isAlongsideDependency
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TestFakesTest {

    private fun assertFakes(
        source: String,
        vararg expected: String,
    ) {
        assertEquals(expected.toList(), findFakes(source).map { it.name }, source)
    }

    @Test
    fun `finds fake classes and objects`() {
        assertFakes("class FakeClock(var time: Long) : Clock", "FakeClock")
        assertFakes("internal data object FakeClock : Clock", "FakeClock")
        assertFakes("class ClockTest { private class FakeClock : Clock }", "FakeClock")
        assertFakes("class Fake : Clock", "Fake")
        assertFakes("@Suppress(\"x\")\nclass\n    FakeClock<T>", "FakeClock")
    }

    @Test
    fun `ignores other names and uses of fakes`() {
        assertFakes("class FakeClockTest { val clock = FakeClock() }")
        assertFakes("class Faker")
        assertFakes("class NotFakeClock")
        assertFakes("val clocks = FakeClock::class to FakeClock()")
        assertFakes("val clock = object : Clock { }")
    }

    @Test
    fun `finds functions that other files can call`() {
        assertFakes("fun fakeRule(iri: String = \"a\") = Rule(iri)", "fakeRule")
        assertFakes("private class A\ninternal suspend fun <T> List<T>.fakeRule(): Rule { }", "fakeRule")
        assertFakes("class A { fun a() { } }\nfun fakeRule() = Rule()", "fakeRule")
    }

    @Test
    fun `ignores functions of one file and other names`() {
        assertFakes("private fun fakeRule() = Rule()")
        assertFakes("private inline fun fakeRule() = Rule()")
        assertFakes("class RuleTest { fun fakeRule() = Rule() }")
        assertFakes("fun faked() = Rule()\nfun rule() = fakeRule()\nval rule = fakeRule()")
        assertFakes("fun interface Clock { fun fakeTime(): Long }")
    }

    @Test
    fun `ignores comments and strings`() {
        assertFakes("// class FakeClock\n/* object FakeClock */\nval code = \"class FakeClock\"")
    }

    @Test
    fun `points to the name`() {
        val fake = findFakes("package a\n\ninternal class FakeClock").single()

        assertEquals(3 to 16, fake.line to fake.column)
    }

    @Test
    fun `fixtures are alongside their parent or a sibling`() {
        assertTrue(isAlongsideDependency(path = ":model:test-fixtures", dependencies = setOf(":model")))
        assertTrue(isAlongsideDependency(path = ":a:graph:test-fixtures", dependencies = setOf(":b", ":a:graph:impl")))
        assertTrue(isAlongsideDependency(path = ":test-fixtures", dependencies = setOf(":lib")))
    }

    @Test
    fun `fixtures aren't alongside modules elsewhere`() {
        assertFalse(isAlongsideDependency(path = ":app:test-fixtures", dependencies = setOf(":lib:impl", ":lib")))
        assertFalse(isAlongsideDependency(path = ":a:test-fixtures", dependencies = setOf(":a:graph:impl")))
        assertFalse(isAlongsideDependency(path = ":app:test-fixtures", dependencies = setOf(":app:test-fixtures")))
        assertFalse(isAlongsideDependency(path = ":app:test-fixtures", dependencies = emptySet()))
    }
}
