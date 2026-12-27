package forge.engine

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.max
import kotlin.math.roundToInt

/** With [limitSec] the set ends when the time is up, however many reps you did. */
data class SetSpec(val exercise: Exercise, val target: Int, val restSec: Int, val limitSec: Int = 0)

data class WorkoutPlan(val name: String, val why: String, val sets: List<SetSpec>, val kind: String = "plan",
    /** The whole workout ends after this many seconds, wherever you are in it. */
    val totalSec: Int = 0,
    /** Each set starts one minute after the last one started. */
    val everyMinute: Boolean = false) {
    val minutes: Int get() = if (totalSec > 0) totalSec / 60 else if (everyMinute) sets.size else max(1, (sets.sumOf { Planner.workSeconds(it) + it.restSec } / 60.0).roundToInt())
    fun total(e: Exercise) = sets.filter { it.exercise == e }.sumOf { it.target }
    val exercises get() = sets.map { it.exercise }.distinct()
}

enum class Feel(val label: String) { EASY("Too easy"), RIGHT("Just right"), HARD("Too hard") }

object Planner {
    private const val SETUP_SEC = 12

    fun workSeconds(s: SetSpec): Int = if (s.limitSec > 0) s.limitSec else SETUP_SEC + when (s.exercise) {
        Exercise.PLANK, Exercise.WALLSIT -> s.target
        Exercise.SITUP -> (s.target * 3.2).roundToInt()
        else -> (s.target * 2.8).roundToInt()
    }

    /** A share of the max, never more than the max. Beginners get at least 3 reps, or 60% of what they can do if that is less. */
    private fun part(max: Double, share: Double, least: Int = max(1, minOf(3, (max * .6).toInt()))) =
        max(least, (max * share).roundToInt()).coerceAtMost(max(1, max.toInt()))

    fun defaultMaxes() = mapOf(
        Exercise.PUSHUP to 6.0, Exercise.SQUAT to 15.0, Exercise.SITUP to 8.0, Exercise.PLANK to 20.0,
        Exercise.LUNGE to 10.0, Exercise.BRIDGE to 15.0, Exercise.WALLSIT to 20.0,
    )

    private enum class Style { STEADY, SWITCH, CLIMB, CIRCUIT }
    /** The four-day rhythm for each goal. */
    private fun rhythm(g: Goal) = when (g) {
        Goal.FITNESS -> listOf(Style.STEADY, Style.SWITCH, Style.CLIMB, Style.CIRCUIT)
        Goal.MUSCLE -> listOf(Style.STEADY, Style.CLIMB, Style.STEADY, Style.CIRCUIT)
        Goal.FAT_LOSS -> listOf(Style.CIRCUIT, Style.SWITCH, Style.CIRCUIT, Style.CLIMB)
        Goal.ENDURANCE -> listOf(Style.SWITCH, Style.CIRCUIT, Style.SWITCH, Style.CLIMB)
    }

    /** Adds a move where it does not touch the same move, keeping the anchors first. Without such a place it is left out. */
    private fun MutableList<Exercise>.tuck(e: Exercise?) {
        if (e == null) return
        val at = (minOf(2, size)..size).firstOrNull { this[it - 1] != e && this[it % size] != e } ?: return
        add(at, e)
    }

    /** The workout for a given day. Same inputs always give the same workout. */
    fun workout(maxes: Map<Exercise, Double>, minutes: Int, day: LocalDate, recovery: Boolean, who: Profile = Profile()): WorkoutPlan {
        val m = { e: Exercise -> (maxes[e] ?: defaultMaxes().getValue(e)).coerceAtLeast(1.0) }
        val ok = who.allowed; val anchors = who.anchors
        if (recovery) {
            val a = who.mainLeg ?: anchors.first()
            val b = listOf(Exercise.PLANK, Exercise.BRIDGE, Exercise.SITUP).firstOrNull { it in ok && it != a } ?: a
            fun easy(e: Exercise, rest: Int) = SetSpec(e, if (e.timed) part(m(e), .4, 8) else part(m(e), .3, 3), rest)
            return WorkoutPlan("Easy Recovery", "Light movement while you recover. Optional: your streak is safe either way.", listOf(easy(a, 30), easy(b, 30), easy(a, 0)), "recovery")
        }
        val n = day.toEpochDay()
        fun turn(l: List<Exercise>, by: Long) = if (l.isEmpty()) null else l[Math.floorMod(by, l.size.toLong()).toInt()]
        val cores = listOf(Exercise.SITUP, Exercise.PLANK).filter { it in ok && it !in anchors }
        val core = turn(cores, n + n / 4); val otherCore = cores.firstOrNull { it != core }
        val leg2 = turn(Profile.legOrder.filter { it in ok && it !in anchors }, n)
        val style = rhythm(who.goal)[Math.floorMod(n, 4L).toInt()]

        val cycle = (if (style == Style.SWITCH) anchors.reversed() else anchors).toMutableList()
        when (style) {
            Style.STEADY -> { cycle.tuck(core); cycle.tuck(leg2); cycle.tuck(anchors.first()) }
            Style.SWITCH -> { cycle.tuck(core); cycle.tuck(leg2) }
            // With only two moves there is no gap for extra push-ups, so a third move makes one.
            Style.CLIMB -> if (Focus.UPPER in who.focus) cycle.tuck(core ?: leg2)
            Style.CIRCUIT -> { cycle.tuck(core); cycle.tuck(leg2); cycle.tuck(otherCore) }
        }
        if (who.goal == Goal.FAT_LOSS && style != Style.CLIMB) cycle.tuck(who.mainLeg)
        for (f in who.focus.sorted()) cycle.tuck(when (f) {
            Focus.UPPER -> Exercise.PUSHUP.takeIf { it in ok }
            Focus.CORE -> core
            Focus.LEGS -> leg2 ?: who.mainLeg
        })

        fun rest(sec: Int) = ((sec * who.restFactor / 5).roundToInt() * 5).coerceAtLeast(15)
        fun set(e: Exercise, share: Double, sec: Int) = SetSpec(e, part(m(e), (share * who.effortFactor).coerceAtMost(.85)), rest(sec))
        val seen = mutableMapOf<Exercise, Int>()
        fun plan(name: String, why: String, spec: (Exercise) -> SetSpec) = fill(name, why, minutes) { round -> spec(cycle[round % cycle.size]) }
        return when (style) {
            Style.STEADY -> plan("Steady Sets", "Solid sets with full rest. This is where strength is built.") { set(it, if (it.timed) .6 else .55, 60) }
            Style.SWITCH -> plan("Quick Switch", "Short sets, swapping muscles. Lots of clean reps without burning out.") { set(it, if (it.timed) .45 else .35, 25) }
            Style.CLIMB -> plan("The Climb", "Each round goes one step higher.") { e -> val step = seen.merge(e, 1, Int::plus)!! - 1; set(e, .28 + .06 * (step % 6), 35) }
            Style.CIRCUIT -> plan("Full Circuit", "Every move, one after another.") { set(it, .45, 30) }
        }
    }

    /** The two-minute session for days when motivation is at zero. */
    fun spark(maxes: Map<Exercise, Double>, who: Profile = Profile()): WorkoutPlan {
        fun tiny(e: Exercise, rest: Int): SetSpec {
            val m = (maxes[e] ?: defaultMaxes().getValue(e)).coerceAtLeast(1.0)
            return SetSpec(e, if (e.timed) part(m, .4, 8).coerceAtMost(20) else if (e == Exercise.PUSHUP) part(m, .3, 2).coerceAtMost(10) else part(m, .25, 3).coerceAtMost(12), rest)
        }
        val a = who.anchors
        return WorkoutPlan("2-Minute Spark", "Tiny on purpose. Showing up is the win.", listOf(tiny(a.last(), 10), tiny(a.first(), 0)), "spark")
    }

    fun maxTest(e: Exercise) = WorkoutPlan("${e.label} max test", "One set. As many clean reps as you can.", listOf(SetSpec(e, 0, 0)), "test")

    private fun fill(name: String, why: String, minutes: Int, next: (Int) -> SetSpec): WorkoutPlan {
        val sets = mutableListOf<SetSpec>()
        var seconds = 0
        while (sets.size < 40) {
            val s = next(sets.size)
            val cost = workSeconds(s) + s.restSec
            if (sets.size >= 3 && seconds + cost > minutes * 60 + 20) break
            sets += s; seconds += cost
        }
        sets[sets.lastIndex] = sets.last().copy(restSec = 0)
        return WorkoutPlan(name, why, sets)
    }

    /** New working max after a planned workout. [done] and [target] are totals for one exercise. */
    fun adjust(max: Double, done: Int, target: Int, feel: Feel, pace: Double = 1.0): Double {
        if (target <= 0) return max
        val ratio = done.toDouble() / target
        val factor = when {
            ratio < 0.7 -> 0.95
            feel == Feel.HARD -> if (ratio < 1.0) 0.95 else 0.98
            ratio < 1.0 -> 1.0
            feel == Feel.EASY -> 1.05
            else -> 1.02
        }
        // Only the way up depends on who you are. Easing off is never slowed down.
        return (max * if (factor > 1) 1 + (factor - 1) * pace else factor).coerceIn(1.0, 1000.0)
    }

    /** After a break, come back a little lighter. */
    fun afterBreak(max: Double, daysOff: Long): Double =
        (max * when { daysOff >= 21 -> 0.75; daysOff >= 10 -> 0.85; daysOff >= 5 -> 0.93; else -> 1.0 }).coerceAtLeast(1.0)

    fun daysBetween(a: LocalDate, b: LocalDate) = ChronoUnit.DAYS.between(a, b)
}
