package app.forge.ui

import android.app.Activity
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.annotation.RawRes
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat
import app.forge.R
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.airbnb.lottie.compose.*
import forge.engine.Exercise
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import nl.dionsegijn.konfetti.compose.KonfettiView
import nl.dionsegijn.konfetti.core.Party
import nl.dionsegijn.konfetti.core.Position
import nl.dionsegijn.konfetti.core.emitter.Emitter
import java.util.concurrent.TimeUnit
import kotlin.math.*

/** True when the phone is set to remove animations. */
@Composable fun calmMotion(): Boolean {
    val c = LocalContext.current
    return remember { Settings.Global.getFloat(c.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
}

// ---- type -------------------------------------------------------------------------------------

/** A headline as large as the space allows, without ever splitting a word. */
@Composable fun Huge(text: String, modifier: Modifier = Modifier, max: Dp = 92.dp, color: Color = Color.Unspecified, align: TextAlign? = null) = BoxWithConstraints(modifier.fillMaxWidth()) {
    val longest = text.split(' ').maxOf { it.length }.coerceAtLeast(1)
    val size = with(LocalDensity.current) { minOf(max, maxWidth / (longest * .52f)).toSp() }; val slam = remember(text) { Animatable(0f) }; val calm = calmMotion(); LaunchedEffect(text) { if (calm) slam.snapTo(1f) else slam.animateTo(1f, spring(dampingRatio = .58f, stiffness = 260f)) }
    Text(text.uppercase(), Modifier.fillMaxWidth().graphicsLayer { translationX = (slam.value - 1) * 70.dp.toPx(); alpha = slam.value.coerceIn(0f, 1f) }.clearAndSetSemantics { heading(); contentDescription = text }, color = color, fontSize = size, lineHeight = size * .82f, fontFamily = Loud, fontWeight = FontWeight.Black, textAlign = align)
}
@Composable fun Title(text: String, modifier: Modifier = Modifier) = Text(text.uppercase(), modifier.clearAndSetSemantics { heading(); contentDescription = text }, fontSize = 42.sp, lineHeight = 38.sp, fontFamily = Loud, fontWeight = FontWeight.Black)
@Composable fun Head(text: String, modifier: Modifier = Modifier) = Text(text.uppercase(), modifier.clearAndSetSemantics { heading(); contentDescription = text }, fontSize = 27.sp, lineHeight = 26.sp, fontFamily = Loud, fontWeight = FontWeight.Black)
@Composable fun Num(text: String, size: TextUnit = 30.sp, modifier: Modifier = Modifier, color: Color = Color.Unspecified) = Text(text, modifier, color = color, fontSize = size, lineHeight = size, fontFamily = Loud, fontWeight = FontWeight.Black, maxLines = 1)
@Composable fun Dim(text: String, modifier: Modifier = Modifier, align: TextAlign? = null, size: TextUnit = 14.sp, color: Color = C.dim) = Text(text, modifier, color = color, fontSize = size, textAlign = align, lineHeight = size * 1.4f)

// ---- photos -----------------------------------------------------------------------------------

/** Every photo is stored inside the app. With [drift] it moves in slowly for a few seconds, then rests to save battery. */
@Composable fun Photo(@DrawableRes res: Int, modifier: Modifier = Modifier, drift: Boolean = false, align: Alignment = Alignment.Center) {
    val zoom = remember(res) { Animatable(1f) }; val move = drift && !calmMotion()
    LaunchedEffect(res, move) { if (move) zoom.animateTo(1.08f, tween(9000, easing = EaseOutSine)) }
    AsyncImage(ImageRequest.Builder(LocalContext.current).data(res).crossfade(250).build(), null, modifier.clipToBounds().graphicsLayer { val z = zoom.value; scaleX = z; scaleY = z }, contentScale = ContentScale.Crop, alignment = align)
}
/** Darkens the top for the status bar and the bottom for text. */
fun Modifier.shade(top: Float = .5f, bottom: Float = .92f) = background(Brush.verticalGradient(0f to Color.Black.copy(alpha = top), .28f to Color.Black.copy(alpha = .08f), .42f to Color.Black.copy(alpha = .18f), .64f to Color.Black.copy(alpha = bottom * .62f), .8f to Color.Black.copy(alpha = bottom * .85f), 1f to Color.Black.copy(alpha = bottom)))

@Composable fun ExerciseBadge(e: Exercise, size: Dp = 56.dp) = Photo(e.thumb, Modifier.size(size).clip(Slant).background(C.raised))

/** White or black status bar icons, whichever can be read on this screen. */
@Composable fun BarIcons(overPhoto: Boolean, navOverPhoto: Boolean = false) {
    val view = LocalView.current; val dark = C.dark
    if (!view.isInEditMode) SideEffect { (view.context as? Activity)?.window?.let { WindowCompat.getInsetsController(it, view).run { isAppearanceLightStatusBars = !dark && !overPhoto; isAppearanceLightNavigationBars = !dark && !navOverPhoto } } }
}

// ---- controls ---------------------------------------------------------------------------------

@Composable fun Card(modifier: Modifier = Modifier, color: Color = C.card, onClick: (() -> Unit)? = null, pad: Dp = 18.dp, content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.fillMaxWidth().clip(Edge).background(color).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(pad), content = content)

/** A block of a page: a loud headline and content straight on the floor. */
@Composable fun Section(title: String, modifier: Modifier = Modifier, side: String? = null, content: @Composable ColumnScope.() -> Unit) = Column(modifier.fillMaxWidth()) {
    Row(verticalAlignment = Alignment.Bottom) { Text(title.uppercase(), Modifier.weight(1f).clearAndSetSemantics { heading(); contentDescription = title }, fontSize = 38.sp, lineHeight = 34.sp, fontFamily = Loud, fontWeight = FontWeight.Black); if (side != null) Dim(side, Modifier.padding(start = 10.dp, bottom = 3.dp), size = 15.sp) }
    Spacer(Modifier.height(10.dp)); content()
}
@Composable fun Rule() = Box(Modifier.fillMaxWidth().height(1.dp).background(C.line))

@Composable fun BigButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, color: Color = C.accent, on: Color = C.onAccent, enabled: Boolean = true, shine: Boolean = false, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) .97f else 1f, spring(dampingRatio = .5f, stiffness = 600f), label = "press")
    Row(modifier.fillMaxWidth().heightIn(min = 66.dp).scale(scale).clip(Slant).background(if (enabled) color else C.raised).then(if (shine && enabled) Modifier.shine() else Modifier)
        .clickable(src, ripple(), enabled, role = Role.Button, onClick = onClick).padding(horizontal = 26.dp, vertical = 12.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(text.uppercase(), Modifier.weight(1f, false).clearAndSetSemantics { contentDescription = text }, color = if (enabled) on else C.dim, fontSize = 30.sp, lineHeight = 28.sp, fontFamily = Loud, fontWeight = FontWeight.Black)
        Icon(icon ?: Icons.Rounded.ArrowForward, null, Modifier.size(28.dp), tint = if (enabled) on else C.dim)
    }
}

@Composable fun SoftButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, color: Color = C.text, onClick: () -> Unit) =
    Row(modifier.heightIn(min = 52.dp).clip(Slant).border(1.5.dp, color.copy(alpha = .55f), Slant).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.Center, Alignment.CenterVertically) {
        if (icon != null) { Icon(icon, null, tint = color, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(10.dp)) }
        Text(text, color = color, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
    }

@Composable fun Choice(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) C.text else C.raised, tween(180), label = "choice")
    Box(modifier.heightIn(min = 48.dp).clip(Slant).background(bg).selectable(selected, role = Role.RadioButton, onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp), Alignment.Center) {
        Text(text, color = if (selected) C.bg else C.text, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, fontSize = 15.sp)
    }
}

@Composable fun Bar(fraction: Float, modifier: Modifier = Modifier, color: Color = C.mark, track: Color = C.raised, height: Dp = 6.dp) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(900, easing = FastOutSlowInEasing), label = "bar")
    // Thick bars are cut into leaning blocks, like the meter on a rowing machine.
    Canvas(modifier.fillMaxWidth().height(height)) { val h = size.height; val d = h * LEAN * 2; val n = if (height < 8.dp) 1 else (size.width / 15.dp.toPx()).toInt().coerceAtLeast(1); val g = if (n == 1) 0f else 3.dp.toPx(); val w = (size.width - d + g) / n - g
        fun part(i: Int, share: Float, c: Color) { if (share <= 0f) return; val x = i * (w + g); val e = x + w * share; drawPath(Path().apply { moveTo(x + d, 0f); lineTo(e + d, 0f); lineTo(e, h); lineTo(x, h); close() }, c) }
        for (i in 0 until n) { part(i, 1f, track); part(i, (f * n - i).coerceIn(0f, 1f), color) } }
}

@Composable fun Stepper(value: Int, onChange: (Int) -> Unit, label: String, range: IntRange = 0..999, step: Int = 1, show: (Int) -> String = { "$it" }) = Row(verticalAlignment = Alignment.CenterVertically) {
    RoundIcon(Icons.Rounded.Remove, "Less $label", enabled = value > range.first) { onChange((value - step).coerceIn(range)) }
    Text(show(value), Modifier.widthIn(min = 62.dp), textAlign = TextAlign.Center, fontSize = 30.sp, fontFamily = Loud, fontWeight = FontWeight.Black)
    RoundIcon(Icons.Rounded.Add, "More $label", enabled = value < range.last) { onChange((value + step).coerceIn(range)) }
}

@Composable fun RoundIcon(icon: ImageVector, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, bg: Color = C.raised, tint: Color = C.text, onClick: () -> Unit) =
    Box(modifier.defaultMinSize(48.dp, 48.dp).clip(Slant).background(bg).clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick).semantics { contentDescription = label }, Alignment.Center) {
        Icon(icon, null, tint = if (enabled) tint else C.dim.copy(alpha = .5f))
    }

@Composable fun Note(icon: ImageVector, text: String) = Row(Modifier.fillMaxWidth().clip(Edge).background(C.card).padding(14.dp), verticalAlignment = Alignment.CenterVertically) { Icon(icon, null, tint = C.mark); Spacer(Modifier.width(12.dp)); Text(text, fontSize = 15.sp, lineHeight = 21.sp) }

/** A streak of light that runs over the main button every few seconds. */
@Composable fun Modifier.shine(): Modifier { if (calmMotion()) return this; val t = rememberInfiniteTransition(label = "shine").animateFloat(0f, 1f, infiniteRepeatable(tween(3600, easing = LinearEasing)), label = "shine")
    return drawWithContent { drawContent(); val p = (t.value * 3.2f); if (p < 1f) { val w = size.width; val x = -w * .3f + p * w * 1.5f; drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = .38f), Color.Transparent), Offset(x, size.height), Offset(x + w * .22f, 0f))) } } }

// ---- light and dark ---------------------------------------------------------------------------

/** Changes the theme from a point on the screen. Set by [ThemeReveal]. */
val LocalReveal = staticCompositionLocalOf<(Offset, () -> Unit) -> Unit> { { _, change -> change() } }

/** The new theme opens as a growing circle from the switch, over a picture of the old one. */
@Composable fun ThemeReveal(content: @Composable () -> Unit) {
    val layer = rememberGraphicsLayer(); val scope = rememberCoroutineScope(); val calm = calmMotion()
    val dark by rememberUpdatedState(C.dark)
    var old by remember { mutableStateOf<ImageBitmap?>(null) }; var from by remember { mutableStateOf(Offset.Zero) }; val r = remember { Animatable(0f) }; var grab by remember { mutableStateOf(false) }
    val go: (Offset, () -> Unit) -> Unit = remember(calm) { { at, change ->
        if (calm || old != null) change() else scope.launch {
            val before = dark
            try {
                r.snapTo(0f); from = at; grab = true; withFrameNanos { }; withFrameNanos { }; old = runCatching { layer.toImageBitmap() }.getOrNull(); grab = false; change()
                withTimeoutOrNull(700) { snapshotFlow { dark }.first { it != before } }
                r.animateTo(1f, tween(620, easing = FastOutSlowInEasing))
            } finally { old = null; grab = false }
        }
    } }
    CompositionLocalProvider(LocalReveal provides go) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().drawWithContent { if (grab) { layer.record { this@drawWithContent.drawContent() }; drawLayer(layer) } else drawContent() }) { content() }
            old?.let { pic -> Canvas(Modifier.fillMaxSize()) { val far = hypot(max(from.x, size.width - from.x), max(from.y, size.height - from.y)); clipPath(Path().apply { addOval(Rect(from, far * r.value)) }, ClipOp.Difference) { drawImage(pic) } } }
        }
    }
}

/** The sun and moon switch. It sits on photos, so its colours do not depend on the theme. */
@Composable fun ThemeSwitch(modifier: Modifier = Modifier) {
    val vm = LocalMain.current; val dark = C.dark; val reveal = LocalReveal.current
    var at by remember { mutableStateOf(Offset.Zero) }
    val x by animateFloatAsState(if (dark) 1f else 0f, spring(dampingRatio = .7f, stiffness = 380f), label = "theme")
    Box(modifier.size(76.dp, 48.dp).onGloballyPositioned { at = it.boundsInRoot().center }
        .toggleable(dark, role = Role.Switch) { on -> reveal(at) { vm.edit { it.copy(dark = on) } } }.semantics { contentDescription = "Dark theme" }, Alignment.Center) {
        Box(Modifier.size(72.dp, 38.dp).clip(CircleShape).background(Color.Black.copy(alpha = .45f)).border(1.5.dp, Color.White.copy(alpha = .75f), CircleShape).padding(4.dp)) {
            Row(Modifier.fillMaxSize().padding(horizontal = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) { Icon(Icons.Rounded.LightMode, null, Modifier.size(18.dp), tint = Color.White); Icon(Icons.Rounded.DarkMode, null, Modifier.size(18.dp), tint = Color.White) }
            Box(Modifier.offset { IntOffset((34.dp.toPx() * x).roundToInt(), 0) }.size(30.dp).clip(CircleShape).background(Color.White), Alignment.Center) {
                Icon(if (x > .5f) Icons.Rounded.DarkMode else Icons.Rounded.LightMode, null, Modifier.size(19.dp).rotate((1 - x) * 180), tint = Color(0xFF111111))
            }
        }
    }
}

// ---- pages ------------------------------------------------------------------------------------

/** Room for the bottom bar, which floats over the page. */
val BarSpace = 64.dp

/** A scrolling page that opens with full-width footage. It moves slower than the page. */
@Composable fun PhotoPage(film: Footage, min: Dp, bottom: Dp = BarSpace, top: @Composable RowScope.() -> Unit = {}, header: @Composable ColumnScope.() -> Unit, content: LazyListScope.() -> Unit) {
    val list = rememberLazyListState(); var tall by remember { mutableIntStateOf(1000) }
    val statusPx = WindowInsets.statusBars.getTop(LocalDensity.current)
    val over by remember { derivedStateOf { list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset < tall - statusPx } }
    BarIcons(over)
    Box(Modifier.fillMaxSize().floor()) {
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = WindowInsets.navigationBars.add(WindowInsets(bottom = bottom + 28.dp)).asPaddingValues()) {
            item(key = "photo") { CompositionLocalProvider(LocalContentColor provides Color.White) { Box(Modifier.fillMaxWidth().clipToBounds().background(Color(0xFF111111)).onSizeChanged { tall = it.height }) {
                Clip(film, Modifier.matchParentSize().graphicsLayer { if (list.firstVisibleItemIndex == 0) translationY = list.firstVisibleItemScrollOffset * .4f }, over)
                Box(Modifier.matchParentSize().shade())
                Column(Modifier.fillMaxWidth().heightIn(min = min).statusBarsPadding().padding(20.dp, 8.dp, 20.dp, 20.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { top(); Spacer(Modifier.weight(1f)); ThemeSwitch() }
                    Spacer(Modifier.weight(1f).heightIn(min = 40.dp)); header()
                }
            } } }
            content()
        }
        if (!over) Box(Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(C.bg))
    }
}
/** One block of a page, with the page margins. */
fun LazyListScope.block(key: Any? = null, top: Dp = 30.dp, content: @Composable () -> Unit) = item(key = key) { Box(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = top)) { content() } }

// ---- motion -----------------------------------------------------------------------------------

@Composable fun Anim(@RawRes res: Int, size: Dp, loop: Boolean = true, modifier: Modifier = Modifier) {
    val file by rememberLottieComposition(LottieCompositionSpec.RawRes(res)); val calm = calmMotion()
    val p by animateLottieCompositionAsState(file, isPlaying = !calm, iterations = if (loop) LottieConstants.IterateForever else 1)
    LottieAnimation(file, { if (calm) .5f else p }, modifier.size(size))
}
@Composable fun FlameIcon(size: Dp, lit: Boolean = true) = if (lit) Anim(R.raw.fire, size) else Icon(Icons.Rounded.LocalFireDepartment, null, Modifier.size(size), tint = LocalContentColor.current.copy(alpha = .6f))

/** Counts up to its value, which feels far better than a number just appearing. */
@Composable fun CountUp(value: Int, millis: Int = 1100, content: @Composable (Int) -> Unit) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(value) { a.animateTo(value.toFloat(), tween(millis, easing = FastOutSlowInEasing)) }
    content(a.value.roundToInt())
}

@Composable fun Confetti(trigger: Any?, modifier: Modifier = Modifier) {
    if (calmMotion() || trigger == null) return
    val colors = listOf(C.accent, Color.White, C.glow, Color(0xFF9A9A9A)).map { it.toArgb() }
    val parties = remember(trigger) { listOf(0.0 to 310, 1.0 to 230).map { (x, angle) -> Party(angle = angle, spread = 55, speed = 28f, maxSpeed = 52f, damping = .91f, colors = colors, timeToLive = 2600, position = Position.Relative(x, .55), emitter = Emitter(350, TimeUnit.MILLISECONDS).max(90)) } }
    key(trigger) { KonfettiView(modifier.fillMaxSize(), parties) }
}
