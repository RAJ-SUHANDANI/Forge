package forge.engine

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.*

// ---- kinds of movement ------------------------------------------------------------------------

/** [top] is the fastest believable speed in metres per second. Anything above it is a GPS error or a car. */
enum class Move(val label: String, val verb: String, val top: Double, val xpPerKm: Int, val onFoot: Boolean = true) {
    WALK("Walk", "Walking", 3.5, 15), RUN("Run", "Running", 9.0, 25), HIKE("Hike", "Hiking", 3.5, 20), RIDE("Ride", "Riding", 22.0, 6, false);
    /** Enough to keep the streak and earn the day's card. */
    fun counts(meters: Double, movingSec: Int) = movingSec >= 600 || meters >= if (this == RIDE) 3000 else 1000
}

/** What you set out to do. [OPEN] has no target. For [INTERVALS] the amount is the number of rounds. */
enum class MoveGoal { OPEN, DISTANCE, TIME, INTERVALS }

data class Interval(val run: Boolean, val round: Int, val rounds: Int, val left: Int)

/** Run a little, walk a little: the kindest way to become a runner. */
object Intervals {
    const val WARMUP = 180
    const val RUN = 60
    const val WALK = 90
    fun total(rounds: Int) = WARMUP + rounds * (RUN + WALK)
    /** Null once everything is done. Round 0 is the walk to warm up. */
    fun at(sec: Int, rounds: Int): Interval? {
        if (sec < WARMUP) return Interval(false, 0, rounds, WARMUP - sec)
        val t = sec - WARMUP; val r = t / (RUN + WALK); val into = t % (RUN + WALK)
        if (r >= rounds) return null
        return if (into < RUN) Interval(true, r + 1, rounds, RUN - into) else Interval(false, r + 1, rounds, RUN + WALK - into)
    }
}

// ---- places -----------------------------------------------------------------------------------

/** One GPS reading. [time] is in milliseconds and must come from a clock that never jumps. */
data class Fix(val time: Long, val lat: Double, val lon: Double, val accuracy: Float, val altitude: Double? = null)
data class Spot(val lat: Double, val lon: Double)

object Geo {
    fun meters(a: Spot, b: Spot): Double {
        val r = PI / 180; val dLat = (b.lat - a.lat) * r; val dLon = (b.lon - a.lon) * r
        val h = sin(dLat / 2).pow(2) + cos(a.lat * r) * cos(b.lat * r) * sin(dLon / 2).pow(2)
        return 12_742_000 * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }

    /** Short text for a route. Breaks, such as pauses, are kept as separate lines. */
    fun encode(lines: List<List<Spot>>) = lines.filter { it.isNotEmpty() }.joinToString(" ") { line ->
        buildString {
            var la = 0L; var lo = 0L
            fun put(d: Long) { var v = if (d < 0) (d shl 1).inv() else d shl 1; while (v >= 0x20) { append(((0x20 or (v and 0x1f).toInt()) + 63).toChar()); v = v shr 5 }; append((v.toInt() + 63).toChar()) }
            for (s in line) { val a = (s.lat * 1e5).roundToLong(); val b = (s.lon * 1e5).roundToLong(); put(a - la); put(b - lo); la = a; lo = b }
        }
    }
    fun decode(text: String): List<List<Spot>> = text.split(' ').filter { it.isNotEmpty() }.map { line ->
        var i = 0; var la = 0L; var lo = 0L
        fun next(): Long { var shift = 0; var v = 0L; while (true) { val c = line[i++].code - 63; require(c in 0..63 && shift <= 60); v = v or ((c and 0x1f).toLong() shl shift); shift += 5; if (c < 0x20) break }; return if (v and 1L != 0L) (v shr 1).inv() else v shr 1 }
        buildList { while (i < line.length) { la += next(); lo += next(); add(Spot(la / 1e5, lo / 1e5)) } }
    }
}

/**
 * Turns GPS readings into a route. GPS wobbles even when you stand still, so a point only counts once
 * you have clearly moved away from the last one, and impossible jumps are thrown away.
 */
class Track(private val move: Move) {
    var meters = 0.0; private set
    var climb = 0.0; private set
    var fast = 0.0; private set
    private var movingMs = 0.0
    val movingSec get() = (movingMs / 1000).toInt()
    /** Seconds of movement for each full kilometre. */
    val splits = mutableListOf<Int>()
    val lines = mutableListOf<MutableList<Spot>>()
    private var last: Fix? = null
    private val strange = mutableListOf<Fix>()
    private var splitStart = 0.0
    private var smooth: Double? = null; private var low = 0.0
    private val recent = ArrayDeque<Triple<Long, Double, Double>>()

    /** The next point starts a new line, so the way you went while paused is not counted. */
    fun breakLine() { last = null; strange.clear(); smooth = null; recent.clear() }

    /** True when the point became part of the route. */
    fun add(f: Fix): Boolean {
        if (f.accuracy > 35 || f.lat !in -90.0..90.0 || f.lon !in -180.0..180.0) return false
        val here = Spot(f.lat, f.lon); val l = last
        if (l == null) { last = f; lines += mutableListOf(here); height(f, true); return true }
        val ms = f.time - l.time
        if (ms <= 0) return false
        val d = Geo.meters(Spot(l.lat, l.lon), here)
        if (d < maxOf(4.0, f.accuracy * .5)) return false
        val speed = d / (ms / 1000.0)
        if (speed > move.top) {
            // A few wild points are ignored. If they keep coming, you really are somewhere else.
            strange += f
            if (strange.size < 5) return false
            val a = strange.first(); val own = Geo.meters(Spot(a.lat, a.lon), here) / ((f.time - a.time) / 1000.0)
            // Moving normally over there means GPS was only late, so the way in between counts. Otherwise it was a jump or a car.
            if (own > move.top || d > 120) { breakLine(); last = f; lines += mutableListOf(here); height(f, true); return true }
        }
        strange.clear()
        val before = meters; val used = min(ms.toDouble(), d / SLOWEST * 1000)
        meters += d; movingMs += used
        var mark = floor(before / 1000) * 1000 + 1000
        while (mark <= meters) { val at = movingMs - used + used * (mark - before) / d; splits += ((at - splitStart) / 1000).roundToInt(); splitStart = at; mark += 1000 }
        recent.addLast(Triple(f.time, d, used)); while (recent.size > 1 && f.time - recent.first().first > 30_000) recent.removeFirst()
        fast = max(fast, recent.sumOf { it.second }.let { m -> val t = recent.sumOf { it.third } / 1000; if (t >= 8) m / t else 0.0 })
        height(f, false); lines.last() += here; last = f
        return true
    }

    /** GPS height is rough, so it is smoothed and only clear climbs count. */
    private fun height(f: Fix, fresh: Boolean) {
        val a = f.altitude ?: return; val s = smooth
        if (fresh || s == null) { smooth = a; low = a; return }
        val n = s + (a - s) * .15; smooth = n
        if (n < low) low = n else if (n - low >= 5) { climb += n - low; low = n }
    }

    /** Metres per second over about the last half minute, or null when standing still. */
    fun speedNow(now: Long): Double? {
        if (now - (last?.time ?: return null) > 15_000) return null
        val t = recent.sumOf { it.third } / 1000; return if (t < 5) null else recent.sumOf { it.second } / t
    }
    private companion object { const val SLOWEST = .5 }
}

// ---- body numbers -----------------------------------------------------------------------------

/** Everything here is an estimate of energy on top of what your body uses at rest. */
object Burn {
    const val USUAL_KG = 70.0
    const val USUAL_CM = 170

    /** Based on the American College of Sports Medicine formulas for walking and running. */
    fun move(m: Move, meters: Double, movingSec: Int, climb: Double, kg: Double): Double {
        if (meters <= 0) return 0.0
        return when (m) {
            Move.WALK, Move.HIKE -> kg * (.5 * meters / 1000 + .009 * climb)
            Move.RUN -> kg * (1.0 * meters / 1000 + .0045 * climb)
            Move.RIDE -> { val kmh = if (movingSec > 0) meters / movingSec * 3.6 else 0.0
                kg * movingSec / 3600.0 * when { kmh < 16 -> 3.0; kmh < 19 -> 5.8; kmh < 22.5 -> 7.0; kmh < 26 -> 9.0; else -> 11.0 } }
        }
    }
    fun steps(steps: Int, cm: Int, kg: Double) = move(Move.WALK, steps * Steps.length(Move.WALK, cm), 0, 0.0, kg)
    /** Body-weight training. Time standing around in a set is not counted without limit. */
    fun set(s: SetSpec, seconds: Int, kg: Double) = kg * min(seconds, Planner.workSeconds(s) * 2) / 3600.0 * 5.0
}

object Steps {
    /** Metres per step. */
    fun length(m: Move, cm: Int) = cm / 100.0 * if (m == Move.RUN) .6 else .414

    /**
     * Steps between two readings of the phone's counter, shared out over the days they belong to.
     * The counter starts again from zero when the phone restarts.
     */
    fun between(oldCount: Long, oldAt: Long, count: Long, at: Long, restarted: Boolean, zone: ZoneId): Map<LocalDate, Int> {
        val steps = if (restarted || count < oldCount) count else count - oldCount
        if (steps <= 0 || at <= oldAt) return emptyMap()
        val from = Instant.ofEpochMilli(oldAt).atZone(zone).toLocalDate(); val to = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        // No reading for days means there is no honest way to say when they happened.
        if (from.plusDays(2).isBefore(to)) return mapOf(to to steps.coerceAtMost(60_000).toInt())
        val out = linkedMapOf<LocalDate, Int>(); var left = steps; var d = from
        while (d < to) { val end = d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(); val start = max(oldAt, d.atStartOfDay(zone).toInstant().toEpochMilli())
            val n = (steps * (end - start).toDouble() / (at - oldAt)).roundToLong().coerceIn(0, left); if (n > 0) out[d] = n.toInt(); left -= n; d = d.plusDays(1) }
        if (left > 0) out[to] = left.toInt()
        return out
    }
}

fun formatKm(meters: Double): String = String.format(java.util.Locale.US, if (meters < 99_950) "%.2f" else "%.1f", floor(meters / 10) / 100)
fun formatClock(sec: Int): String = if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, sec / 60 % 60, sec % 60) else "%d:%02d".format(sec / 60, sec % 60)
/** Time for one kilometre. */
fun formatPace(metersPerSec: Double?): String = if (metersPerSec == null || metersPerSec < .3) "–:––" else formatClock((1000 / metersPerSec).roundToInt())

// ---- training modes ---------------------------------------------------------------------------

/** Different ways to train, built from your own numbers and only from moves that are fine for you. */
enum class Mode(val label: String, val line: String) {
    TABATA("Tabata", "20 seconds all out, 10 seconds rest. Eight times."),
    INTERVALS("Intervals", "40 seconds on, 20 off, through every move."),
    EVERY_MINUTE("Every minute", "A new set starts each minute. Finish early, rest longer."),
    MAX_ROUNDS("Max rounds", "Eight minutes on the clock. How many rounds can you do?"),
    LADDER("Ladder", "Climb up one step at a time, then come back down."),
    CORE("Core", "Everything between your ribs and your hips."),
    LEGS("Legs", "Strong legs carry everything else.");

    fun plan(maxes: Map<Exercise, Double>, who: Profile): WorkoutPlan {
        fun m(e: Exercise) = (maxes[e] ?: Planner.defaultMaxes().getValue(e)).coerceAtLeast(1.0)
        fun part(e: Exercise, share: Double) = max(if (e.timed) min(10, m(e).toInt()) else 1, (m(e) * share).roundToInt()).coerceAtLeast(1)
        val ok = who.allowed; val anchors = who.anchors
        val all = (anchors + listOf(Exercise.SITUP, Exercise.LUNGE, Exercise.PLANK, Exercise.BRIDGE).filter { it in ok }).distinct()
        /** A set against the clock. Holds simply last as long as the window. */
        fun burst(e: Exercise, on: Int, off: Int) = if (e.timed) SetSpec(e, on, off) else SetSpec(e, 0, off, on)
        fun loop(moves: List<Exercise>, rounds: Int, share: Double, rest: Int) = List(moves.size * rounds) { val e = moves[it % moves.size]; SetSpec(e, part(e, share).coerceAtMost(if (e.timed) 60 else 25), rest) }
        val sets = when (this) {
            TABATA -> { val two = anchors.take(2); List(8) { burst(two[it % two.size], 20, 10) } }
            INTERVALS -> { val moves = all.take(5); List(10) { burst(moves[it % moves.size], 40, 20) } }
            EVERY_MINUTE -> { val moves = all.take(2); List(10) { val e = moves[it % moves.size]; SetSpec(e, if (e.timed) part(e, .5).coerceAtMost(40) else part(e, .4).coerceAtMost(15), 0) } }
            MAX_ROUNDS -> loop(all.take(3), 40, .3, 0)
            LADDER -> { val e = anchors.first(); val top = (m(e) * .5).roundToInt().coerceIn(3, 10); ((1..top) + (top - 1 downTo 1)).map { SetSpec(e, if (e.timed) it * 5 else it, if (it < 4) 10 else 20) } }
            CORE -> loop(listOf(Exercise.SITUP, Exercise.PLANK, Exercise.BRIDGE).filter { it in ok }.ifEmpty { listOf(ok.first()) }, 3, .55, 30)
            LEGS -> loop(Profile.legOrder.filter { it in ok }.ifEmpty { listOf(ok.first()) }, 3, .5, 35)
        }
        val tidy = if (this == MAX_ROUNDS || this == EVERY_MINUTE) sets else sets.dropLast(1) + sets.last().copy(restSec = 0)
        return WorkoutPlan(label, line, tidy, "mode", totalSec = if (this == MAX_ROUNDS) 480 else 0, everyMinute = this == EVERY_MINUTE)
    }
}
