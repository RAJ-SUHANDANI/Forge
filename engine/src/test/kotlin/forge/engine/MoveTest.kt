package forge.engine

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.random.Random

class MoveTest {
    private val lat0 = 28.6; private val lon0 = 77.2
    private val mLat = 1 / 111_194.9; private val mLon = mLat / Math.cos(Math.toRadians(lat0))
    private fun fix(sec: Double, east: Double, north: Double = 0.0, acc: Float = 5f, alt: Double? = null) = Fix((sec * 1000).toLong(), lat0 + north * mLat, lon0 + east * mLon, acc, alt)

    @Test fun distanceIsRight() { assertEquals(1000.0, Geo.meters(Spot(lat0, lon0), Spot(lat0, lon0 + 1000 * mLon)), 2.0); assertEquals(343_500.0, Geo.meters(Spot(51.5074, -.1278), Spot(48.8566, 2.3522)), 1500.0) }
    @Test fun steadyRunIsMeasured() {
        val t = Track(Move.RUN); for (s in 0..1000) t.add(fix(s.toDouble(), s * 3.0))
        assertEquals(3000.0, t.meters, 15.0); assertEquals(1000.0, t.movingSec.toDouble(), 5.0); assertTrue(t.splits.size in 2..3); t.splits.forEach { assertEquals(333.0, it.toDouble(), 3.0) }
        assertEquals(3.0, t.speedNow(1_000_000)!!, .1); assertNull(t.speedNow(1_030_000))
    }
    @Test fun noisyRunStaysCloseToTheTruth() { for (seed in 1..20) {
        val r = Random(seed); val t = Track(Move.RUN); var ex = 0.0; var ey = 0.0
        for (s in 0..1200) { ex = ex * .95 + (r.nextDouble() - .5) * 1.6; ey = ey * .95 + (r.nextDouble() - .5) * 1.6; t.add(fix(s.toDouble(), s * 2.8 + ex, ey, 8f)) }
        assertTrue("$seed ${t.meters}", abs(t.meters - 3360) < 3360 * .04) } }
    @Test fun standingStillAddsAlmostNothing() { for (seed in 1..20) {
        val r = Random(seed); val t = Track(Move.WALK); var ex = 0.0; var ey = 0.0
        for (s in 0..600) { ex = ex * .97 + (r.nextDouble() - .5) * 1.2; ey = ey * .97 + (r.nextDouble() - .5) * 1.2; t.add(fix(s.toDouble(), ex, ey, 12f)) }
        assertTrue("$seed ${t.meters}", t.meters < 40) } }
    @Test fun jumpsAndCarsDoNotCount() {
        val t = Track(Move.RUN); for (s in 0..60) t.add(fix(s.toDouble(), s * 3.0)); val m = t.meters
        assertFalse(t.add(fix(61.0, 900.0))); assertEquals(m, t.meters, 0.0); t.add(fix(63.0, 189.0)); assertEquals(189.0, t.meters, 6.0)
        val car = Track(Move.WALK); for (s in 0..600) car.add(fix(s.toDouble(), s * 15.0)); assertTrue("${car.meters}", car.meters < 50)
    }
    @Test fun lateGpsCatchesUpWithoutLosingTheWay() {
        // The signal hangs for a moment while you walk on, then shows the right place again.
        val t = Track(Move.WALK); for (s in 0..300) t.add(fix(s.toDouble(), if (s in 100..125) 100 * 1.4 + (s - 100) * .2 else s * 1.4)); assertEquals(420.0, t.meters, 12.0); assertEquals(1, t.lines.size)
    }
    @Test fun badReadingsAreIgnored() { val t = Track(Move.RUN); assertFalse(t.add(fix(0.0, 0.0, acc = 80f))); assertFalse(t.add(Fix(0, Double.NaN, 0.0, 3f))); assertTrue(t.add(fix(1.0, 0.0))); assertFalse(t.add(fix(1.0, 50.0))); assertEquals(0.0, t.meters, 0.0) }
    @Test fun theWayDuringAPauseIsNotCounted() {
        val t = Track(Move.WALK); for (s in 0..100) t.add(fix(s.toDouble(), s * 1.4)); t.breakLine(); for (s in 0..100) t.add(fix(400.0 + s, 1000 + s * 1.4))
        assertEquals(280.0, t.meters, 10.0); assertEquals(2, t.lines.size)
    }
    @Test fun waitingAtALightDoesNotCountAsMoving() {
        val t = Track(Move.RUN); for (s in 0..100) t.add(fix(s.toDouble(), s * 3.0)); for (s in 101..220) t.add(fix(s.toDouble(), 300.0)); for (s in 221..320) t.add(fix(s.toDouble(), 300 + (s - 220) * 3.0))
        assertEquals(200.0, t.movingSec.toDouble(), 15.0)
    }
    @Test fun climbNeedsARealHill() {
        val r = Random(3); val flat = Track(Move.HIKE); for (s in 0..900) flat.add(fix(s.toDouble(), s * 1.4, alt = 200 + (r.nextDouble() - .5) * 6)); assertTrue("${flat.climb}", flat.climb < 6)
        val hill = Track(Move.HIKE); for (s in 0..900) hill.add(fix(s.toDouble(), s * 1.4, alt = 200 + s * .1 + (r.nextDouble() - .5) * 6)); assertEquals(90.0, hill.climb, 14.0)
    }
    @Test fun routeTextKeepsTheRoute() {
        val r = Random(9); val a = List(3) { List(200) { Spot(-89 + r.nextDouble() * 178, -179 + r.nextDouble() * 358) } }; val b = Geo.decode(Geo.encode(a))
        assertEquals(3, b.size); a.flatten().zip(b.flatten()).forEach { (x, y) -> assertEquals(x.lat, y.lat, 1e-5); assertEquals(x.lon, y.lon, 1e-5) }
        assertEquals(emptyList<Any>(), Geo.decode("")); assertEquals("_p~iF~ps|U_ulLnnqC_mqNvxq`@", Geo.encode(listOf(listOf(Spot(38.5, -120.2), Spot(40.7, -120.95), Spot(43.252, -126.453)))))
        assertTrue(runCatching { Geo.decode("_p~iF~") }.isFailure)
    }
    @Test fun calorieEstimatesAreSensible() {
        assertEquals(350.0, Burn.move(Move.RUN, 5000.0, 1800, 0.0, 70.0), 1.0); assertEquals(175.0, Burn.move(Move.WALK, 5000.0, 3600, 0.0, 70.0), 1.0)
        assertEquals(245.0, Burn.steps(10_000, 170, 70.0), 10.0); assertEquals(0.0, Burn.move(Move.RIDE, 0.0, 0, 0.0, 70.0), 0.0)
        assertTrue(Burn.set(SetSpec(Exercise.SQUAT, 10, 0), 9999, 70.0) < 10)
    }

    private val zone = ZoneId.of("Asia/Kolkata"); private val day = LocalDate.of(2027, 3, 1)
    private fun at(d: LocalDate, h: Int, m: Int = 0) = d.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
    @Test fun stepsBelongToTheRightDay() {
        assertEquals(mapOf(day to 300), Steps.between(1000, at(day, 9), 1300, at(day, 10), false, zone))
        assertEquals(mapOf(day to 50, day.plusDays(1) to 50), Steps.between(0, at(day, 23, 30), 100, at(day.plusDays(1), 0, 30), false, zone))
        assertEquals(mapOf(day to 80), Steps.between(5000, at(day, 9), 80, at(day, 10), false, zone))
        assertEquals(mapOf(day to 6000), Steps.between(5000, at(day, 9), 6000, at(day, 10), true, zone))
        assertEquals(emptyMap<LocalDate, Int>(), Steps.between(5, at(day, 9), 5, at(day, 10), false, zone)); assertEquals(emptyMap<LocalDate, Int>(), Steps.between(5, at(day, 9), 50, at(day, 8), false, zone))
        assertEquals(setOf(day.plusDays(9)), Steps.between(0, at(day, 9), 900, at(day.plusDays(9), 9), false, zone).keys)
        for (n in 1L..50) assertEquals(n.toInt(), Steps.between(0, at(day, 20), n, at(day.plusDays(1), 7), false, zone).values.sum())
    }
    @Test fun runWalkIntervalsAddUp() {
        assertEquals(Interval(false, 0, 6, 180), Intervals.at(0, 6)); assertEquals(Interval(true, 1, 6, 60), Intervals.at(180, 6)); assertEquals(Interval(false, 1, 6, 90), Intervals.at(240, 6))
        assertEquals(Interval(true, 2, 6, 60), Intervals.at(330, 6)); assertNotNull(Intervals.at(Intervals.total(6) - 1, 6)); assertNull(Intervals.at(Intervals.total(6), 6))
    }
    @Test fun numbersReadWell() { assertEquals("5.00", formatKm(5003.0)); assertEquals("4.99", formatKm(4999.0)); assertEquals("5:33", formatPace(3.0)); assertEquals("–:––", formatPace(null)); assertEquals("1:01:05", formatClock(3665)) }

    @Test fun modesAlwaysFitYou() {
        for (k in listOf(1.0, 6.0, 40.0, 200.0)) for (care in listOf(emptySet(), setOf(Care.KNEES), Care.entries.toSet())) for (mode in Mode.entries) {
            val who = Profile(care = care); val p = mode.plan(Exercise.entries.associateWith { k }, who); val n = "$mode $k $care"
            assertTrue(n, p.sets.size >= 3); assertTrue(n, p.exercises.all { it in who.allowed }); assertTrue(n, p.sets.all { it.target > 0 || it.limitSec > 0 }); assertTrue("$n ${p.minutes}", p.minutes in 1..30)
        }
        assertEquals(4, Mode.TABATA.plan(emptyMap(), Profile()).minutes); assertEquals(8, Mode.MAX_ROUNDS.plan(emptyMap(), Profile()).minutes); assertEquals(10, Mode.EVERY_MINUTE.plan(emptyMap(), Profile()).minutes)
    }
    @Test fun aRealWalkCountsForTheDay() { assertTrue(Move.WALK.counts(1000.0, 500)); assertTrue(Move.WALK.counts(400.0, 600)); assertFalse(Move.RUN.counts(300.0, 90)); assertFalse(Move.RIDE.counts(1500.0, 300)) }
}
