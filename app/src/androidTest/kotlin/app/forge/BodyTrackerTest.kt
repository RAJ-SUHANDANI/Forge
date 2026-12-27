package app.forge

import android.graphics.*
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.forge.workout.PoseAnalyzer
import forge.engine.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Runs the real body tracker on a real photo, on a device. */
@RunWith(AndroidJUnit4::class)
class BodyTrackerTest {
    private val inst = InstrumentationRegistry.getInstrumentation()

    @Test fun bothModelsFindABody() {
        val photo = inst.context.assets.open("pose.jpg").use(BitmapFactory::decodeStream).copy(Bitmap.Config.ARGB_8888, false)
        for (model in listOf(PoseAnalyzer.FULL, PoseAnalyzer.LITE)) PoseAnalyzer.create(inst.targetContext, model).use { t ->
            var f = PoseAnalyzer.detect(t, photo, 1); val s = System.nanoTime()
            for (i in 2..11L) f = PoseAnalyzer.detect(t, photo, i * 33)
            Log.i("ForgeTest", "$model ${(System.nanoTime() - s) / 10_000_000} ms per picture")
            assertTrue(model, f.hasBody); assertTrue(f.points[Joint.L_SHOULDER].y < f.points[Joint.L_HIP].y)
        }
    }

    /** Optional extra photos, for checking angles by eye. */
    @Test fun extraPhotos() {
        File("/data/local/tmp/forge").listFiles()?.sorted()?.forEach { file ->
            val b = BitmapFactory.decodeFile(file.path)?.copy(Bitmap.Config.ARGB_8888, false) ?: return@forEach
            PoseAnalyzer.create(inst.targetContext, PoseAnalyzer.FULL).use { t ->
                var f = PoseAnalyzer.detect(t, b, 1); for (i in 2..6L) f = PoseAnalyzer.detect(t, b, i * 33)
                if (!f.hasBody) { Log.i("ForgeTest", "${file.name}: no body"); return@use }
                val o = if (f.points[11].visibility + f.points[25].visibility >= f.points[12].visibility + f.points[26].visibility) 0 else 1
                fun p(i: Int) = f.points[i + o]
                Log.i("ForgeTest", "%s: elbow %.0f knee %.0f line %.0f torso %.0f vis %s guide=%s".format(file.name, Geometry.angle(p(11), p(13), p(15)), Geometry.angle(p(23), p(25), p(27)), Geometry.angle(p(11), p(23), p(27)), Geometry.steepness(p(11), p(23)), listOf(11, 13, 15, 23, 25, 27).joinToString { "%.2f".format(p(it).visibility) }, SetupGuide.check(f, .5f)))
            }
        }
    }
}
