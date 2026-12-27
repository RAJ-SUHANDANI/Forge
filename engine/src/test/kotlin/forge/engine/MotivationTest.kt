package forge.engine

import org.junit.Assert.*
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.random.Random

class MotivationTest {
    private val mon = LocalDate.of(2027, 1, 4)
    private val rest = setOf(DayOfWeek.THURSDAY, DayOfWeek.SUNDAY)
    private fun train(s: Streak, d: LocalDate) = Streaks.train(s, d, rest)

    @Test fun streakGrowsOncePerDay() { var s = train(Streak(), mon); s = train(s, mon); s = train(s, mon.plusDays(1)); assertEquals(2, s.current) }
    @Test fun recoveryDaysAreFree() { var s = Streak(shields = 0); for (i in 0..2) s = train(s, mon.plusDays(i.toLong())); s = train(s, mon.plusDays(4)); assertEquals(4, s.current); assertEquals(0, s.shields) }
    @Test fun shieldCoversMissedDay() { var s = train(Streak(shields = 1), mon); s = train(s, mon.plusDays(2)); assertEquals(2, s.current); assertEquals(0, s.shields); assertEquals(setOf(mon.plusDays(1)), s.shieldedDays) }
    @Test fun streakEndsKindly() { var s = train(Streak(shields = 0), mon); s = Streaks.settle(s, mon.plusDays(2), rest); assertEquals(0, s.current); assertTrue(s.comeback); assertEquals(1, s.best); s = train(s, mon.plusDays(2)); assertEquals(1, s.current); assertFalse(s.comeback) }
    @Test fun todayIsNeverCountedAsMissed() { val s = train(Streak(shields = 0), mon); assertEquals(1, Streaks.settle(s, mon.plusDays(1), rest).current) }
    @Test fun settleIsRepeatable() { val s = train(Streak(shields = 1), mon); val a = Streaks.settle(s, mon.plusDays(2), rest); assertEquals(a, Streaks.settle(a, mon.plusDays(2), rest)) }
    @Test fun shieldEarnedEverySevenDays() { var s = Streak(shields = 0); for (i in 0..6) s = Streaks.train(s, mon.plusDays(i.toLong()), emptySet()); assertEquals(1, s.shields) }
    @Test fun clockGoingBackwardsIsHarmless() { val s = train(train(Streak(), mon), mon.plusDays(1)); assertEquals(s, train(s, mon.minusDays(5))) }
    @Test fun longAbsenceSettlesFast() { val s = train(Streak(), mon); val a = Streaks.settle(s, mon.plusYears(20), rest); assertEquals(0, a.current) }

    @Test fun levelsAddUp() { assertEquals(Level(1, 0, 100), Xp.level(0)); assertEquals(2, Xp.level(100).number); assertEquals(1, Xp.level(99).number); assertEquals(3, Xp.level(250).number); assertEquals(1, Xp.level(-5).number) }
    @Test fun emptyWorkoutEarnsNothing() { assertEquals(0, Xp.workout(listOf(SetScore(Exercise.PUSHUP, 0, 10, 0, 0)), true, 5, true).sumOf { it.amount }) }
    @Test fun firstWorkoutReachesLevelTwo() { val x = Xp.workout(listOf(SetScore(Exercise.PUSHUP, 9, 9, 2, 9), SetScore(Exercise.SQUAT, 16, 16, 2, 8)), true, 1, false).sumOf { it.amount }; assertTrue(Xp.level(x + 20 + 25).number >= 2) }

    @Test fun chestPityGuaranteesEpic() { for (i in 0..300) assertTrue(Chest.open(Random(i), Chest.PITY, emptySet(), 0).rarity >= Rarity.EPIC) }
    @Test fun chestNeverRepeatsAccentsOrOverfillsShields() {
        for (i in 0..3000) { val r = Chest.open(Random(i), 0, Accent.entries.toSet(), Streaks.MAX_SHIELDS); assertTrue(r is Reward.BonusXp) }
    }
    @Test fun chestIsVaried() { val seen = (0..500).map { Chest.open(Random(it), 0, setOf(Accent.MINT), 0).rarity }.toSet(); assertEquals(Rarity.entries.toSet(), seen) }

    @Test fun questsAreStableAndReachable() {
        for (d in 0..200L) for (max in listOf(1.0, 6.0, 80.0)) {
            val m = Exercise.entries.associateWith { max }
            val q = Quests.forDay(mon.plusDays(d), m); assertEquals(q.map { it.title }, Quests.forDay(mon.plusDays(d), m).map { it.title })
            assertEquals(3, q.map { it.id }.toSet().size); assertTrue(q.all { it.target > 0 && it.title.isNotBlank() })
        }
    }
    @Test fun challengeMedalsInOrder() { for (max in listOf(1.0, 3.0, 26.0, 90.0)) for (w in 0..3L) { val c = Challenges.make(mon.plusWeeks(w)) { max }; assertTrue("$c", c.bronze < c.silver && c.silver < c.gold && c.bronze > 0) } }
    @Test fun weekIsStableAcrossYearEnd() { assertEquals(Challenges.weekId(LocalDate.of(2026, 12, 28)), Challenges.weekId(LocalDate.of(2027, 1, 3))) }
    @Test fun achievementsUnique() { assertEquals(Achievements.all.size, Achievements.all.map { it.id }.toSet().size); assertTrue(Achievements.all.size >= 40); assertTrue(Achievements.all.none { it.done(Lifetime()) }) }
    @Test fun ranksRiseWithStrength() { assertEquals(0, Ranks.overall(emptyMap()).index); assertEquals(11, Ranks.overall(Exercise.entries.associateWith { 999 }).index); assertEquals(5, Ranks.nextTarget(Exercise.PUSHUP, 4)) }
}

class PlannerTest {
    private val day = LocalDate.of(2027, 1, 4)
    @Test fun plansFitTheTimeAndAreValid() {
        for (k in listOf(1.0, 6.0, 25.0, 100.0)) for (min in listOf(7, 14, 21)) for (d in 0..13L) {
            val m = mapOf(Exercise.PUSHUP to k, Exercise.SQUAT to k * 2, Exercise.SITUP to k * 1.3, Exercise.PLANK to k * 3, Exercise.LUNGE to k * 1.5, Exercise.BRIDGE to k * 2, Exercise.WALLSIT to k * 3)
            val p = Planner.workout(m, min, day.plusDays(d), false)
            assertTrue(p.sets.size >= 3); assertTrue(p.sets.all { it.target >= 1 && it.target <= m.getValue(it.exercise).coerceAtLeast(1.0) })
            assertEquals(0, p.sets.last().restSec)
            if (k <= 25) assertTrue("${p.name} $k $min -> ${p.minutes}", p.minutes in (min - 3)..(min + 1))
        }
    }
    @Test fun sparkIsReallyShort() { for (k in listOf(1.0, 10.0, 200.0)) assertTrue(Planner.spark(Exercise.entries.associateWith { k }).minutes <= 2) }
    @Test fun recoveryIsLight() { assertTrue(Planner.workout(Planner.defaultMaxes(), 21, day, true).minutes <= 4) }
    @Test fun adjusts() {
        assertTrue(Planner.adjust(20.0, 50, 50, Feel.EASY) > 20); assertTrue(Planner.adjust(20.0, 50, 50, Feel.RIGHT) > 20)
        assertTrue(Planner.adjust(20.0, 20, 50, Feel.EASY) < 20); assertTrue(Planner.adjust(20.0, 50, 50, Feel.HARD) < 20)
        assertEquals(1.0, Planner.adjust(1.0, 0, 5, Feel.HARD), 0.0); assertEquals(20.0, Planner.adjust(20.0, 0, 0, Feel.HARD), 0.0)
    }
    @Test fun comingBackIsLighter() { assertEquals(20.0, Planner.afterBreak(20.0, 2), 0.0); assertEquals(15.0, Planner.afterBreak(20.0, 30), 0.0) }
}

class ProfileTest {
    private val day = LocalDate.of(2027, 1, 4)
    private fun <T> subsets(l: List<T>) = (0 until (1 shl l.size)).map { bits -> l.filterIndexed { i, _ -> bits shr i and 1 == 1 }.toSet() }

    /** Every goal, level, injury and focus combination, over two weeks. */
    @Test fun injuredMovesNeverAppearAnywhere() {
        val m = Planner.defaultMaxes()
        for (g in Goal.entries) for (x in Experience.entries) for (c in subsets(Care.entries)) for (f in subsets(Focus.entries)) {
            val who = Profile(g, x, 45, care = c, focus = f); val bad = c.flatMap { it.avoids }.toSet()
            assertTrue(who.allowed.isNotEmpty())
            assertTrue(Planner.spark(m, who).exercises.none { it in bad }); assertTrue(Planner.spark(m, who).minutes <= 2)
            for (d in 0..13L) {
                val on = day.plusDays(d)
                val p = Planner.workout(m, 14, on, false, who)
                assertTrue("$who $p", p.exercises.none { it in bad })
                assertTrue(p.sets.all { it.target >= 1 && it.target <= m.getValue(it.exercise) })
                assertTrue("$who ${p.minutes}", p.minutes in 9..15)
                assertTrue(Planner.workout(m, 14, on, true, who).exercises.none { it in bad })
                val ch = Challenges.make(on, who) { m.getValue(it) }
                assertTrue("$who misses ${ch.exercise} in ${p.name}", ch.exercise in p.exercises)
                val volume = Quests.forDay(on, m, who)[1]
                assertTrue(who.anchors.any { volume.id == "reps_$it" }); assertTrue(p.exercises.containsAll(who.anchors))
            }
        }
    }
    @Test fun skippedMovesStayOutUnlessNothingIsLeft() {
        for (s in subsets(Exercise.entries)) { val who = Profile(skip = s)
            val used = (0..13L).flatMap { Planner.workout(emptyMap(), 14, day.plusDays(it), false, who).exercises }.toSet()
            if (s.size < Exercise.entries.size) assertTrue(used.none { it in s }) else assertTrue(used.isNotEmpty()) }
    }
    @Test fun skippingEverythingNeverBringsBackAnInjuredMove() { assertEquals(listOf(Exercise.BRIDGE), Profile(care = Care.entries.toSet(), skip = Exercise.entries.toSet()).allowed) }
    @Test fun sameMoveIsNotRepeatedBackToBack() {
        for (g in Goal.entries) for (f in subsets(Focus.entries)) for (d in 0..13L) {
            val p = Planner.workout(Planner.defaultMaxes(), 21, day.plusDays(d), false, Profile(g, focus = f))
            val pairs = p.sets.zipWithNext().count { (a, b) -> a.exercise == b.exercise }
            assertEquals("$g $f ${p.name} ${p.sets.map { it.exercise }}", 0, pairs)
        }
    }
    @Test fun goalsReallyDiffer() {
        val m = Exercise.entries.associateWith { 40.0 }
        fun week(g: Goal) = (0..3L).map { Planner.workout(m, 14, day.plusDays(it), false, Profile(g)) }
        fun rest(g: Goal) = week(g).flatMap { p -> p.sets.dropLast(1).map { it.restSec } }.average()
        fun size(g: Goal) = week(g).flatMap { p -> p.sets.map { it.target } }.average()
        assertTrue(rest(Goal.MUSCLE) > rest(Goal.FITNESS)); assertTrue(rest(Goal.FAT_LOSS) < rest(Goal.FITNESS)); assertTrue(rest(Goal.ENDURANCE) < rest(Goal.FITNESS))
        assertTrue(size(Goal.MUSCLE) > size(Goal.ENDURANCE))
    }
    @Test fun focusAddsWork() {
        fun share(f: Set<Focus>, vararg e: Exercise) = (0..11L).flatMap { Planner.workout(Planner.defaultMaxes(), 21, day.plusDays(it), false, Profile(focus = f)).sets }.let { s -> s.count { it.exercise in e }.toDouble() / s.size }
        assertTrue(share(setOf(Focus.UPPER), Exercise.PUSHUP) > share(emptySet(), Exercise.PUSHUP))
        assertTrue(share(setOf(Focus.CORE), Exercise.SITUP, Exercise.PLANK) > share(emptySet(), Exercise.SITUP, Exercise.PLANK))
        val legs = Profile.legOrder.toTypedArray(); assertTrue(share(setOf(Focus.LEGS), *legs) > share(emptySet(), *legs))
    }
    @Test fun allSevenMovesGetUsed() { assertEquals(Exercise.entries.toSet(), (0..11L).flatMap { Planner.workout(emptyMap(), 14, day.plusDays(it), false).exercises }.toSet()) }
    @Test fun bodyAndAgeSetTheStart() {
        val base = Profile().startMaxes(); assertEquals(Planner.defaultMaxes(), base)
        assertTrue(Profile(age = 65).startMaxes().getValue(Exercise.SQUAT) < base.getValue(Exercise.SQUAT))
        assertTrue(Profile(heightCm = 170, weightKg = 105.0).startMaxes().getValue(Exercise.PUSHUP) < base.getValue(Exercise.PUSHUP))
        assertEquals(base, Profile(heightCm = 170, weightKg = 65.0).startMaxes()); assertEquals(base, Profile(weightKg = 105.0).startMaxes())
        assertTrue(Profile(experience = Experience.REGULAR).startMaxes().getValue(Exercise.PLANK) > base.getValue(Exercise.PLANK))
    }
    @Test fun paceOnlySlowsTheWayUp() {
        val old = Profile(age = 65).pace; val fit = Profile(experience = Experience.REGULAR, age = 25).pace
        assertTrue(Planner.adjust(20.0, 50, 50, Feel.EASY, old) < Planner.adjust(20.0, 50, 50, Feel.EASY, fit)); assertTrue(Planner.adjust(20.0, 50, 50, Feel.EASY, old) > 20)
        assertEquals(Planner.adjust(20.0, 50, 50, Feel.HARD, fit), Planner.adjust(20.0, 50, 50, Feel.HARD, old), 0.0)
    }
    @Test fun questsWithoutCameraMovesDoNotNeedTheCamera() { val who = Profile(care = setOf(Care.KNEES, Care.WRISTS)); for (d in 0..30L) assertEquals("targets", Quests.forDay(day.plusDays(d), emptyMap(), who)[2].id) }
    @Test fun rankIgnoresMovesYouCannotDo() { val best = mapOf(Exercise.PUSHUP to 999, Exercise.SITUP to 999, Exercise.PLANK to 999); assertEquals(11, Ranks.overall(best, Profile(care = setOf(Care.KNEES)).allowed).index); assertTrue(Ranks.overall(best).index < 11); assertEquals(0, Ranks.overall(best, listOf(Exercise.BRIDGE)).index) }
}
