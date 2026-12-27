package forge.engine

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class VoiceTest {
    private fun known(l: List<String>) = l.forEach { assertTrue(it, it in Voice.lines) }
    @Test fun everythingTheCoachSaysWasRecorded() {
        for (e in Exercise.entries) for (t in 0..130) for (l in listOf(0, 20, 40, 60)) known(Voice.set(e, t, l))
        for (t in 0..40) for (n in 1..130) Voice.rep(n, t)?.let { known(listOf(it)) }
        for (s in 1..50_000 step 37) { known(Voice.time(s)); known(Voice.kilometre(s % 80 + 1, s, s % 900)) }
        Miss.entries.forEach { known(listOf(it.spoken)) }; Move.entries.forEach { known(listOf("go_${it.name}")) }
        assertEquals(listOf("k3", "m16", "s5", "last_km", "m5", "s20"), Voice.kilometre(3, 965, 320)); assertEquals(listOf("h1", "m1"), Voice.time(3665)); assertEquals("two_more", Voice.rep(10, 12)); assertEquals("n3", Voice.rep(3, 5))
    }
    /** The list the voice is recorded from. */
    @Test fun fileNamesAreUnique() {
        val all = Voice.lines.flatMap { (k, l) -> l.versions.mapIndexed { i, t -> Triple(Voice.file(k, i), l.tone, t) } }; assertEquals(all.size, all.map { it.first }.toSet().size)
        File("build").mkdirs(); File("build/voice.tsv").writeText(all.joinToString("\n") { (f, tone, t) -> "$f\t$tone\t$t" })
    }
}
