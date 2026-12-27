package forge.engine

import kotlin.math.abs

/** Joint angle at rest and at full depth. For sit-ups this is the torso's steepness. */
data class Calibration(val rest: Float, val deep: Float) {
    companion object {
        fun default(e: Exercise) = when (e) {
            Exercise.PUSHUP -> Calibration(160f, 95f)
            Exercise.SQUAT -> Calibration(168f, 98f)
            Exercise.SITUP -> Calibration(15f, 58f)
            else -> Calibration(180f, 155f)
        }

        /** Learn from good practice reps, but never accept limits loose enough to pass half reps. */
        fun learn(e: Exercise, rests: List<Float>, deeps: List<Float>): Calibration {
            val d = default(e)
            if (e.timed || !e.camera || rests.size < 3 || deeps.size < 3) return d
            val rest = rests.sorted()[rests.size / 2]
            val deep = deeps.sorted()[deeps.size / 2]
            return when (e) {
                Exercise.PUSHUP -> Calibration((rest - 3).coerceIn(148f, 170f), (deep + 8).coerceIn(75f, 105f))
                Exercise.SQUAT -> Calibration((rest - 3).coerceIn(155f, 172f), (deep + 8).coerceIn(75f, 108f))
                else -> Calibration((rest + 3).coerceIn(8f, 25f), (deep - 8).coerceIn(48f, 72f))
            }
        }
    }
}

enum class Miss(val spoken: String) {
    TOO_SHALLOW("Go lower"), NOT_HIGH_ENOUGH("Come up higher"), BODY_BENT("Keep your body straight"), TOO_FAST("Slow it down")
}

enum class Phase { SEARCHING, GET_READY, ACTIVE }

sealed interface CountEvent {
    data object Ready : CountEvent
    data class Rep(val number: Int, val perfect: Boolean, val combo: Int, val durationMs: Long, val depth: Float) : CountEvent
    data class Missed(val reason: Miss) : CountEvent
    data class HoldBroken(val hint: String) : CountEvent
    data object HoldResumed : CountEvent
    data object Lost : CountEvent
}

data class CounterState(
    val phase: Phase = Phase.SEARCHING,
    val reps: Int = 0,
    val partials: Int = 0,
    val perfect: Int = 0,
    val combo: Int = 0,
    val bestCombo: Int = 0,
    val holdMs: Long = 0,
    /** 0 = start position, 1 = full depth. */
    val effort: Float = 0f,
    val formGood: Boolean = true,
    val hint: String? = null,
)

data class CounterResult(val state: CounterState, val events: List<CountEvent>)

/**
 * Turns body positions into counted reps.
 *
 * A rep is: start position -> full depth -> start position, with the body in the right shape.
 * Counting only opens after the start position has been held, so getting down onto the floor never counts.
 */
class RepCounter(
    val exercise: Exercise,
    private val calibration: Calibration = Calibration.default(exercise),
    private val style: PushupStyle = PushupStyle.FULL,
) {
    init { require(exercise.camera) { "$exercise is counted by hand" } }
    private val smoother = PoseSmoother()
    private var s = CounterState()
    private var useLeft: Boolean? = null

    private var lastTime = -1L
    private var readySince = -1L
    private var badSince = -1L

    // The movement currently in progress
    private var moving = false
    private var moveStart = 0L
    private var peak = 0f
    private var bentFrames = 0
    private var moveFrames = 0
    private var restShoulderY = 0f
    private var maxShoulderDrop = 0f
    private var restAnkle: Pt? = null
    private var lastRepAt = -10_000L

    private var holding = false
    private var holdBadSince = -1L

    /** Raw angles, for calibration. */
    var lastAngle = 0f; private set
    val repDeepest = mutableListOf<Float>()
    val repRests = mutableListOf<Float>()

    fun update(raw: PoseFrame): CounterResult {
        val events = mutableListOf<CountEvent>()
        val now = raw.timeMs
        if (lastTime >= 0 && now <= lastTime) return CounterResult(s, events)
        val gap = if (lastTime < 0) 0 else now - lastTime
        lastTime = now
        if (gap > 800) cancelMove()

        val side = if (raw.hasBody) pickSide(smoother.smooth(raw)) else null
        if (side == null || !visible(side)) {
            holdTick(false, now, 0, null, events)
            markBad(now, events, "Step into view")
            return CounterResult(s, events)
        }

        val posture = posture(side)
        if (exercise == Exercise.PLANK) plank(side, posture, now, gap, events)
        else reps(side, posture, now, events)
        return CounterResult(s, events)
    }

    // ---- reps -------------------------------------------------------------------------------

    private fun reps(b: Side, posture: String?, now: Long, events: MutableList<CountEvent>) {
        val angle = primaryAngle(b)
        lastAngle = angle
        val effort = ((angle - calibration.rest) / (calibration.deep - calibration.rest)).coerceIn(0f, 1.6f)
        val torso = Geometry.distance(b.shoulder, b.hip).coerceAtLeast(0.01f)
        s = s.copy(effort = effort)

        if (posture != null) {
            cancelMove()
            markBad(now, events, posture)
            return
        }
        badSince = -1

        val straight = bodyStraight(b)
        if (s.phase != Phase.ACTIVE) {
            // Hold the start position for a moment before anything can count.
            if (effort < REST && straight) {
                if (readySince < 0) readySince = now
                s = s.copy(phase = Phase.GET_READY, hint = "Hold it there")
                if (now - readySince >= READY_MS) {
                    s = s.copy(phase = Phase.ACTIVE, hint = null, formGood = true)
                    restShoulderY = b.shoulder.y
                    restAnkle = b.ankle
                    events += CountEvent.Ready
                }
            } else {
                readySince = -1
                s = s.copy(phase = Phase.GET_READY, hint = startHint(straight))
            }
            return
        }

        s = s.copy(formGood = straight, hint = if (straight) null else Miss.BODY_BENT.spoken)

        if (!moving) {
            if (effort < REST) {
                restShoulderY += 0.2f * (b.shoulder.y - restShoulderY)
                restAnkle = b.ankle
            } else {
                moving = true; moveStart = now; peak = effort
                bentFrames = 0; moveFrames = 0; maxShoulderDrop = 0f
                repDeepestCandidate = angle
            }
            return
        }

        moveFrames++
        if (!straight) bentFrames++
        if (effort > peak) { peak = effort; repDeepestCandidate = angle }
        maxShoulderDrop = maxOf(maxShoulderDrop, (b.shoulder.y - restShoulderY) / torso)

        val ankle = restAnkle
        if (exercise == Exercise.SQUAT && ankle != null && Geometry.distance(ankle, b.ankle) > 0.6f * torso) {
            cancelMove(); s = s.copy(hint = "Keep your feet still"); restAnkle = b.ankle
            return
        }
        if (now - moveStart > 12_000) { cancelMove(); return }
        if (effort < REST) finishMove(now, angle, events)
    }

    private var repDeepestCandidate = 0f

    private fun finishMove(now: Long, restAngle: Float, events: MutableList<CountEvent>) {
        val duration = now - moveStart
        val depth = peak
        moving = false
        // Arms can bend without the body moving; a real push-up or squat lowers the shoulders.
        val lowered = if (exercise == Exercise.SITUP) 1f else maxShoulderDrop
        when {
            depth < 0.45f || lowered < 0.07f -> return
            depth < 1f || lowered < 0.13f -> miss(if (exercise == Exercise.SITUP) Miss.NOT_HIGH_ENOUGH else Miss.TOO_SHALLOW, events)
            bentFrames * 2 > moveFrames -> miss(Miss.BODY_BENT, events)
            duration < MIN_REP_MS || now - lastRepAt < MIN_REP_MS -> miss(Miss.TOO_FAST, events)
            else -> {
                lastRepAt = now
                repDeepest += repDeepestCandidate
                repRests += restAngle
                val perfect = depth >= 1.06f && duration >= 1200 && bentFrames == 0
                val combo = s.combo + 1
                s = s.copy(
                    reps = s.reps + 1, perfect = s.perfect + if (perfect) 1 else 0,
                    combo = combo, bestCombo = maxOf(s.bestCombo, combo),
                )
                events += CountEvent.Rep(s.reps, perfect, combo, duration, depth)
            }
        }
    }

    private fun miss(why: Miss, events: MutableList<CountEvent>) {
        s = s.copy(partials = s.partials + 1, combo = 0, hint = why.spoken)
        events += CountEvent.Missed(why)
    }

    private fun cancelMove() { moving = false; peak = 0f }

    // ---- plank ------------------------------------------------------------------------------

    private fun plank(b: Side, posture: String?, now: Long, gap: Long, events: MutableList<CountEvent>) {
        val line = Geometry.angle(b.shoulder, b.hip, b.ankle)
        lastAngle = line
        val hint = posture ?: if (line >= calibration.deep) null else if (hipBelowLine(b)) "Lift your hips" else "Lower your hips"
        val good = hint == null
        s = s.copy(effort = ((line - 120f) / 60f).coerceIn(0f, 1f))
        if (s.phase != Phase.ACTIVE) {
            if (good) {
                if (readySince < 0) readySince = now
                s = s.copy(phase = Phase.GET_READY, hint = "Hold it there")
                if (now - readySince >= READY_MS) {
                    s = s.copy(phase = Phase.ACTIVE, hint = null, formGood = true)
                    holding = true; holdBadSince = -1
                    events += CountEvent.Ready
                }
            } else {
                readySince = -1
                s = s.copy(phase = Phase.GET_READY, hint = hint)
            }
            return
        }
        holdTick(good, now, gap, hint, events)
    }

    /** The clock forgives a short wobble, then stops until the position is good again. */
    private fun holdTick(good: Boolean, now: Long, gap: Long, hint: String?, events: MutableList<CountEvent>) {
        if (exercise != Exercise.PLANK || s.phase != Phase.ACTIVE) return
        if (good) {
            holdBadSince = -1
            if (!holding) { holding = true; events += CountEvent.HoldResumed }
            s = s.copy(holdMs = s.holdMs + gap.coerceAtMost(300), formGood = true, hint = null)
        } else {
            if (holdBadSince < 0) holdBadSince = now
            if (holding && now - holdBadSince > HOLD_GRACE_MS) {
                holding = false
                events += CountEvent.HoldBroken(hint ?: "Get back in position")
            }
            s = s.copy(formGood = false, hint = hint ?: s.hint)
        }
    }

    // ---- body shape -------------------------------------------------------------------------

    private fun primaryAngle(b: Side) = when (exercise) {
        Exercise.PUSHUP -> Geometry.angle(b.shoulder, b.elbow, b.wrist)
        Exercise.SQUAT -> Geometry.angle(b.hip, b.knee, b.ankle)
        Exercise.SITUP -> if (b.shoulder.y < b.hip.y) Geometry.steepness(b.shoulder, b.hip) else 0f
        else -> Geometry.angle(b.shoulder, b.hip, b.ankle)
    }

    private fun bodyStraight(b: Side) = when (exercise) {
        Exercise.PUSHUP -> Geometry.angle(b.shoulder, b.hip, if (style == PushupStyle.KNEE) b.knee else b.ankle) > 143f
        else -> true
    }

    /** Null when the body is in the general position for this exercise, otherwise what to do. */
    private fun posture(b: Side): String? {
        val torsoSteep = Geometry.steepness(b.shoulder, b.hip)
        val torso = Geometry.distance(b.shoulder, b.hip)
        return when (exercise) {
            Exercise.PUSHUP -> {
                val limit = if (style == PushupStyle.INCLINE) 65f else 45f
                if (torsoSteep > limit) "Get into push-up position"
                else if (b.wrist.y < b.shoulder.y - 0.1f * torso) "Put your hands on the floor" else null
            }
            Exercise.SQUAT -> when {
                b.hip.y > b.ankle.y - 0.25f * torso || torsoSteep < 25f || b.shoulder.y > b.hip.y -> "Stand up tall, side-on"
                else -> null
            }
            Exercise.SITUP -> when {
                Geometry.angle(b.hip, b.knee, b.ankle) > 145f -> "Lie down and bend your knees"
                // Hips must be on the floor, about level with the feet.
                abs(b.hip.y - b.ankle.y) > 0.6f * torso -> "Lie down and bend your knees"
                else -> null
            }
            else -> when {
                torsoSteep > 35f -> "Get into plank position"
                b.shoulder.y > b.elbow.y - 0.25f * torso -> "Push up off the floor"
                else -> null
            }
        }
    }

    private fun startHint(straight: Boolean) = when {
        !straight -> Miss.BODY_BENT.spoken
        exercise == Exercise.PUSHUP -> "Straighten your arms"
        exercise == Exercise.SQUAT -> "Stand up tall"
        else -> "Lie back to start"
    }

    private fun hipBelowLine(b: Side): Boolean {
        val dx = b.ankle.x - b.shoulder.x
        if (abs(dx) < 1e-4f) return false
        return b.hip.y > b.shoulder.y + (b.ankle.y - b.shoulder.y) * (b.hip.x - b.shoulder.x) / dx
    }

    // ---- tracking ---------------------------------------------------------------------------

    private fun markBad(now: Long, events: MutableList<CountEvent>, hint: String) {
        readySince = -1
        if (badSince < 0) badSince = now
        if (exercise == Exercise.PLANK && s.phase == Phase.ACTIVE) {
            // A plank keeps its time; it only pauses.
            s = s.copy(hint = hint); return
        }
        if (now - badSince > LOST_MS || s.phase != Phase.ACTIVE) {
            if (s.phase == Phase.ACTIVE) events += CountEvent.Lost
            cancelMove()
            s = s.copy(phase = Phase.SEARCHING, hint = hint, formGood = true)
        }
    }

    private fun needed(b: Side) = when (exercise) {
        Exercise.PUSHUP -> listOf(b.shoulder, b.elbow, b.wrist, b.hip, if (style == PushupStyle.KNEE) b.knee else b.ankle)
        Exercise.SQUAT, Exercise.SITUP -> listOf(b.shoulder, b.hip, b.knee, b.ankle)
        else -> listOf(b.shoulder, b.elbow, b.hip, b.ankle)
    }

    private fun visible(b: Side) = needed(b).all { it.visibility > 0.4f }

    private fun pickSide(f: PoseFrame): Side {
        val l = side(f, true); val r = side(f, false)
        val diff = needed(l).sumOf { it.visibility.toDouble() } - needed(r).sumOf { it.visibility.toDouble() }
        val current = useLeft
        // Do not hop between sides unless the other one is clearly better.
        val left = if (current == null) diff >= 0 else if (current) diff > -0.8 else diff > 0.8
        if (current != null && left != current) cancelMove()
        useLeft = left
        return if (left) l else r
    }

    private fun side(f: PoseFrame, left: Boolean): Side {
        val o = if (left) 0 else 1
        val p = f.points
        return Side(p[Joint.L_SHOULDER + o], p[Joint.L_ELBOW + o], p[Joint.L_WRIST + o], p[Joint.L_HIP + o], p[Joint.L_KNEE + o], p[Joint.L_ANKLE + o])
    }

    companion object {
        const val REST = 0.2f
        const val READY_MS = 700L
        const val LOST_MS = 900L
        const val MIN_REP_MS = 450L
        const val HOLD_GRACE_MS = 500L
    }
}

/** Advice shown while placing the phone. Null means the view is good. */
object SetupGuide {
    fun check(f: PoseFrame, brightness: Float?): String? {
        if (brightness != null && brightness < 0.12f) return "It's too dark. Turn on a light"
        if (!f.hasBody) return "Step into view"
        val body = listOf(11, 12, 23, 24, 25, 26, 27, 28).map { f.points[it] }
        val margin = 0.01f
        if (body.any { it.x < margin || it.x > f.width - margin || it.y < margin || it.y > 1 - margin }) return "Move back a little"
        fun seen(a: Int, b: Int) = maxOf(f.points[a].visibility, f.points[b].visibility)
        if (seen(11, 12) < 0.4f || seen(23, 24) < 0.4f || seen(27, 28) < 0.4f) return "Show your whole body"
        val w = body.maxOf { it.x } - body.minOf { it.x }
        val h = body.maxOf { it.y } - body.minOf { it.y }
        if (maxOf(w / f.width, h) < 0.3f) return "Come a little closer"
        val torso = Geometry.distance(f.points[11], f.points[23])
        if (Geometry.distance(f.points[11], f.points[12]) > 0.65f * torso) return "Turn sideways to the phone"
        return null
    }
}
