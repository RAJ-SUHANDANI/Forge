package app.forge.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Size as PxSize
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.core.resolutionselector.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.forge.workout.*
import forge.engine.*
import java.util.concurrent.Executors
import kotlin.math.max

@Composable fun WorkoutScreen(vm: WorkoutViewModel, s: Session, front: Boolean, onFlip: () -> Unit) {
    val context = LocalContext.current
    val activity = context as Activity
    DisposableEffect(Unit) {
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        onDispose { activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
    }
    var leaving by remember { mutableStateOf(false) }
    BackHandler { if (s.done == 0 && s.results.isEmpty()) vm.close() else leaving = true }

    var granted by remember { mutableStateOf(context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var asked by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; asked = true }
    LaunchedEffect(s.needsCamera) { if (!granted && s.needsCamera && !asked) ask.launch(Manifest.permission.CAMERA) }
    // Coming back from system settings with the permission switched on.
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) { owner.lifecycle.currentStateFlow.collect { granted = context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED } }

    BarIcons(true, true)
    Box(Modifier.fillMaxSize().background(Color(0xFF111111))) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            if (granted && s.needsCamera) CameraLayer(vm, s, front)
            when {
                !granted && s.needsCamera -> NoCamera(asked, { ask.launch(Manifest.permission.CAMERA) }, { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }, { vm.setByHand(true) }, vm::close)
                s.stage == Stage.REST -> RestLayer(vm, s)
                else -> SetLayer(vm, s, front, onFlip) { if (s.done == 0 && s.results.isEmpty()) vm.close() else leaving = true }
            }
        }
    }
    if (leaving) AlertDialog(
        onDismissRequest = { leaving = false }, title = { Text("Stop here?") },
        text = { Text(if (s.calibrating) "Nothing will be saved." else "What you've done still counts, and it keeps your streak alive.") },
        confirmButton = { TextButton({ leaving = false; if (s.calibrating) vm.close() else vm.stopEarly() }) { Text(if (s.calibrating) "Stop" else "Finish and save") } },
        dismissButton = { Row { if (!s.calibrating) TextButton({ leaving = false; vm.discard() }) { Text("Discard") }; TextButton({ leaving = false }) { Text("Keep going") } } },
    )
}

@Composable private fun NoCamera(asked: Boolean, onAsk: () -> Unit, onSettings: () -> Unit, onHand: () -> Unit, onClose: () -> Unit) {
    Photo(app.forge.R.drawable.ph_side, Modifier.fillMaxSize(), true); Box(Modifier.fillMaxSize().shade(.4f, .97f).background(Color.Black.copy(alpha = .3f)))
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState(), reverseScrolling = true).padding(20.dp), Arrangement.Bottom) {
        Huge("Let the camera count", max = 84.dp)
        Spacer(Modifier.height(12.dp))
        Text("The picture is only used live on this phone. It is never saved and never leaves your phone.", color = OnPhotoDim, fontSize = 17.sp, lineHeight = 24.sp)
        Spacer(Modifier.height(22.dp))
        BigButton("Allow camera", icon = Icons.Rounded.PhotoCamera, onClick = onAsk)
        if (asked) { Spacer(Modifier.height(10.dp)); SoftButton("Open phone settings", Modifier.fillMaxWidth(), color = Color.White, onClick = onSettings) }
        Spacer(Modifier.height(10.dp))
        SoftButton("Count by hand instead", Modifier.fillMaxWidth(), color = Color.White, onClick = onHand)
        TextButton(onClose, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Not now", color = OnPhotoDim, fontSize = 16.sp) }
    }
}

@Composable private fun CameraLayer(vm: WorkoutViewModel, s: Session, front: Boolean) {
    val context = LocalContext.current; val owner = LocalLifecycleOwner.current
    val config = LocalConfiguration.current
    val view = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    val analyzer = remember { PoseAnalyzer(context.applicationContext, vm::onPose, vm::onCameraError) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val shape = remember { ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).setResolutionStrategy(ResolutionStrategy(PxSize(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build() }
    val analysis = remember { ImageAnalysis.Builder().setResolutionSelector(shape).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888).build() }
    val preview = remember { Preview.Builder().setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build()).build() }

    LaunchedEffect(s.stage, s.byHand) { analyzer.paused = s.stage != Stage.SET || s.byHand }
    LaunchedEffect(config.orientation, view.display) { view.display?.rotation?.let { analysis.targetRotation = it; preview.targetRotation = it } }
    DisposableEffect(front) {
        val future = ProcessCameraProvider.getInstance(context)
        var gone = false
        future.addListener({
            if (gone) return@addListener
            runCatching {
                val provider = future.get()
                val wanted = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                val other = if (front) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
                val pick = if (provider.hasCamera(wanted)) wanted else other
                view.display?.rotation?.let { analysis.targetRotation = it; preview.targetRotation = it }
                preview.surfaceProvider = view.surfaceProvider
                analysis.setAnalyzer(executor, analyzer)
                provider.unbindAll()
                provider.bindToLifecycle(owner, pick, preview, analysis)
            }.onFailure { vm.onCameraError("The camera is not available right now. You can count by hand.") }
        }, ContextCompat.getMainExecutor(context))
        onDispose { gone = true; if (future.isDone) runCatching { future.get().unbindAll() } }
    }
    DisposableEffect(Unit) { onDispose { analysis.clearAnalyzer(); executor.execute { analyzer.close() }; executor.shutdown() } }

    AndroidView({ view }, Modifier.fillMaxSize())
    if (s.stage == Stage.SET && !s.byHand) Skeleton(vm, s, front)
}

private val bones = listOf(11 to 12, 11 to 13, 13 to 15, 12 to 14, 14 to 16, 11 to 23, 12 to 24, 23 to 24, 23 to 25, 25 to 27, 24 to 26, 26 to 28)

@Composable private fun Skeleton(vm: WorkoutViewModel, s: Session, mirrored: Boolean) {
    val pose by vm.pose.collectAsStateWithLifecycle()
    val color by animateColorAsState(when {
        s.counter.phase != Phase.ACTIVE -> Color.White.copy(alpha = .75f)
        !s.counter.formGood -> Color(0xFFFFB547)
        s.counter.effort >= 1f || s.spec.exercise.timed -> Color(0xFF4DF0A8)
        else -> Color.White
    }, tween(90), label = "skeleton")
    Canvas(Modifier.fillMaxSize()) {
        val f = pose ?: return@Canvas
        if (!f.hasBody) return@Canvas
        val scale = max(size.width / f.width, size.height)
        val ox = (size.width - f.width * scale) / 2; val oy = (size.height - scale) / 2
        fun at(p: Pt): Offset { val x = p.x * scale + ox; return Offset(if (mirrored) size.width - x else x, p.y * scale + oy) }
        for ((a, b) in bones) { val p = f.points[a]; val q = f.points[b]; if (p.visibility > .4f && q.visibility > .4f) drawLine(color, at(p), at(q), 5.dp.toPx(), StrokeCap.Round) }
        for (i in bones.flatMap { listOf(it.first, it.second) }.toSet()) if (f.points[i].visibility > .4f) { drawCircle(Color.Black.copy(alpha = .5f), 7.dp.toPx(), at(f.points[i])); drawCircle(color, 5.dp.toPx(), at(f.points[i])) }
    }
}

@Composable private fun SetLayer(vm: WorkoutViewModel, s: Session, front: Boolean, onFlip: () -> Unit, onExit: () -> Unit) {
    val e = s.spec.exercise; val color = C.glow; val hand = if (e.timed) if (s.getReady > 0) "Get into position" else if (s.handRunning) "Tap to pause" else "Tap to start the clock" else "Tap for each rep"
    val active = s.byHand || s.counter.phase == Phase.ACTIVE
    if (s.byHand) { e.demo?.let { Clip(it, Modifier.fillMaxSize()) } ?: Photo(e.photo, Modifier.fillMaxSize(), true); Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .5f))) }
    // Every rep lights up the edge of the screen, so you feel it without looking.
    val hit = remember { Animatable(0f) }; val quiet = calmMotion(); LaunchedEffect(s.done) { if (s.done > 0 && !e.timed && !quiet) { hit.snapTo(1f); hit.animateTo(0f, tween(420)) } }
    val beat = C.accent; Canvas(Modifier.fillMaxSize()) { if (hit.value > .01f) { val w = 26.dp.toPx() * hit.value; drawRect(beat, Offset(w / 2, w / 2), androidx.compose.ui.geometry.Size(size.width - w, size.height - w), hit.value, androidx.compose.ui.graphics.drawscope.Stroke(w)) } }
    Box(Modifier.fillMaxSize().then(if (s.byHand) Modifier.clickable(onClickLabel = hand, onClick = vm::handTap) else Modifier).background(Brush.verticalGradient(0f to Color.Black.copy(alpha = .55f), .25f to Color.Transparent, .5f to Color.Transparent, 1f to Color.Black.copy(alpha = .85f)))) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                val glass = Color.Black.copy(alpha = .5f)
                RoundIcon(Icons.Rounded.Close, "Stop workout", bg = glass, tint = Color.White, onClick = onExit)
                Text(if (s.calibrating) "LEARNING YOUR MOVE" else s.totalLeft?.let { "ROUND ${s.index / s.plan.exercises.size + 1},  ${formatClock(it)} LEFT" } ?: "SET ${s.index + 1} OF ${s.plan.sets.size}", fontWeight = FontWeight.Bold, fontSize = 14.sp, letterSpacing = 1.sp,
                    modifier = Modifier.clip(Edge).background(glass).padding(horizontal = 14.dp, vertical = 8.dp))
                Row {
                    if (!s.byHand) RoundIcon(Icons.Rounded.Cameraswitch, "Switch camera", bg = glass, tint = Color.White, onClick = onFlip)
                    if (!s.calibrating && e.camera) { Spacer(Modifier.width(8.dp)); RoundIcon(if (s.byHand) Icons.Rounded.PhotoCamera else Icons.Rounded.TouchApp, if (s.byHand) "Count with camera" else "Count by hand", bg = glass, tint = Color.White) { vm.setByHand(!s.byHand) } }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                val hint = s.error ?: if (s.byHand) null else s.setupHint ?: s.counter.hint
                if (s.byHand) HandPad(vm, s, hand)
                else if (hint != null) Text(hint, fontSize = 34.sp, fontFamily = Loud, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, lineHeight = 37.sp,
                    modifier = Modifier.clip(Edge).background(Color.Black.copy(alpha = .7f)).padding(horizontal = 22.dp, vertical = 14.dp))
                Flash(s, color)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text(e.label.uppercase(), fontFamily = Loud, fontWeight = FontWeight.Black, fontSize = 38.sp, lineHeight = 40.sp)
                    if (!s.byHand && s.counter.combo >= 3) Text("${s.counter.combo} combo", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    if (!s.byHand) Row(verticalAlignment = Alignment.Bottom) {
                        val pop = remember { Animatable(1f) }
                        val calm = calmMotion()
                        LaunchedEffect(s.done) { if (s.done > 0 && !calm && !e.timed) { pop.snapTo(1.28f); pop.animateTo(1f, spring(dampingRatio = .4f, stiffness = 500f)) } }
                        Text(if (e.timed) formatSeconds(s.done) else "${s.done}", fontFamily = Loud, fontSize = if (e.timed || lowScreen()) 120.sp else 190.sp, lineHeight = if (e.timed || lowScreen()) 116.sp else 170.sp, fontWeight = FontWeight.Black, color = if (active) Color.White else Color.White.copy(alpha = .55f),
                            modifier = Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value; transformOrigin = TransformOrigin(.2f, .8f) })
                        Text(s.setLeft?.let { "  ${formatClock(it)}" } ?: if (s.spec.target > 0) "/${e.amount(s.spec.target)}" else if (s.best > 0) " best ${e.amount(s.best)}" else "", fontFamily = Loud, fontSize = 40.sp, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = .8f), modifier = Modifier.padding(start = 6.dp, bottom = 20.dp))
                    }
                }
                Box(Modifier.padding(bottom = 14.dp)) { RoundIcon(Icons.Rounded.Check, "Finish set", Modifier.size(76.dp), bg = C.accent, tint = C.onAccent, onClick = vm::endSet) }
            }
            if (s.spec.target > 0 || s.spec.limitSec > 0) { Spacer(Modifier.height(8.dp)); Bar(s.progress, color = color, track = Color.White.copy(alpha = .28f), height = 14.dp) }
        }
    }
}

@Composable private fun Flash(s: Session, color: Color) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(s.flashId) { if (s.flash != null) { a.snapTo(1f); a.animateTo(0f, tween(1100, easing = EaseInCubic)) } else a.snapTo(0f) }
    if (a.value > 0f && s.flash != null) Text(s.flash, fontFamily = Loud, fontSize = 64.sp, lineHeight = 60.sp, fontWeight = FontWeight.Black, color = if (s.lastPerfect || s.flash.endsWith("COMBO")) color else Color.White, textAlign = TextAlign.Center,
        modifier = Modifier.graphicsLayer { alpha = a.value; translationY = -(1 - a.value) * 160; val z = 1f + a.value * .15f; scaleX = z; scaleY = z })
}

/** The phone is lying on its side, so there is little height. */
@Composable private fun lowScreen() = LocalConfiguration.current.screenHeightDp < 500

/** The whole screen is the button, so you can hit it without looking. */
@Composable private fun HandPad(vm: WorkoutViewModel, s: Session, label: String) {
    val e = s.spec.exercise; val calm = calmMotion(); val low = lowScreen()
    val number = @Composable {
        AnimatedContent(if (s.getReady > 0) "${s.getReady}" else e.amount(s.done), transitionSpec = { if (calm) EnterTransition.None togetherWith ExitTransition.None else (slideInVertically(spring(dampingRatio = .7f, stiffness = 500f)) { it / 3 } + fadeIn(tween(90))) togetherWith (slideOutVertically { -it / 3 } + fadeOut(tween(90))) }, label = "count") { v -> Num(v, if (low) 120.sp else if (v.length > 3) 130.sp else 230.sp) }
    }
    val rest = @Composable {
        if (s.error != null) Text(s.error, Modifier.padding(bottom = 10.dp), textAlign = TextAlign.Center, color = Color(0xFFFFD08A))
        s.setLeft?.let { Num(formatClock(it), if (low) 44.sp else 64.sp, color = C.glow) }
        if (s.spec.target > 0) Text("of ${e.amount(s.spec.target)}", fontFamily = Loud, fontSize = 34.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(if (low) 4.dp else 12.dp)); Text(label, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        if (!e.timed && s.spec.target > 0) { Spacer(Modifier.height(if (low) 8.dp else 16.dp)); SoftButton("I did all ${s.spec.target}", color = Color.White, onClick = vm::handAll) }
        if (e.how.isNotEmpty() && !low) { Spacer(Modifier.height(16.dp)); Text(e.how, color = OnPhotoDim, fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center) }
    }
    if (low) Row(verticalAlignment = Alignment.CenterVertically) { number(); Spacer(Modifier.width(32.dp)); Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) { rest() } }
    else Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) { number(); rest() }
}

/** Rest shows the next move, so you know what to get ready for. */
@Composable private fun RestLayer(vm: WorkoutViewModel, s: Session) {
    val n = s.next
    (n?.exercise ?: s.spec.exercise).let { e -> e.demo?.let { Clip(it, Modifier.fillMaxSize()) } ?: Photo(e.photo, Modifier.fillMaxSize(), true) }; Box(Modifier.fillMaxSize().shade(.5f, .96f).background(Color.Black.copy(alpha = .28f)))
    val left by animateFloatAsState(s.restLeft.toFloat() / s.restTotal, tween(1000, easing = LinearEasing), label = "rest")
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState(), reverseScrolling = true).padding(20.dp), Arrangement.Bottom) {
        Text("BREATHE", fontFamily = Loud, fontSize = 44.sp, fontWeight = FontWeight.Black)
        Num("${s.restLeft}", if (lowScreen()) 90.sp else 230.sp)
        Spacer(Modifier.height(10.dp)); Box(Modifier.fillMaxWidth().height(8.dp).background(Color.White.copy(alpha = .3f))) { Box(Modifier.fillMaxWidth(left.coerceIn(0f, 1f)).fillMaxHeight().background(C.glow)) }
        Spacer(Modifier.height(18.dp))
        if (n != null) { Text("Up next", fontSize = 16.sp, color = OnPhotoDim); Huge(if (n.limitSec > 0) "${n.limitSec} sec ${n.exercise.label}" else "${n.exercise.amount(n.target)} ${n.exercise.label}", max = 60.dp) }
        Text((s.plan.sets.size - s.index - 1).let { if (it == 1) "Last set coming up." else "$it sets to go." } + if (n?.exercise?.camera == false) " You count this one." else "", fontSize = 16.sp, color = OnPhotoDim)
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { SoftButton("+15 sec", Modifier.height(62.dp), color = Color.White, onClick = vm::moreRest); BigButton("I'm ready", Modifier.weight(1f), onClick = vm::skipRest) }
    }
}
