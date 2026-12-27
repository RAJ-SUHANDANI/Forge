package app.forge.workout

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import forge.engine.PoseFrame
import forge.engine.Pt

/**
 * Finds the body in each camera picture. Runs on one background thread.
 * Pictures are looked at and thrown away; nothing is stored.
 */
class PoseAnalyzer(private val context: Context, private val onPose: (PoseFrame, Float) -> Unit, private val onError: (String) -> Unit) : ImageAnalysis.Analyzer {
    /** While true (resting), the body tracker sleeps to keep the phone cool. */
    @Volatile var paused = false
    private var landmarker: PoseLandmarker? = null
    private var lite = false
    private var failed = false
    private var closed = false
    private var lastTime = 0L
    private val guard = StartGuard(context)
    private var slowSum = 0L; private var slowCount = 0

    private fun open(): PoseLandmarker? {
        landmarker?.let { return it }
        if (failed) return null
        if (guard.crashes() >= 2) { failed = true; onError("The body tracker does not work on this phone yet. You can count by hand."); return null }
        return try {
            guard.starting()
            create(context, if (lite) LITE else FULL).also { landmarker = it }
        } catch (t: Throwable) {
            Log.e("Forge", "Body tracker failed to start", t)
            guard.worked() // An ordinary error, not a crash.
            if (!lite) { lite = true; open() } else { failed = true; onError("Body tracking could not start on this phone. You can still count by hand."); null }
        }
    }

    @Synchronized override fun analyze(image: ImageProxy) {
        try {
            if (paused || closed) return
            val tracker = open() ?: return
            val upright = upright(image.toBitmap(), image.imageInfo.rotationDegrees)
            val time = maxOf(SystemClock.elapsedRealtime(), lastTime + 1); lastTime = time
            val started = SystemClock.elapsedRealtime()
            val frame = detect(tracker, upright, time)
            guard.worked()
            measure(SystemClock.elapsedRealtime() - started)
            onPose(frame, brightness(upright))
        } catch (t: Throwable) {
            Log.w("Forge", "Skipped a picture", t)
        } finally { image.close() }
    }

    /** Changes to the lighter model if this phone cannot keep up. */
    private fun measure(ms: Long) {
        if (lite) return
        slowSum += ms; slowCount++
        if (slowCount == 30) {
            if (slowSum / slowCount > 65) { lite = true; landmarker?.close(); landmarker = null }
            slowSum = 0; slowCount = 0
        }
    }

    @Synchronized fun close() { closed = true; landmarker?.close(); landmarker = null }

    companion object {
        const val FULL = "pose_landmarker_full.task"
        const val LITE = "pose_landmarker_lite.task"

        fun create(context: Context, model: String): PoseLandmarker = PoseLandmarker.createFromOptions(
            context, PoseLandmarker.PoseLandmarkerOptions.builder()
                .setBaseOptions(BaseOptions.builder().setModelAssetPath(model).setDelegate(Delegate.CPU).build())
                .setRunningMode(RunningMode.VIDEO).setNumPoses(1)
                .setMinPoseDetectionConfidence(.5f).setMinPosePresenceConfidence(.5f).setMinTrackingConfidence(.5f).build(),
        )

        fun detect(tracker: PoseLandmarker, bitmap: Bitmap, time: Long): PoseFrame {
            val result = tracker.detectForVideo(BitmapImageBuilder(bitmap).build(), time)
            val w = bitmap.width.toFloat() / bitmap.height
            val body = result.landmarks().firstOrNull()?.map { Pt(it.x() * w, it.y(), it.visibility().orElse(1f)) } ?: emptyList()
            return PoseFrame(time, body, w)
        }

        private fun upright(b: Bitmap, degrees: Int): Bitmap =
            if (degrees == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(degrees.toFloat()) }, false)

        private fun brightness(b: Bitmap): Float {
            var sum = 0L; var n = 0
            for (y in b.height / 16 until b.height step b.height / 8) for (x in b.width / 16 until b.width step b.width / 8) {
                val c = b.getPixel(x, y); sum += (c shr 16 and 255) * 3 + (c shr 8 and 255) * 6 + (c and 255); n++
            }
            return sum / (n * 2550f)
        }
    }
}

/**
 * The tracker's native library can crash the whole app on a chip it does not know, which no try/catch can stop.
 * This remembers starts that never finished, so the app stops trying instead of crashing every time.
 * An app or system update clears the memory.
 */
class StartGuard(context: Context, what: String = "tracker") {
    private val prefs = context.getSharedPreferences(what, Context.MODE_PRIVATE)
    private val key = "unfinished-" + context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode + "-" + android.os.Build.FINGERPRINT.hashCode()
    private var clear = false
    fun crashes() = prefs.getInt(key, 0)
    /** Written to storage at once, because the crash may come right after. */
    @android.annotation.SuppressLint("ApplySharedPref") fun starting() { clear = false; prefs.edit().putInt(key, crashes() + 1).commit() }
    fun worked() { if (!clear) { clear = true; prefs.edit().putInt(key, 0).apply() } }
}
