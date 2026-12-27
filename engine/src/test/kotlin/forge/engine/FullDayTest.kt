package forge.engine

import org.junit.Assert.*
import org.junit.Test
import java.time.*
import kotlin.random.Random

class FullDayTest {
    private val day = LocalDate.of(2026, 12, 28)
    @Test fun aNormalDayNeedsAllThree() {
        fun full(t: Boolean, s: Int, q: Int) = FullDay.complete(FullDay.parts(t, false, s, 7000, true, q))
        assertTrue(full(true, 7000, 2)); assertFalse(full(false, 9000, 3)); assertFalse(full(true, 6999, 3)); assertFalse(full(true, 7000, 1))
    }
    @Test fun recoveryDaysOnlyNeedSteps() { assertTrue(FullDay.complete(FullDay.parts(false, true, 7000, 7000, true, 0))); assertFalse(FullDay.complete(FullDay.parts(false, true, 100, 7000, true, 0))) }
    @Test fun aDayIsNeverFullForFree() { assertFalse(FullDay.complete(FullDay.parts(false, true, 0, 7000, false, 0))); assertTrue(FullDay.complete(FullDay.parts(true, false, 0, 7000, false, 2))) }
    @Test fun prizesAreNeverCommon() { val r = Random(1); repeat(500) { assertTrue(Chest.open(r, 0, Accent.entries.toSet(), 2, FullDay.least(3)).rarity >= Rarity.RARE); assertTrue(Chest.open(r, 0, emptySet(), 0, FullDay.least(7)).rarity >= Rarity.EPIC) } }
    @Test fun runsOfFullDays() { val d = (0L..3L).map { day.minusDays(it) }.toSet(); assertEquals(4, FullDay.run(d, day)); assertEquals(4, FullDay.run(d, day.plusDays(1))); assertEquals(0, FullDay.run(d, day.plusDays(2))); assertEquals(0, FullDay.run(emptySet(), day)) }

    @Test fun nothingComesAtNightOrTooCloseTogether() {
        for (p in Push.entries) for (h in 5..23) for (m in listOf(0, 15, 45)) { val t = p.times(LocalTime.of(h, m)); assertEquals(LocalTime.of(h, m), t[Slot.TRAIN])
            t.filter { it.key != Slot.TRAIN }.values.forEach { assertTrue("$it", it >= LocalTime.of(6, 0) && it <= LocalTime.of(22, 0)) }
            t.values.zipWithNext().forEach { (a, b) -> assertTrue("$p $h:$m $t", Duration.between(a, b).toMinutes() >= 40) } }
    }
    @Test fun aFinishedDayIsLeftAlone() { for (s in Slot.entries) assertNull(Nudges.text(s, DayNow(day, full = true))); assertNull(Nudges.text(Slot.TRAIN, DayNow(day, trained = true))); assertNull(Nudges.text(Slot.LAST, DayNow(day, recovery = true, streak = 9))); assertNull(Nudges.text(Slot.MOVE, DayNow(day, steps = 5000))) }
    @Test fun wordsFitTheMoment() {
        assertEquals(Go.WALK, Nudges.text(Slot.MOVE, DayNow(day, steps = 900))!!.go); assertTrue(Nudges.text(Slot.LAST, DayNow(day, streak = 5))!!.title.contains("5-day"))
        assertTrue(Nudges.text(Slot.EVENING, DayNow(day, trained = true, steps = 5900))!!.title.contains("1,100")); assertEquals(Go.PLAN, Nudges.text(Slot.EVENING, DayNow(day, steps = 100))!!.go)
        assertTrue(Nudges.text(Slot.EVENING, DayNow(day, trained = true, steps = 7000, questsLeft = 1))!!.title.contains("quest"))
        for (s in Slot.entries) for (k in 0L..20L) for (tr in listOf(true, false)) for (rec in listOf(true, false)) for (st in listOf(0, 3000, 8000)) Nudges.text(s, DayNow(day.plusDays(k), "Sam", rec, k.toInt(), false, tr, "Quick Switch", 14, st))?.let { assertTrue(it.title.length in 5..45 && it.text.length in 10..120) }
    }
}
