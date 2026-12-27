package forge.engine

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*
import kotlin.random.Random

/** Builds side-on stick figures from joint angles so whole sets can be simulated. */
private object Body {
    fun frame(t: Long, sh: Pt, el: Pt, wr: Pt, hip: Pt, kn: Pt, an: Pt, r: Random? = null, noise: Float = 0f, hidden: Set<Int> = emptySet()): PoseFrame {
        val pts = MutableList(33) { Pt(sh.x, sh.y - .08f) }
        listOf(11 to sh, 13 to el, 15 to wr, 23 to hip, 25 to kn, 27 to an).forEach { (i, p) ->
            for (o in 0..1) pts[i + o] = Pt(
                p.x + (r?.let { (it.nextFloat() - .5f) * 2 * noise } ?: 0f), p.y + (r?.let { (it.nextFloat() - .5f) * 2 * noise } ?: 0f),
                if (i in hidden) .1f else if (o == 0) .95f else .7f)
        }
        return PoseFrame(t, pts, 1.33f)
    }
    private fun rad(d: Float) = d * PI.toFloat() / 180
    /** Point making [deg] at the elbow/knee between two segments of given length, from a to c. */
    private fun mid(a: Pt, c: Pt, l1: Float, l2: Float, sign: Int): Pt {
        val d = hypot(c.x - a.x, c.y - a.y).coerceIn(.001f, l1 + l2 - .0001f)
        val k = (l1 * l1 - l2 * l2 + d * d) / (2 * d); val h = sqrt(max(0f, l1 * l1 - k * k))
        val ux = (c.x - a.x) / d; val uy = (c.y - a.y) / d
        return Pt(a.x + ux * k - uy * h * sign, a.y + uy * k + ux * h * sign)
    }
    fun pushup(t: Long, elbow: Float, sag: Float = 0f, r: Random? = null, noise: Float = 0f, hidden: Set<Int> = emptySet()): PoseFrame {
        val l = .13f; val reach = 2 * l * sin(rad(elbow / 2))
        val wr = Pt(.35f, .8f); val sh = Pt(.35f, .8f - reach); val an = Pt(1.05f, .78f)
        val hip = Pt(sh.x + (an.x - sh.x) * .42f, sh.y + (an.y - sh.y) * .42f + sag)
        val kn = Pt((hip.x + an.x) / 2, (hip.y + an.y) / 2)
        return frame(t, sh, mid(sh, wr, l, l, 1), wr, hip, kn, an, r, noise, hidden)
    }
    fun squat(t: Long, knee: Float, walk: Float = 0f, r: Random? = null, noise: Float = 0f): PoseFrame {
        val l = .2f; val an = Pt(.6f + walk, .9f)
        val bend = 180 - knee
        val kn = Pt(an.x + l * sin(rad(bend * .4f)), an.y - l * cos(rad(bend * .4f)))
        val hip = Pt(kn.x - l * sin(rad(bend * .6f)), kn.y - l * cos(rad(bend * .6f)))
        val lean = bend * .4f
        val sh = Pt(hip.x + .25f * sin(rad(lean)), hip.y - .25f * cos(rad(lean)))
        return frame(t, sh, Pt(sh.x + .08f, sh.y + .08f), Pt(sh.x + .15f, sh.y + .05f), hip, kn, an, r, noise)
    }
    fun situp(t: Long, torso: Float, r: Random? = null, noise: Float = 0f): PoseFrame {
        val hip = Pt(.6f, .85f); val an = Pt(.88f, .86f); val kn = mid(hip, an, .2f, .2f, -1)
        val sh = Pt(hip.x - .25f * cos(rad(torso)), hip.y - .25f * sin(rad(torso)))
        return frame(t, sh, Pt(sh.x + .05f, sh.y - .05f), Pt(sh.x + .02f, sh.y - .08f), hip, kn, an, r, noise)
    }
    fun plank(t: Long, sag: Float = 0f): PoseFrame {
        val sh = Pt(.35f, .66f); val an = Pt(1.05f, .78f)
        val hip = Pt(sh.x + (an.x - sh.x) * .42f, sh.y + (an.y - sh.y) * .42f + sag)
        return frame(t, sh, Pt(.35f, .8f), Pt(.25f, .8f), hip, Pt((hip.x + an.x) / 2, (hip.y + an.y) / 2), an)
    }
    fun standing(t: Long) = squat(t, 178f)
}

class RepCounterTest {
    private class Run(val c: RepCounter, val stepMs: Long = 50) {
        var t = 1000L; val events = mutableListOf<CountEvent>()
        lateinit var last: CounterState
        fun feed(ms: Long, f: (Long, Float) -> PoseFrame): Run {
            val n = (ms / stepMs).toInt().coerceAtLeast(1)
            for (i in 1..n) { t += stepMs; val r = c.update(f(t, i / n.toFloat())); last = r.state; events += r.events }
            return this
        }
        val misses get() = events.filterIsInstance<CountEvent.Missed>().map { it.reason }
    }
    private fun wave(p: Float, rest: Float, deep: Float) = rest + (deep - rest) * (1 - cos(2 * PI.toFloat() * p)) / 2

    private fun Run.pushups(n: Int, deep: Float = 72f, ms: Long = 1800, sag: Float = 0f, r: Random? = null, noise: Float = 0f) = apply {
        repeat(n) { feed(ms) { t, p -> Body.pushup(t, wave(p, 172f, deep), sag, r, noise) }; feed(250) { t, _ -> Body.pushup(t, 172f, 0f, r, noise) } }
    }
    private fun Run.readyPushup() = feed(1200) { t, _ -> Body.pushup(t, 172f) }

    @Test fun countsCleanPushups() { val r = Run(RepCounter(Exercise.PUSHUP)); r.readyPushup().pushups(10); assertEquals(10, r.last.reps); assertEquals(0, r.last.partials) }
    @Test fun countsCleanSquats() {
        val r = Run(RepCounter(Exercise.SQUAT)); r.feed(1200) { t, _ -> Body.squat(t, 176f) }
        repeat(12) { r.feed(2000) { t, p -> Body.squat(t, wave(p, 176f, 75f)) }; r.feed(200) { t, _ -> Body.squat(t, 176f) } }
        assertEquals(12, r.last.reps)
    }
    @Test fun countsCleanSitups() {
        val r = Run(RepCounter(Exercise.SITUP)); r.feed(1200) { t, _ -> Body.situp(t, 5f) }
        repeat(8) { r.feed(2400) { t, p -> Body.situp(t, wave(p, 5f, 75f)) }; r.feed(200) { t, _ -> Body.situp(t, 5f) } }
        assertEquals(8, r.last.reps)
    }
    @Test fun halfRepsDoNotCount() { val r = Run(RepCounter(Exercise.PUSHUP)); r.readyPushup().pushups(5, deep = 118f); assertEquals(0, r.last.reps); assertEquals(List(5) { Miss.TOO_SHALLOW }, r.misses) }
    @Test fun shallowSitupSaysComeHigher() {
        val r = Run(RepCounter(Exercise.SITUP)); r.feed(1200) { t, _ -> Body.situp(t, 5f) }
        r.feed(2400) { t, p -> Body.situp(t, wave(p, 5f, 42f)) }; r.feed(300) { t, _ -> Body.situp(t, 5f) }
        assertEquals(0, r.last.reps); assertEquals(listOf(Miss.NOT_HIGH_ENOUGH), r.misses)
    }
    @Test fun smallElbowBendsAreIgnored() { val r = Run(RepCounter(Exercise.PUSHUP)); r.readyPushup().pushups(6, deep = 150f); assertEquals(0, r.last.reps); assertEquals(0, r.last.partials) }
    @Test fun saggingBodyDoesNotCount() { val r = Run(RepCounter(Exercise.PUSHUP)); r.readyPushup().pushups(3, sag = .14f); assertEquals(0, r.last.reps); assertTrue(Miss.BODY_BENT in r.misses) }
    @Test fun bouncingTooFastDoesNotCount() { val r = Run(RepCounter(Exercise.PUSHUP), 33); r.readyPushup().pushups(4, ms = 330); assertEquals(0, r.last.reps) }
    @Test fun jitterNeverAddsReps() {
        for (seed in 1..20) {
            val rnd = Random(seed); val r = Run(RepCounter(Exercise.PUSHUP), 40)
            r.readyPushup().pushups(10, r = rnd, noise = .006f)
            assertEquals("seed $seed", 10, r.last.reps)
        }
    }
    @Test fun pausingHalfwayIsOneRep() {
        val r = Run(RepCounter(Exercise.PUSHUP)); val rnd = Random(3); r.readyPushup()
        r.feed(800) { t, p -> Body.pushup(t, 172 - 82 * p) }; r.feed(2500) { t, _ -> Body.pushup(t, 90f, 0f, rnd, .006f) }
        r.feed(500) { t, p -> Body.pushup(t, 90 - 15 * p) }; r.feed(900) { t, p -> Body.pushup(t, 75 + 97 * p) }; r.feed(400) { t, _ -> Body.pushup(t, 172f) }
        assertEquals(1, r.last.reps)
    }
    @Test fun gettingIntoPositionNeverCounts() {
        repeat(20) { k ->
            val r = Run(RepCounter(Exercise.PUSHUP)); val rnd = Random(k)
            r.feed(1500) { t, _ -> Body.standing(t) }
            r.feed(900) { t, p -> Body.squat(t, 178 - 110 * p) }
            r.feed(700) { t, p -> Body.pushup(t, 60 + 100 * p, .1f, rnd, .02f) }
            r.feed(500) { t, _ -> Body.pushup(t, 120 + rnd.nextFloat() * 50) }
            r.readyPushup()
            assertEquals(0, r.last.reps); assertEquals(Phase.ACTIVE, r.last.phase)
        }
    }
    @Test fun standingUpAfterSetAddsNothing() {
        val r = Run(RepCounter(Exercise.PUSHUP)); r.readyPushup().pushups(3)
        r.feed(500) { t, p -> Body.pushup(t, 172 - 60 * p) }; r.feed(2000) { t, _ -> Body.standing(t) }
        assertEquals(3, r.last.reps); assertEquals(Phase.SEARCHING, r.last.phase)
    }
    @Test fun squatAppIgnoresWalking() {
        val r = Run(RepCounter(Exercise.SQUAT)); r.feed(1200) { t, _ -> Body.squat(t, 176f) }
        repeat(6) { k -> r.feed(700) { t, p -> Body.squat(t, wave(p, 176f, 125f), .25f * (k + p) * (if (k < 3) 1 else -1)) } }
        assertEquals(0, r.last.reps)
    }
    @Test fun leavingAndReturningKeepsCount() {
        val r = Run(RepCounter(Exercise.PUSHUP)); r.readyPushup().pushups(4)
        r.feed(3000) { t, _ -> PoseFrame(t, emptyList(), 1.33f) }
        assertTrue(CountEvent.Lost in r.events)
        r.readyPushup().pushups(2); assertEquals(6, r.last.reps)
    }
    @Test fun briefDropoutIsForgiven() {
        val r = Run(RepCounter(Exercise.PUSHUP)); r.readyPushup().pushups(2)
        r.feed(200) { t, _ -> PoseFrame(t, emptyList(), 1.33f) }; r.pushups(2)
        assertEquals(4, r.last.reps)
    }
    @Test fun hiddenWristWaitsInsteadOfGuessing() {
        val r = Run(RepCounter(Exercise.PUSHUP)); r.feed(3000) { t, p -> Body.pushup(t, wave(p, 172f, 70f), hidden = setOf(15)) }
        assertEquals(0, r.last.reps); assertEquals("Step into view", r.last.hint)
    }
    @Test fun sameResultAtSlowAndFastFrameRates() { for (step in listOf(25L, 33L, 66L, 90L)) { val r = Run(RepCounter(Exercise.PUSHUP), step); r.readyPushup().pushups(8, ms = 2000); assertEquals("step $step", 8, r.last.reps) } }
    @Test fun comboBreaksOnHalfRep() { val r = Run(RepCounter(Exercise.PUSHUP)); r.readyPushup().pushups(5).pushups(1, deep = 118f).pushups(2); assertEquals(7, r.last.reps); assertEquals(5, r.last.bestCombo); assertEquals(2, r.last.combo) }
    @Test fun deepControlledRepsArePerfect() { val r = Run(RepCounter(Exercise.PUSHUP)); r.readyPushup().pushups(4, deep = 70f, ms = 2200); assertEquals(4, r.last.perfect) }
    @Test fun plankClockRunsAndStopsWithForm() {
        val r = Run(RepCounter(Exercise.PLANK)); r.feed(10_700) { t, _ -> Body.plank(t) }
        assertEquals(10_000f, r.last.holdMs.toFloat(), 150f)
        val before = r.last.holdMs
        r.feed(3000) { t, _ -> Body.plank(t, .12f) }
        assertEquals(before.toFloat(), r.last.holdMs.toFloat(), 250f); assertEquals("Lift your hips", r.last.hint)
        r.feed(2000) { t, _ -> Body.plank(t) }
        assertEquals(before + 2000f, r.last.holdMs.toFloat(), 400f); assertTrue(CountEvent.HoldResumed in r.events)
    }
    @Test fun plankHighHipsHint() { val r = Run(RepCounter(Exercise.PLANK)); r.feed(1000) { t, _ -> Body.plank(t, -.14f) }; assertEquals("Lower your hips", r.last.hint) }
    @Test fun plankPausesWhenOutOfView() {
        val r = Run(RepCounter(Exercise.PLANK)); r.feed(5700) { t, _ -> Body.plank(t) }; val h = r.last.holdMs
        r.feed(4000) { t, _ -> PoseFrame(t, emptyList(), 1.33f) }; assertEquals(h, r.last.holdMs)
    }
    @Test fun calibrationIsLearnedAndBounded() {
        val c = Calibration.learn(Exercise.PUSHUP, listOf(168f, 170f, 169f), listOf(80f, 82f, 84f)); assertEquals(90f, c.deep, .1f)
        val lazy = Calibration.learn(Exercise.PUSHUP, listOf(140f, 140f, 140f), listOf(130f, 130f, 130f)); assertEquals(105f, lazy.deep, .1f); assertEquals(148f, lazy.rest, .1f)
        assertEquals(Calibration.default(Exercise.SQUAT), Calibration.learn(Exercise.SQUAT, listOf(170f), listOf(80f)))
    }
    @Test fun setupGuideSpotsProblems() {
        assertNull(SetupGuide.check(Body.squat(0, 176f), .5f).takeIf { it != "Turn sideways to the phone" })
        assertEquals("Step into view", SetupGuide.check(PoseFrame(0, emptyList(), 1.33f), .5f))
        assertTrue(SetupGuide.check(Body.squat(0, 176f), .05f)!!.contains("dark"))
        assertEquals("Move back a little", SetupGuide.check(Body.squat(0, 176f, .8f), .5f))
    }
}
