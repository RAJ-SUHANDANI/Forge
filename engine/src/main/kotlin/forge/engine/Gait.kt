package forge.engine

import kotlin.math.*

/**
 * What the motion sensors say about the last few seconds. SHAKE is only a doubt, WILD is certain: nobody walks like that.
 * BLIND means the screen is off, so nobody is looking.
 */
enum class Look { WALK, SHAKE, WILD, WAIT, BLIND }

/**
 * Tells walking from a phone that is only being moved around. [score] was fitted on recordings of 51 people walking, running,
 * climbing stairs, typing, clapping, brushing teeth and eating, and of walks with the phone held up in the hand. Checked on recordings it had not seen.
 */
class Motion {
    private class Row(val t: Long, val x: Double, val y: Double, val z: Double, val turn: Double)
    private val rows = ArrayDeque<Row>(); private var last = Look.WAIT; private var checked = 0L; private var doubts = 0; private var gyro = false
    private var turn = 0.0; private var slot = -1L; private var n = 0; private var sx = 0.0; private var sy = 0.0; private var sz = 0.0; private var st = 0.0

    fun clear() { rows.clear(); last = Look.WAIT; checked = 0; doubts = 0; slot = -1; n = 0 }
    fun turned(x: Float, y: Float, z: Float) { gyro = true; turn = (x * x + y * y + z * z).toDouble() }
    /** Time in milliseconds, acceleration in m/s² with gravity. Averaged to 20 values a second, so every phone looks alike. */
    fun moved(t: Long, x: Float, y: Float, z: Float) {
        if (rows.isNotEmpty() && t - rows.last().t > 600) clear()
        val s = t / 50
        if (s != slot) { if (n > 0) rows.addLast(Row(slot * 50, sx / n, sy / n, sz / n, st / n)); slot = s; n = 0; sx = 0.0; sy = 0.0; sz = 0.0; st = 0.0 }
        n++; sx += x; sy += y; sz += z; st += turn
        while (rows.isNotEmpty() && t - rows.first().t > WINDOW) rows.removeFirst()
        if (rows.size >= 60 && t - checked >= 700) { checked = t; decide(value()) }
    }
    fun look() = last
    /** One odd moment does not end a walk, two in a row do. */
    private fun decide(v: Double) { val now = if (v > LIMIT) Look.WALK else if (v <= NEVER) Look.WILD else Look.SHAKE
        if (now == Look.WALK) { doubts = 0; last = now } else if (last != Look.WALK || ++doubts >= 2) { doubts = 0; last = now } }

    private fun value(): Double {
        val c = rows.size; val gx = rows.sumOf { it.x } / c; val gy = rows.sumOf { it.y } / c; val gz = rows.sumOf { it.z } / c; val g = sqrt(gx * gx + gy * gy + gz * gz).coerceAtLeast(1e-3)
        var up = 0.0; var all = 0.0; val size = DoubleArray(c)
        rows.forEachIndexed { i, r -> val x = r.x - gx; val y = r.y - gy; val z = r.z - gz; val v = (x * gx + y * gy + z * gz) / g; up += v * v; all += x * x + y * y + z * z; size[i] = sqrt(r.x * r.x + r.y * r.y + r.z * r.z) }
        val mean = size.average(); for (i in size.indices) size[i] -= mean; val spread = size.sumOf { it * it } / c + 1e-6
        val rhythm = (5..24).maxOf { k -> var s = 0.0; for (i in 0 until c - k) s += size[i] * size[i + k]; s / (c - k) / spread }
        return score(sqrt(all / c), up / all.coerceAtLeast(1e-9), if (gyro) sqrt(rows.sumOf { it.turn } / c) else .6, rhythm, g)
    }

    companion object {
        const val WINDOW = 4000L; const val LIMIT = -1.5; private const val NEVER = -90.0
        private val MID = doubleArrayOf(1.4008, .3251, .3872, .4528); private val WIDE = doubleArrayOf(.7716, .231, .856, .2783)
        private val W = doubleArrayOf(-.509, 3.3443, 1.2623, 1.6727, .9129, .4763, -1.9735, .1798, -1.2321, -1.8572, .4315, .0521, -.34, -.4136, 1.0305)

        /** Above [LIMIT] is walking. [force] and [spin] are averages, [upright] is the share that goes up and down, [rhythm] how well it repeats. */
        fun score(force: Double, upright: Double, spin: Double, rhythm: Double, gravity: Double): Double {
            // Nobody walks like this: spinning, falling or shaken with full strength.
            if (force > 28 || spin > 7 || gravity < 7 || force > 6 && upright < .14 || force > 10 && upright < .24 || spin > 5 && force < 13) return -99.0
            if (force < .6) return -9.0
            val v = doubleArrayOf(ln(force + .1), upright, ln(spin + .05), rhythm); for (i in v.indices) v[i] = (v[i] - MID[i]) / WIDE[i]
            var s = W[14]; var k = 4; for (i in 0..3) s += W[i] * v[i]
            for (i in 0..3) for (j in i..3) s += W[k++] * v[i] * v[j]
            return s
        }
    }
}

/**
 * Turns the phone's raw counter into steps you really walked. A walk has to last: [NEED] steps over [HOLD] in a normal rhythm.
 * Then the first steps count too. When the motion sensors have doubts, steps are kept aside instead of thrown away: they count
 * as soon as the doubt is gone, or when the rhythm has been steady for [SURE] steps, because no random movement does that.
 */
class Gait {
    private var last = 0L; private var start = 0L; private var held = 0; private var reports = 0; private var walking = false
    private var doubt = 0; private var doubtFrom = 0L
    /** The latest steps with their time, for the rhythm. */
    private val recent = ArrayDeque<Pair<Long, Int>>()

    fun add(at: Long, steps: Int, seen: Look = Look.BLIND): Int {
        if (steps <= 0) return 0
        // Some phones stamp a late report with an older time.
        val t = max(at, last); val gap = t - last; val first = last == 0L; last = t
        // With the screen off the phone saves steps up and reports many at once.
        if (!first && gap > PAUSE && steps >= 20 && seen != Look.WILD) { val open = held + doubt; drop(); walking = gap < 90_000; start = t; return min(steps + if (walking) open else 0, (gap * TOP / 1000).toInt()) }
        if (first || gap > PAUSE && steps * 1000.0 / gap < .8) { drop(); start = t - min(steps * 550L, max(gap, 0).takeIf { !first } ?: Long.MAX_VALUE) }
        if (seen == Look.WILD) { drop(); start = t; return 0 }
        recent.addLast(t to steps); while (t - recent.first().first > 7000 && recent.size > 1) recent.removeFirst()
        if (tooFast(t)) { drop(); start = t; return 0 }
        // Sensors that never come to a verdict must not hold up the count.
        val look = if (seen == Look.WAIT && t - start > 9000) Look.BLIND else seen
        if (look == Look.SHAKE) {
            if (doubt == 0) doubtFrom = t - min(steps * 550L, gap.takeIf { !first } ?: Long.MAX_VALUE); doubt += steps
            val span = t - doubtFrom
            if (doubt >= SURE && span >= 12_000 && doubt * 1000.0 / span in .9..2.9) { walking = true; return (doubt + held).also { doubt = 0; held = 0 } }
            return 0
        }
        if (walking) return (steps + doubt).also { doubt = 0 }
        held += steps; reports++; val span = t - start
        if (held < NEED || span < HOLD || look == Look.WAIT || reports < 2) return 0
        if (held * 1000.0 / span < .7) { held = 0; doubt = 0; start = t; return 0 }
        if (recent.size > 5 && recent.drop(1).sumOf { it.second } * 1000.0 / (t - recent.first().first).coerceAtLeast(1) > TOP) { held = 0; doubt = 0; start = t; return 0 }
        // A few unsure steps right before a walk belong to it, a long time of fiddling does not.
        walking = true; return (held + if (doubt <= 14) doubt else 0).also { held = 0; doubt = 0 }
    }
    private fun drop() { held = 0; reports = 0; doubt = 0; walking = false; recent.clear() }
    private fun tooFast(t: Long): Boolean { val span = t - recent.first().first; return span > 5000 && recent.drop(1).sumOf { it.second } * 1000.0 / span > TOP }

    companion object {
        const val NEED = 8; const val HOLD = 4000L; const val PAUSE = 3000L; const val TOP = 4.2; const val SURE = 30
        /** Steps the phone counted while the app was not running, minute by minute. Only minutes that belong to a walk count. */
        fun walks(minutes: Map<Long, Int>): Map<Long, Int> = minutes.filter { (m, n) -> n in 1..260 && (n >= 20 || n >= 6 && ((minutes[m - 1] ?: 0) >= 20 || (minutes[m + 1] ?: 0) >= 20)) }
    }
}
