package app.forge.ui

import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.os.PowerManager
import android.view.Surface
import android.view.TextureView
import androidx.annotation.DrawableRes
import androidx.annotation.RawRes
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import app.forge.R
import forge.engine.Exercise
import kotlin.math.*
import kotlin.random.Random

/** Leans like the headline font, so buttons, bars and letters all push forward. */
const val LEAN = .2f
val Slant = GenericShape { s, _ -> val d = min(s.height * LEAN, s.width / 3); moveTo(d, 0f); lineTo(s.width, 0f); lineTo(s.width - d, s.height); lineTo(0f, s.height); close() }

// ---- moving pictures --------------------------------------------------------------------------

/** Short silent loops, stored inside the app. The still picture is the first frame. */
enum class Footage(@param:RawRes val clip: Int, @param:DrawableRes val still: Int) {
    PUSH(R.raw.v_push, R.drawable.v_push), SQUAT(R.raw.v_squat, R.drawable.v_squat), LUNGE(R.raw.v_lunge, R.drawable.v_lunge), LIFT(R.raw.v_lift, R.drawable.v_lift),
    JUMP(R.raw.v_jump, R.drawable.v_jump), ROPES(R.raw.v_ropes, R.drawable.v_ropes), BARS(R.raw.v_bars, R.drawable.v_bars), DEADLIFT(R.raw.v_dead, R.drawable.v_dead),
    TRACK(R.raw.v_track, R.drawable.v_track), RUN(R.raw.v_run, R.drawable.v_run), BAG(R.raw.v_bag, R.drawable.v_bag)
}
/** Footage of exactly this move, if there is any. */
val Exercise.demo get() = when (this) { Exercise.PUSHUP -> Footage.PUSH; Exercise.SQUAT -> Footage.SQUAT; Exercise.LUNGE -> Footage.LUNGE; else -> null }
val Exercise.mood get() = demo ?: when (this) { Exercise.SITUP -> Footage.ROPES; Exercise.PLANK -> Footage.JUMP; Exercise.BRIDGE -> Footage.DEADLIFT; else -> Footage.LIFT }

/** Plays a loop while it is on screen. Shows the still when animations are off or the battery is being saved. */
@Composable fun Clip(f: Footage, modifier: Modifier = Modifier, playing: Boolean = true) {
    val c = LocalContext.current; val calm = calmMotion(); val saving = remember { c.getSystemService(PowerManager::class.java).isPowerSaveMode }
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState(); val run = playing && state.isAtLeast(Lifecycle.State.RESUMED)
    Box(modifier.clipToBounds()) {
        Photo(f.still, Modifier.matchParentSize())
        if (!calm && !saving) key(f) {
            var shown by remember { mutableStateOf(false) }; val fade by animateFloatAsState(if (shown) 1f else 0f, tween(300), label = "clip"); val player = remember { Loop(c, f.clip) { shown = true } }
            DisposableEffect(Unit) { onDispose { player.close() } }
            LaunchedEffect(run) { player.play(run) }
            AndroidView({ TextureView(it).apply { isOpaque = false; surfaceTextureListener = player; player.attach(this) } }, Modifier.matchParentSize().graphicsLayer { alpha = fade })
        }
    }
}
private class Loop(private val c: android.content.Context, private val clip: Int, private val first: () -> Unit) : TextureView.SurfaceTextureListener {
    private var player: MediaPlayer? = null; private var surface: Surface? = null; private var ready = false; private var want = true; private var w = 1; private var h = 1; private var view: TextureView? = null
    fun play(on: Boolean) { want = on; runCatching { if (ready) if (on) player?.start() else player?.pause() } }
    override fun onSurfaceTextureAvailable(t: SurfaceTexture, width: Int, height: Int) {
        w = width; h = height; val s = Surface(t).also { surface = it }
        runCatching { player = MediaPlayer().apply {
            setDataSource(c, Uri.parse("android.resource://${c.packageName}/$clip")); setSurface(s); isLooping = true; setVolume(0f, 0f)
            setOnPreparedListener { ready = true; fit(); if (want) it.start() }
            setOnInfoListener { _, what, _ -> if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) first(); false }
            setOnErrorListener { _, _, _ -> true }; prepareAsync() } }
    }
    fun attach(v: TextureView) { view = v; fit() }
    override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, width: Int, height: Int) { w = width; h = height; fit() }
    override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean { close(); return true }
    override fun onSurfaceTextureUpdated(t: SurfaceTexture) = Unit
    /** Fills the whole area without stretching. */
    private fun fit() { val v = view ?: return; val a = 3f / 4; val box = w.toFloat() / h; val m = Matrix(); if (box > a) m.setScale(1f, box / a, w / 2f, h / 2f) else m.setScale(a / box, 1f, w / 2f, h / 2f); v.setTransform(m) }
    fun close() { ready = false; runCatching { player?.release() }; player = null; surface?.release(); surface = null }
}

// ---- the gym floor ----------------------------------------------------------------------------

private var floors = HashMap<Boolean, ImageBitmap>()
/** Rubber gym flooring with its coloured flecks, or pale concrete in the light theme. */
private fun flooring(dark: Boolean) = floors.getOrPut(dark) {
    val n = 420; val b = ImageBitmap(n, n); val c = Canvas(b); val r = Random(11); val p = Paint()
    repeat(if (dark) 620 else 520) {
        val x = r.nextFloat() * n; val y = r.nextFloat() * n; val s = 1.2f + r.nextFloat().pow(3) * 4.2f; val k = r.nextInt(100)
        p.color = if (dark) when { k < 3 -> Color(0xFFE3301B).copy(alpha = .5f); k < 6 -> Color(0xFF3E6BD6).copy(alpha = .5f); k < 30 -> Color.White.copy(alpha = .10f); else -> Color.White.copy(alpha = .045f) }
            else when { k < 2 -> Color(0xFFE3301B).copy(alpha = .35f); k < 45 -> Color.Black.copy(alpha = .05f); else -> Color.White.copy(alpha = .5f) }
        val path = Path(); val sides = 5; val a0 = r.nextFloat() * 6f
        for (i in 0 until sides) { val a = a0 + i * 2 * PI.toFloat() / sides; val d = s * (.6f + r.nextFloat() * .6f); if (i == 0) path.moveTo(x + d * cos(a), y + d * sin(a)) else path.lineTo(x + d * cos(a), y + d * sin(a)) }
        path.close(); c.drawPath(path, p)
    }
    b
}
@Composable fun Modifier.floor(): Modifier { val dark = C.dark; val brush = remember(dark) { ShaderBrush(ImageShader(flooring(dark), TileMode.Repeated, TileMode.Repeated)) }; return background(C.bg).background(brush) }

// ---- iron -------------------------------------------------------------------------------------

/** The colours of competition plates, heaviest first, with their weight in kilos. */
val Plates = listOf(Color(0xFFE3301B) to 25.0, Color(0xFF2458D6) to 20.0, Color(0xFFF5C518) to 15.0, Color(0xFF1E9E54) to 10.0, Color(0xFFF1F1F1) to 5.0, Color(0xFFE3301B) to 2.5, Color(0xFF2458D6) to 2.0)
/** What the bar weighs with one pair of plates for each trained day. The bar alone is 20 kilos. */
fun barWeight(days: Int) = 20.0 + Plates.take(days.coerceIn(0, 7)).sumOf { it.second * 2 }

/** A barbell that gets one pair of plates for every trained day of the week. They slide on one after the other. */
@Composable fun Barbell(days: Int, modifier: Modifier = Modifier, next: Boolean = false) {
    val calm = calmMotion(); val on = List(7) { remember { Animatable(if (calm && it < days) 1f else 0f) } }
    LaunchedEffect(days) { on.forEachIndexed { i, a -> if (i < days) { if (a.value < 1f) a.animateTo(1f, spring(dampingRatio = .62f, stiffness = 420f)) } else a.snapTo(0f) } }
    val glow = if (next && !calm) rememberInfiniteTransition(label = "next").animateFloat(.25f, .8f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "next").value else .5f
    val steel = if (C.dark) listOf(Color(0xFFE9EBEE), Color(0xFF8D949C), Color(0xFF4B5057)) else listOf(Color(0xFFB9BEC4), Color(0xFF7B828A), Color(0xFF3F444A)); val ghost = C.text
    Canvas(modifier.fillMaxWidth().height(132.dp)) {
        val mid = size.height / 2; val cx = size.width / 2; val grip = size.width * .16f; val w = min(17.dp.toPx(), (cx - grip) / 8.2f); val gap = 1.5.dp.toPx()
        fun rod(x0: Float, x1: Float, h: Float) = drawRoundRect(Brush.verticalGradient(steel, mid - h / 2, mid + h / 2), Offset(x0, mid - h / 2), Size(x1 - x0, h), CornerRadius(h * .2f))
        rod(cx - grip, cx + grip, 9.dp.toPx()); rod(4.dp.toPx(), cx - grip, 15.dp.toPx()); rod(cx + grip, size.width - 4.dp.toPx(), 15.dp.toPx())
        // The knurling where your hands go.
        for (side in listOf(-1, 1)) for (k in 0..11) { val x = cx + side * (grip * .28f + k * grip * .05f); drawLine(Color.Black.copy(alpha = .35f), Offset(x, mid - 3.5.dp.toPx()), Offset(x + 3.dp.toPx(), mid + 3.5.dp.toPx()), 1.dp.toPx()) }
        for (side in listOf(-1, 1)) { rod(if (side < 0) cx - grip - 6.dp.toPx() else cx + grip, if (side < 0) cx - grip else cx + grip + 6.dp.toPx(), 26.dp.toPx())
            for (i in 0..6) { val tall = size.height * floatArrayOf(1f, 1f, .9f, .76f, .62f, .5f, .44f)[i]; val home = grip + 8.dp.toPx() + i * (w + gap); val v = on[i].value
                if (i < days && v > .01f) { val x = cx + side * (home + (1 - v) * (cx - home)) - if (side < 0) w else 0f; plate(Offset(x, mid - tall / 2), Size(w, tall), Plates[i].first, v.coerceIn(0f, 1f)) }
                else if (i == days && next) { val x = cx + side * home - if (side < 0) w else 0f; drawRoundRect(ghost.copy(alpha = glow), Offset(x, mid - tall / 2), Size(w, tall), CornerRadius(4.dp.toPx()), style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 8f)))) } }
        }
    }
}
/** One plate seen from the side, rounded like rubber. */
private fun DrawScope.plate(at: Offset, s: Size, c: Color, a: Float) {
    val r = CornerRadius(4.dp.toPx())
    drawRoundRect(c, at, s, r, alpha = a); drawRoundRect(Brush.horizontalGradient(listOf(Color.White.copy(alpha = .28f), Color.Transparent, Color.Black.copy(alpha = .38f)), at.x, at.x + s.width), at, s, r, alpha = a)
    drawRoundRect(Brush.verticalGradient(0f to Color.Black.copy(alpha = .35f), .14f to Color.Transparent, .86f to Color.Transparent, 1f to Color.Black.copy(alpha = .45f), startY = at.y, endY = at.y + s.height), at, s, r, alpha = a)
}

/** A plate from the front: solid when earned, an empty outline when not. */
@Composable fun PlateBadge(color: Color, on: Boolean, size: Dp = 52.dp) { val off = C.dim; val hole = C.bg
    Canvas(Modifier.size(size)) { val r = this.size.minDimension / 2
        if (!on) { drawCircle(off.copy(alpha = .45f), r - 1.dp.toPx(), style = Stroke(1.5.dp.toPx())); drawCircle(off.copy(alpha = .45f), r * .2f, style = Stroke(1.5.dp.toPx())); return@Canvas }
        drawCircle(color, r); drawCircle(Color.Black.copy(alpha = .22f), r * .72f, style = Stroke(r * .1f)); drawCircle(Color(0xFFB9BEC4), r * .36f); drawCircle(Color(0xFF6D737A), r * .36f, style = Stroke(r * .05f)); drawCircle(hole, r * .15f)
        drawArc(Color.White.copy(alpha = .35f), 200f, 70f, false, Offset(r * .12f, r * .12f), Size(r * 1.76f, r * 1.76f), style = Stroke(r * .07f, cap = StrokeCap.Round)) } }
fun plateColor(i: Int) = Plates[i.mod(5)].first
