package forge.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.hypot

/** [camera] is false for moves you count yourself. */
enum class Exercise(val label: String, val timed: Boolean, val camera: Boolean = true, val how: String = "") {
    PUSHUP("Push-ups", false), SQUAT("Squats", false), SITUP("Sit-ups", false), PLANK("Plank", true),
    LUNGE("Lunges", false, false, "Step forward, bend both knees, push back up. Each leg counts as one."),
    BRIDGE("Glute bridges", false, false, "Lie on your back, feet flat. Lift your hips, squeeze, lower slowly."),
    WALLSIT("Wall sit", true, false, "Back flat on a wall, thighs level, knees over your ankles.");

    fun amount(n: Int): String = if (timed) formatSeconds(n) else "$n"
}

fun formatSeconds(s: Int): String = if (s < 60) "${s}s" else "%d:%02d".format(s / 60, s % 60)

enum class PushupStyle(val label: String) { FULL("Full"), KNEE("On knees"), INCLINE("Hands raised") }

/** One body point. x and y are in the same unit (image heights), y grows downwards. */
data class Pt(val x: Float, val y: Float, val visibility: Float = 1f)

/** 33 MediaPipe points. [width] is the image width when its height is 1. */
class PoseFrame(val timeMs: Long, val points: List<Pt>, val width: Float) {
    val hasBody get() = points.size >= 33
}

object Joint {
    const val NOSE = 0
    const val L_SHOULDER = 11; const val R_SHOULDER = 12
    const val L_ELBOW = 13; const val R_ELBOW = 14
    const val L_WRIST = 15; const val R_WRIST = 16
    const val L_HIP = 23; const val R_HIP = 24
    const val L_KNEE = 25; const val R_KNEE = 26
    const val L_ANKLE = 27; const val R_ANKLE = 28
}

/** The joints of whichever body side faces the camera. */
data class Side(val shoulder: Pt, val elbow: Pt, val wrist: Pt, val hip: Pt, val knee: Pt, val ankle: Pt) {
    val all get() = listOf(shoulder, elbow, wrist, hip, knee, ankle)
}

object Geometry {
    /** Angle at [b] in degrees, 0..180. */
    fun angle(a: Pt, b: Pt, c: Pt): Float {
        val ux = a.x - b.x; val uy = a.y - b.y
        val vx = c.x - b.x; val vy = c.y - b.y
        val m = hypot(ux, uy) * hypot(vx, vy)
        if (m < 1e-9f) return 180f
        return (acos(((ux * vx + uy * vy) / m).coerceIn(-1f, 1f)) * 180 / PI).toFloat()
    }

    /** How steep the line a-b is: 0 = level, 90 = vertical. */
    fun steepness(a: Pt, b: Pt): Float =
        (atan2(abs(a.y - b.y), abs(a.x - b.x)) * 180 / PI).toFloat()

    fun distance(a: Pt, b: Pt) = hypot(a.x - b.x, a.y - b.y)
}

/** One Euro filter: calm when still, quick when moving. */
class OneEuro(private val minCutoff: Float = 2.0f, private val beta: Float = 4.0f) {
    private var x = 0f; private var dx = 0f; private var last = -1L
    private fun alpha(cutoff: Float, dt: Float): Float {
        val r = (2 * PI * cutoff * dt).toFloat()
        return r / (r + 1)
    }
    fun filter(value: Float, timeMs: Long): Float {
        if (last < 0 || timeMs - last > 500) { x = value; dx = 0f; last = timeMs; return value }
        val dt = (timeMs - last) / 1000f
        if (dt <= 0f) return x
        last = timeMs
        dx += alpha(1f, dt) * ((value - x) / dt - dx)
        x += alpha(minCutoff + beta * abs(dx), dt) * (value - x)
        return x
    }
}

class PoseSmoother {
    private val fx = Array(33) { OneEuro() }
    private val fy = Array(33) { OneEuro() }
    fun smooth(f: PoseFrame): PoseFrame {
        if (!f.hasBody) return f
        return PoseFrame(f.timeMs, List(33) { i ->
            val p = f.points[i]
            Pt(fx[i].filter(p.x, f.timeMs), fy[i].filter(p.y, f.timeMs), p.visibility)
        }, f.width)
    }
}
