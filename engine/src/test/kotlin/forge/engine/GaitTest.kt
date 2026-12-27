package forge.engine

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*
import kotlin.random.Random

class GaitTest {
    private fun walk(g: Gait, from: Long, n: Int, every: Long, look: Look = Look.WALK, r: Random = Random(1)): Pair<Int, Long> { var t = from; var got = 0; repeat(n) { t += every + r.nextLong(-40, 41); got += g.add(t, 1, look) }; return got to t }

    @Test fun aRealWalkCountsEveryStep() { for (every in listOf(330L, 420L, 550L, 750L, 1000L)) assertEquals("$every", 200, walk(Gait(), 1000, 200, every).first) }
    @Test fun aFewStepsAreNotAWalk() { val g = Gait(); var t = 1000L; var got = 0; repeat(20) { val (n, e) = walk(g, t, 6, 500); got += n; t = e + 8000 }; assertEquals(0, got) }
    @Test fun randomMovementNeverCounts() { val r = Random(3); val g = Gait(); var t = 1000L; var got = 0; repeat(400) { t += r.nextLong(300, 6000); got += g.add(t, 1, Look.BLIND) }; assertTrue("$got", got < 25) }
    @Test fun shakingNeverCounts() { assertEquals(0, walk(Gait(), 1000, 300, 500, Look.WILD).first); assertTrue(walk(Gait(), 1000, 300, 200, Look.BLIND).first < 25) }
    @Test fun nothingCountsUntilTheSensorsAreSure() { val g = Gait(); val (a, t) = walk(g, 1000, 15, 500, Look.WAIT); assertEquals(0, a); assertEquals(16, g.add(t + 500, 1, Look.WALK)) }
    @Test fun shakingAfterAWalkStopsTheCount() { val g = Gait(); val (a, t) = walk(g, 1000, 50, 500); assertEquals(50, a); val (b, u) = walk(g, t, 40, 500, Look.WILD); assertEquals(0, b); assertEquals(30, walk(g, u, 30, 500).first) }
    @Test fun sleepingPhoneReportsInBulk() { val g = Gait(); assertEquals(0, g.add(1000, 1)); assertEquals(111, g.add(61_000, 110)); assertEquals(0, g.add(600_000, 9)) }
    @Test fun phonesThatReportInSmallBatchesWorkToo() { val g = Gait(); var got = 0; var t = 1000L; repeat(30) { t += 4000; got += g.add(t, 7, Look.WALK) }; assertTrue("$got", got in 195..210) }
    @Test fun missedMinutesOnlyCountAsWalks() { assertEquals(mapOf(5L to 100, 6L to 110, 7L to 15), Gait.walks(mapOf(1L to 12, 5L to 100, 6L to 110, 7L to 15, 20L to 18, 30L to 300))) }

    private fun look(sec: Int, f: (Double) -> DoubleArray): Look { val m = Motion(); for (i in 0 until sec * 50) { val v = f(i / 50.0); m.turned(v[3].toFloat(), v[4].toFloat(), v[5].toFloat()); m.moved(i * 20L, v[0].toFloat(), v[1].toFloat(), v[2].toFloat()) }; return m.look() }
    @Test fun motionTellsWalkingFromShaking() {
        assertEquals(Look.WAIT, look(2) { doubleArrayOf(0.0, 0.0, 9.8, .0, .0, .0) })
        assertEquals(Look.WALK, look(6) { t -> doubleArrayOf(2 * sin(2 * PI * .95 * t), 1.0 * cos(2 * PI * 1.9 * t), 9.8 + 4 * sin(2 * PI * 1.9 * t), 1.2 * sin(2 * PI * .95 * t), .4, .2) })
        assertEquals(Look.WILD, look(6) { t -> doubleArrayOf(14 * sin(2 * PI * 3 * t), 2.0, 9.8 + 2 * sin(2 * PI * 3 * t), 1.0, .5, .3) })
        assertEquals(Look.SHAKE, look(6) { doubleArrayOf(.1, .1, 9.8, .0, .0, .0) })
    }
    /** A phone held in a hand and shaken: strong, mostly sideways or turning, in every direction. Faster shaking than this is caught by its speed. */
    @Test fun aShakenPhoneIsCaught() {
        val r = Random(7); var fooled = 0
        repeat(300) { val hz = r.nextDouble(1.8, 3.7); val a = r.nextDouble(5.0, 22.0); val turn = r.nextDouble(2.0, 14.0); val dir = r.nextDouble(0.0, 2 * PI); val lift = r.nextDouble(-.6, .6)
            if (look(6) { t -> val s = sin(2 * PI * hz * t); val tilt = turn / (2 * PI * hz) * cos(2 * PI * hz * t); doubleArrayOf(a * s * cos(dir) * sqrt(1 - lift * lift) + 9.8 * sin(tilt), a * s * sin(dir) * sqrt(1 - lift * lift), 9.8 * cos(tilt) + a * lift * s, turn * s, .5, .3) } == Look.WALK) fooled++ }
        assertTrue("fooled $fooled of 300", fooled < 45)
    }

    /** The sensors being unsure must never lose a real walk, only delay it. */
    @Test fun doubtOnlyDelaysASteadyWalk() {
        val (n, _) = walk(Gait(), 1000, 200, 520, Look.SHAKE); assertTrue("$n", n >= 180)
        val g = Gait(); val r = Random(4); var t = 1000L; var got = 0; repeat(300) { t += 520 + r.nextLong(-60, 61); got += g.add(t, 1, if (r.nextInt(3) == 0) Look.SHAKE else Look.WALK) }; assertTrue("$got", got >= 295)
    }
    @Test fun fiddlingInDoubtDoesNotCount() { val r = Random(5); val g = Gait(); var t = 1000L; var got = 0; repeat(200) { val n = r.nextInt(3, 14); repeat(n) { t += r.nextLong(250, 900); got += g.add(t, 1, Look.SHAKE) }; t += r.nextLong(5000, 30_000) }; assertEquals(0, got) }
    @Test fun silentSensorsDoNotBlockTheCount() { val (n, _) = walk(Gait(), 1000, 100, 550, Look.WAIT); assertEquals(100, n) }
    /** Step chips differ: one report per step, small bunches, big bunches, late or uneven ones. All must give the same walk. */
    @Test fun everyKindOfStepChipWorks() {
        for (look in listOf(Look.WALK, Look.BLIND)) for (bunch in listOf(1, 2, 4, 7, 10, 15, 25)) for (every in listOf(450L, 550L, 700L)) for (jitter in listOf(0L, 900L)) {
            val r = Random(bunch); val g = Gait(); var got = 0; val total = 300 / bunch * bunch
            for (k in 1..total / bunch) got += g.add(100_000 + k * bunch * every + if (jitter > 0) r.nextLong(jitter) else 0, bunch, look)
            assertTrue("$look, $bunch at once, every $every, late $jitter: $got of $total", got >= total - 2 * bunch - 3 && got <= total)
        }
    }
    @Test fun aWalkWithThePhoneHeldUpLooksLikeWalking() {
        // Typical numbers of 22 recorded walks with the phone in front of the chest.
        for ((force, up, spin, beat) in listOf(listOf(1.2, .4, .3, .5), listOf(1.4, .5, .34, .6), listOf(1.9, .55, .4, .7), listOf(2.2, .56, .54, .73), listOf(2.7, .65, .7, .85))) assertTrue("$force", Motion.score(force, up, spin, beat, 9.8) > Motion.LIMIT)
        assertTrue(Motion.score(1.1, .15, .5, .2, 9.8) < Motion.LIMIT)
    }
    @Test fun phonesWithoutAGyroscopeWork() { val m = Motion(); for (i in 0 until 300) { val t = i / 50.0; m.moved(i * 20L, (1.2 * sin(2 * PI * .95 * t)).toFloat(), 5f, (8.4 + 2.5 * sin(2 * PI * 1.9 * t)).toFloat()) }; assertEquals(Look.WALK, m.look()) }
}
