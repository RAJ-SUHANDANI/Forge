package app.forge.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import app.forge.*
import app.forge.R
import app.forge.data.*
import app.forge.move.Live
import forge.engine.*
import java.time.*
import java.time.format.*
import java.util.Locale
import kotlin.math.*

val Move.photo get() = when (this) { Move.WALK -> R.drawable.ph_walk; Move.RUN -> R.drawable.ph_run; Move.HIKE -> R.drawable.ph_hike; Move.RIDE -> R.drawable.ph_ride }
private val stamp = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.getDefault())
private fun MoveRow.whenText() = Instant.ofEpochMilli(startedAt).atZone(ZoneId.systemDefault()).format(stamp)
fun thousands(n: Int) = "%,d".format(Locale.US, n)
/** Pace on foot, speed on a bike. */
private fun Move.tempo(speed: Double?) = if (this == Move.RIDE) "%.1f".format(Locale.US, (speed ?: 0.0) * 3.6) else formatPace(speed)
private val Move.tempoUnit get() = if (this == Move.RIDE) "km/h" else "min/km"
private fun open(c: android.content.Context, action: String, own: Boolean) = runCatching { c.startActivity(Intent(action).apply { if (own) data = Uri.fromParts("package", c.packageName, null) }) }

@Composable private fun rememberRoute(id: Long): List<List<Spot>> { val vm = LocalMain.current; return produceState(vm.routes[id] ?: emptyList(), id) { value = vm.route(id) }.value }

/** Some phones stop background apps to save battery, and the counter with them. */
private fun unlimited(c: android.content.Context) = c.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)
@android.annotation.SuppressLint("BatteryLife") private fun askUnlimited(c: android.content.Context) { open(c, Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, true) }

// ---- the tab ----------------------------------------------------------------------------------

@Composable fun MoveTab(s: Snapshot, vm: MainViewModel) {
    val c = LocalContext.current; val app = c.applicationContext as ForgeApp; val d = s.move
    var allowed by remember { mutableStateOf(app.steps.allowed()) }; val on = s.player.stepsOn && allowed; var free by remember { mutableStateOf(unlimited(c)) }
    androidx.lifecycle.compose.LifecycleResumeEffect(s.player.stepsOn) { allowed = app.steps.allowed(); free = unlimited(c); onPauseOrDispose { } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> allowed = ok; if (ok) vm.setSteps(true) else { vm.say("Allow physical activity in the phone settings to count steps"); open(c, Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true) } }
    PhotoPage(Footage.TRACK, 430.dp, header = {
        if (on) { CountUp(d.steps) { Num(thousands(it), if (d.steps >= 10_000) 128.sp else 156.sp) }
            Text(if (d.steps >= s.player.stepGoal) "steps today. Goal reached." else "steps today, ${thousands(s.player.stepGoal - d.steps)} to go", fontSize = 18.sp) }
        else { Huge("Move", max = 160.dp); Spacer(Modifier.height(16.dp))
            BigButton(if (allowed) "Turn steps back on" else "Allow step counting") { if (Build.VERSION.SDK_INT >= 29 && !allowed) ask.launch(Manifest.permission.ACTIVITY_RECOGNITION) else vm.setSteps(true) } }
    }) {
        if (on && !free) block(top = 18.dp) { Card(color = C.accent, onClick = { askUnlimited(c) }) { CompositionLocalProvider(LocalContentColor provides C.onAccent) { Head("Never miss a step"); Text("Let Forge run in the background, so your phone doesn't stop the counter.", fontSize = 15.sp) } } }
        block(top = 24.dp) { TrackDial(s) }
        block { Section("Head out") { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { Move.entries.chunked(2).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { row.forEach { m -> GoTile(m, s, Modifier.weight(1f)) { vm.setup.value = m } } } } } } }
        block { WeekSteps(s) }
        block { Section("Your routes", side = if (s.moves.isEmpty()) null else "${formatKm(s.moves.sumOf { it.meters })} km in total") {
            if (s.moves.isEmpty()) Dim("Every walk and run is drawn here as its own picture.", size = 16.sp)
            var all by remember { mutableStateOf(false) }
            (if (all) s.moves else s.moves.take(5)).forEachIndexed { i, m -> if (i > 0) Rule(); MoveLine(m) { vm.detail.value = m.id } }
            if (s.moves.size > 5) { Spacer(Modifier.height(10.dp)); SoftButton(if (all) "Show fewer" else "Show all ${s.moves.size}", Modifier.fillMaxWidth()) { all = !all } }
        } }
    }
}

/** A stadium track with three lanes: steps outside, minutes in the middle, calories inside. A full lap is the day's goal. */
@Composable fun TrackDial(s: Snapshot) {
    val d = s.move; val burnGoal = (s.kg * 4.3 / 10).roundToInt() * 10
    val lanes = listOf(d.steps.toFloat() / s.player.stepGoal, d.minutes / 30f, d.kcal.toFloat() / burnGoal)
    val calm = calmMotion(); val run = remember { Animatable(if (calm) 1f else 0f) }; LaunchedEffect(Unit) { run.animateTo(1f, tween(1500, 150, FastOutSlowInEasing)) }
    val go = lanes.map { animateFloatAsState(it.coerceIn(0f, 1f), tween(900), label = "lane").value }
    val colors = listOf(C.accent, C.text, C.dim); val track = C.raised; val line = C.bg; val dot = C.bg
    Box(Modifier.fillMaxWidth().aspectRatio(1.62f).semantics(true) { contentDescription = "Today: ${thousands(d.steps)} of ${thousands(s.player.stepGoal)} steps, ${d.minutes} of 30 active minutes, about ${d.kcal} of $burnGoal calories burned" }, Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 17.dp.toPx(); val gap = 3.dp.toPx()
            for (i in 0..2) {
                val inset = w / 2 + i * (w + gap); val a = size.width - 2 * inset; val h = size.height - 2 * inset; val r = h / 2
                // Starts at the bottom of the home straight and runs anticlockwise, like a real track.
                val p = Path().apply { moveTo(inset + a / 2, inset + h); lineTo(inset + a - r, inset + h); arcTo(Rect(inset + a - h, inset, inset + a, inset + h), 90f, -180f, false); lineTo(inset + r, inset); arcTo(Rect(inset, inset, inset + h, inset + h), 270f, -180f, false); lineTo(inset + a / 2, inset + h) }
                drawPath(p, track, style = Stroke(w))
                val m = PathMeasure().apply { setPath(p, false) }; val end = m.length * go[i] * run.value
                if (end > 1) { val part = Path(); m.getSegment(0f, end, part, true); drawPath(part, colors[i], style = Stroke(w)); drawCircle(dot, w * .26f, m.getPosition((end - w * .4f).coerceAtLeast(0f))) }
            }
            // The finish line crosses all lanes.
            drawLine(line, Offset(size.width / 2, size.height - 3 * w - 2 * gap), Offset(size.width / 2, size.height), 3.dp.toPx())
        }
        Row(Modifier.clearAndSetSemantics { }, Arrangement.spacedBy(18.dp)) { listOf(Triple(formatKm(d.meters), "km", colors[0]), Triple("${d.minutes}", "min", colors[1]), Triple("${d.kcal}", "kcal", colors[2])).forEach { (n, l, col) -> Column(horizontalAlignment = Alignment.CenterHorizontally) { Num(n, 32.sp); Row(verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(8.dp).background(col)); Spacer(Modifier.width(5.dp)); Dim(l) } } } }
    }
}

@Composable private fun GoTile(m: Move, s: Snapshot, modifier: Modifier, onClick: () -> Unit) = Box(modifier.height(200.dp).background(Color(0xFF111111)).clickable(onClickLabel = m.label, role = Role.Button, onClick = onClick)) {
    val km = s.moves.filter { it.move == m }.sumOf { it.meters }
    Photo(m.photo, Modifier.matchParentSize()); Box(Modifier.matchParentSize().shade(.05f, .85f))
    CompositionLocalProvider(LocalContentColor provides Color.White) { Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) { Num(m.label.uppercase(), 58.sp); Text(if (km > 0) "${formatKm(km)} km so far" else "Not tried yet", fontSize = 14.sp, color = OnPhotoDim) } }
}

@Composable private fun WeekSteps(s: Snapshot) {
    val days = remember(s) { (6 downTo 0).map { s.today.minusDays(it.toLong()) }.map { it to s.moveDay(it) } }; val goal = s.player.stepGoal; val top = maxOf(goal, days.maxOf { it.second.steps }).toFloat()
    var sel by remember { mutableIntStateOf(6) }; val shown = days[sel]
    Section("Last 7 days", side = "${"%.1f".format(Locale.US, days.sumOf { it.second.meters } / 1000)} km") {
        Row(verticalAlignment = Alignment.Bottom) { Num(thousands(shown.second.steps), 52.sp); Spacer(Modifier.width(10.dp)); Dim("steps, ${formatKm(shown.second.meters)} km, about ${shown.second.kcal} kcal", Modifier.padding(bottom = 5.dp)) }
        Spacer(Modifier.height(12.dp)); val mark = C.text
        Row(Modifier.fillMaxWidth().height(130.dp).drawWithContent { drawContent(); val y = size.height * (1 - goal / top); drawLine(mark, Offset(0f, y), Offset(size.width, y), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))) }, Arrangement.spacedBy(6.dp), Alignment.Bottom) {
            days.forEachIndexed { i, (d, v) -> Box(Modifier.weight(1f).fillMaxHeight().clickable { sel = i }.semantics { contentDescription = "${d.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault())}, ${thousands(v.steps)} steps"; selected = sel == i }, Alignment.BottomCenter) { Box(Modifier.fillMaxWidth().fillMaxHeight((v.steps / top).coerceIn(.025f, 1f)).background(if (v.steps == 0) C.raised else if (v.steps >= goal) C.accent else if (sel == i) C.text else C.dim)) } } }
        Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(6.dp)) { days.forEachIndexed { i, (d, _) -> Text(d.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault()), Modifier.weight(1f).clearAndSetSemantics { }, fontSize = 13.sp, color = if (sel == i) C.text else C.dim, fontWeight = if (sel == i) FontWeight.Bold else FontWeight.Normal, textAlign = androidx.compose.ui.text.style.TextAlign.Center) } }
        Spacer(Modifier.height(8.dp)); Dim(if (s.player.weightKg == null || s.player.heightCm == null) "Distance and calories are estimates. Add your height and weight in About you to sharpen them." else "Distance and calories are estimates based on your body.", size = 13.sp)
    }
}

@Composable fun MoveLine(m: MoveRow, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    val route = rememberRoute(m.id)
    Box(Modifier.size(92.dp).background(Color(0xFF1C1C1C))) { if (route.isEmpty()) Photo(m.move.photo, Modifier.fillMaxSize()) else RouteSketch(route, Modifier.fillMaxSize(), width = 3.dp) }
    Spacer(Modifier.width(14.dp)); Column(Modifier.weight(1f)) { Row(verticalAlignment = Alignment.Bottom) { Num(formatKm(m.meters), 38.sp); Text(" km ${m.move.verb.lowercase()}", Modifier.padding(bottom = 3.dp), fontWeight = FontWeight.SemiBold) }; Dim(m.whenText()); Dim("${formatClock(m.seconds)}, ${m.move.tempo(m.speed)} ${m.move.tempoUnit}") }
    Icon(Icons.Rounded.ChevronRight, null, tint = C.dim)
}

// ---- before you go ----------------------------------------------------------------------------

@Composable fun MoveSetup(m: Move, s: Snapshot, vm: MainViewModel) {
    val c = LocalContext.current; val app = c.applicationContext as ForgeApp
    val close = { vm.setup.value = null }; BackHandler(onBack = close); BarIcons(true)
    var indoor by rememberSaveable { mutableStateOf(false) }; var goal by rememberSaveable { mutableStateOf(MoveGoal.OPEN) }
    var km by rememberSaveable { mutableIntStateOf(when (m) { Move.WALK -> 20; Move.RUN -> 20; Move.HIKE -> 50; Move.RIDE -> 100 }) }; var min by rememberSaveable { mutableIntStateOf(if (m == Move.RUN) 20 else 30) }; var rounds by rememberSaveable { mutableIntStateOf(6) }
    var noPlace by remember { mutableStateOf(false) }
    fun has(p: String) = c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    fun go(inside: Boolean) { vm.startMove(m, inside, goal, when (goal) { MoveGoal.OPEN -> 0; MoveGoal.DISTANCE -> km * 100; MoveGoal.TIME -> min * 60; MoveGoal.INTERVALS -> rounds }) }
    fun ready() { if (app.steps.allowed() && !s.player.stepsOn) vm.setSteps(true)
        if (indoor) { if (app.steps.allowed()) go(true) else vm.say("Allow physical activity in the phone settings to measure by steps") } else if (has(Manifest.permission.ACCESS_FINE_LOCATION)) go(false) else noPlace = true }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { ready() }
    fun begin() {
        val need = buildList { if (!indoor) { add(Manifest.permission.ACCESS_FINE_LOCATION); add(Manifest.permission.ACCESS_COARSE_LOCATION) }; if (Build.VERSION.SDK_INT >= 29) add(Manifest.permission.ACTIVITY_RECOGNITION); if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS) }.filterNot(::has)
        if (need.isEmpty()) ready() else ask.launch(need.toTypedArray())
    }
    Column(Modifier.fillMaxSize().floor().navigationBarsPadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            CompositionLocalProvider(LocalContentColor provides Color.White) { Box(Modifier.fillMaxWidth().height(380.dp).background(Color(0xFF111111))) { if (m == Move.RUN) Clip(Footage.RUN, Modifier.fillMaxSize()) else Photo(m.photo, Modifier.fillMaxSize(), true); Box(Modifier.fillMaxSize().shade(.45f, .85f))
                RoundIcon(Icons.Rounded.Close, "Close", Modifier.statusBarsPadding().padding(20.dp, 8.dp), bg = Color.Black.copy(alpha = .5f), tint = Color.White, onClick = close); Huge(m.label, Modifier.align(Alignment.BottomStart).padding(20.dp), 170.dp) } }
            Column(Modifier.padding(20.dp, 22.dp), Arrangement.spacedBy(24.dp)) {
                if (m == Move.WALK || m == Move.RUN) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Choice("Outside, with map", !indoor, Modifier.weight(1f)) { indoor = false }; Choice("Treadmill", indoor, Modifier.weight(1f)) { indoor = true } }
                Section("Goal") {
                    val options = listOf(MoveGoal.OPEN to "Just go", MoveGoal.DISTANCE to "Distance", MoveGoal.TIME to "Time") + if (m == Move.RUN) listOf(MoveGoal.INTERVALS to "Run and walk") else emptyList()
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { options.chunked(2).forEach { r -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { r.forEach { (g, l) -> Choice(l, goal == g, Modifier.weight(1f)) { goal = g } }; if (r.size == 1) Spacer(Modifier.weight(1f)) } } }
                    AnimatedVisibility(goal != MoveGoal.OPEN) { Row(Modifier.padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { when (goal) { MoveGoal.DISTANCE -> { Num("%.1f km".format(Locale.US, km / 10f), 56.sp) }; MoveGoal.TIME -> Num("$min min", 56.sp); else -> { Num("$rounds rounds", 56.sp); Dim("3 minutes to warm up, then 1 minute running and 1½ walking. ${Intervals.total(rounds) / 60} minutes in total.") } } }
                        when (goal) { MoveGoal.DISTANCE -> PlusMinus({ km = (km - if (km > 100) 10 else 5).coerceAtLeast(5) }, { km = (km + if (km >= 100) 10 else 5).coerceAtMost(2000) }); MoveGoal.TIME -> PlusMinus({ min = (min - 5).coerceAtLeast(5) }, { min = (min + 5).coerceAtMost(600) }); else -> PlusMinus({ rounds = (rounds - 1).coerceAtLeast(2) }, { rounds = (rounds + 1).coerceAtMost(15) }) }
                    } }
                }
                Dim((if (indoor) "Distance comes from your steps, so it is an estimate. Keep the phone on you." else "Keeps recording with the screen off. Your route stays on this phone." + if (s.player.maps) " To draw the streets, the app downloads map pictures of the area around you." else "") + if (m.counts(0.0, 600)) " Ten minutes or more keeps your streak." else "", size = 15.sp)
            }
        }
        Box(Modifier.padding(20.dp, 10.dp, 20.dp, 14.dp)) { BigButton("Start", onClick = ::begin) }
    }
    if (noPlace) AlertDialog({ noPlace = false }, title = { Text("No precise location") }, text = { Text(if (m == Move.WALK || m == Move.RUN) "Without it there is no map. You can allow it in settings, or measure by steps instead." else "Forge needs it to measure your route. You can allow it in settings.") },
        confirmButton = { TextButton({ noPlace = false; open(c, Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true) }) { Text("Open settings") } }, dismissButton = { if ((m == Move.WALK || m == Move.RUN) && app.steps.allowed()) TextButton({ noPlace = false; go(true) }) { Text("Use steps") } })
}
@Composable private fun PlusMinus(less: () -> Unit, more: () -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { RoundIcon(Icons.Rounded.Remove, "Less", Modifier.size(56.dp), onClick = less); RoundIcon(Icons.Rounded.Add, "More", Modifier.size(56.dp), onClick = more) }

// ---- on the way -------------------------------------------------------------------------------

@Composable fun LiveScreen(l: Live, s: Snapshot, vm: MainViewModel) {
    val c = LocalContext.current; var asking by remember { mutableStateOf(false) }; val r = l.row
    BackHandler { vm.liveHidden.value = true }; BarIcons(r.indoor)
    Column(Modifier.fillMaxSize().background(C.bg)) {
        Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF111111))) {
            if (r.indoor) { Photo(l.move.photo, Modifier.fillMaxSize(), true); Box(Modifier.fillMaxSize().shade(.4f, .6f)) } else RouteMap(l.lines, s.player.maps, Modifier.fillMaxSize(), l.here, true)
            Row(Modifier.statusBarsPadding().padding(16.dp, 8.dp).fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { RoundIcon(Icons.Rounded.KeyboardArrowDown, "Back to the app, keep recording", bg = C.bg) { vm.liveHidden.value = true }
                Text(if (l.paused) "Paused" else l.move.verb, Modifier.background(if (l.paused) C.accent else C.bg).padding(14.dp, 10.dp), color = if (l.paused) C.onAccent else C.text, fontWeight = FontWeight.Bold) }
            if (!r.indoor && (l.gpsOff || l.searching)) Column(Modifier.align(Alignment.Center).padding(28.dp).background(C.bg).padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Head(if (l.gpsOff) "Location is off" else "Finding you"); Spacer(Modifier.height(4.dp)); Dim(if (l.gpsOff) "Switch it on to draw your route." else "Go outside with a clear view of the sky. The clock is already running.", align = androidx.compose.ui.text.style.TextAlign.Center)
                if (l.gpsOff) { Spacer(Modifier.height(12.dp)); SoftButton("Open location settings") { open(c, Settings.ACTION_LOCATION_SOURCE_SETTINGS, false) } } }
        }
        l.interval?.let { i -> val col by animateColorAsState(if (i.run) C.accent else C.raised, label = "interval"); CompositionLocalProvider(LocalContentColor provides if (i.run) C.onAccent else C.text) { Row(Modifier.fillMaxWidth().background(col).padding(20.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Num(if (i.run) "RUN" else "WALK", 44.sp); Text(if (i.round == 0) "Warming up" else "Round ${i.round} of ${i.rounds}", fontSize = 15.sp) }; Num(formatClock(i.left), 64.sp) } } }
        l.progress?.takeIf { l.interval == null }?.let { Bar(it, color = C.accent, height = 8.dp) }
        Column(Modifier.navigationBarsPadding().padding(20.dp, 14.dp)) {
            Row(verticalAlignment = Alignment.Bottom) { Num(formatKm(r.meters), 116.sp); Text(" km", Modifier.padding(bottom = 14.dp), fontFamily = Loud, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold) }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 16.dp)) { listOf(formatClock(r.seconds) to "time", l.move.tempo(l.speed) to l.move.tempoUnit, "${r.kcal}" to "kcal", if (l.move == Move.HIKE) "${r.climb.toInt()} m" to "climbed" else if (l.move == Move.RIDE) l.move.tempo(r.speed) to "average" else thousands(r.steps) to "steps").forEach { (n, t) -> Column(Modifier.weight(1f)) { Num(n, 32.sp); Dim(t) } } }
            if (l.paused) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { BigButton("Finish", Modifier.weight(1f), Icons.Rounded.Flag, C.text, C.bg, !l.finishing) { if (r.meters < 50 && r.movingSec < 60) asking = true else vm.finishMove() }; BigButton("Resume", Modifier.weight(1f), Icons.Rounded.PlayArrow, enabled = !l.finishing, onClick = vm::resumeMove) }
            else BigButton("Pause", icon = Icons.Rounded.Pause, onClick = vm::pauseMove)
        }
    }
    if (asking) AlertDialog({ asking = false }, title = { Text("That was very short") }, text = { Text("There is not enough to save yet.") }, confirmButton = { TextButton({ asking = false; vm.resumeMove() }) { Text("Keep going") } }, dismissButton = { TextButton({ asking = false; vm.dropMove() }) { Text("Stop without saving") } })
}

/** Shown above the tabs while you look around the app during a walk or run. */
@Composable fun LiveStrip(l: Live, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().background(C.accent).clickable(role = Role.Button, onClickLabel = "Open", onClick = onClick).padding(20.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
    CompositionLocalProvider(LocalContentColor provides C.onAccent) { Text(if (l.paused) "Paused" else l.move.verb, Modifier.weight(1f), fontWeight = FontWeight.Bold); Num("${formatKm(l.row.meters)} km", 26.sp); Spacer(Modifier.width(16.dp)); Num(formatClock(l.row.seconds), 26.sp); Spacer(Modifier.width(8.dp)); Icon(Icons.Rounded.KeyboardArrowUp, null) }
}

// ---- afterwards -------------------------------------------------------------------------------

@Composable fun MoveDetail(m: MoveRow, s: Snapshot, vm: MainViewModel) {
    val route = rememberRoute(m.id); var asking by remember { mutableStateOf(false) }; val close = { vm.detail.value = null }; BackHandler(onBack = close); BarIcons(route.isEmpty())
    Column(Modifier.fillMaxSize().background(C.bg)) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(.44f).background(Color(0xFF111111))) {
            if (route.isEmpty()) { Photo(m.move.photo, Modifier.fillMaxSize(), true); Box(Modifier.fillMaxSize().shade(.4f, .3f)) } else RouteMap(route, s.player.maps, Modifier.fillMaxSize())
            Row(Modifier.statusBarsPadding().padding(16.dp, 8.dp).fillMaxWidth(), Arrangement.SpaceBetween) { RoundIcon(Icons.Rounded.ArrowBack, "Back", bg = C.bg, onClick = close); RoundIcon(Icons.Rounded.Delete, "Delete", bg = C.bg) { asking = true } }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp, 16.dp)) {
            Row(verticalAlignment = Alignment.Bottom) { Num(formatKm(m.meters), 100.sp); Text(" km", Modifier.padding(bottom = 11.dp), fontFamily = Loud, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold) }
            Dim("${m.move.label}, ${m.whenText()}" + if (m.indoor) ", measured by steps" else "", size = 16.sp); Spacer(Modifier.height(18.dp))
            val facts = listOfNotNull(formatClock(m.seconds) to "total time", formatClock(m.movingSec) to "moving", m.move.tempo(m.speed) to "average ${m.move.tempoUnit}", if (m.fast > 0) m.move.tempo(m.fast) to "fastest ${m.move.tempoUnit}" else null, "${m.kcal}" to "kcal, estimate", if (m.steps > 0) thousands(m.steps) to "steps" else null, if (!m.indoor) "${m.climb.toInt()} m" to "climbed" else null, "+${m.xp}" to "XP")
            facts.chunked(3).forEach { row -> Rule(); Row(Modifier.padding(vertical = 12.dp)) { row.forEach { (n, t) -> Column(Modifier.weight(1f)) { Num(n, 34.sp); Dim(t, size = 13.sp) } }; repeat(3 - row.size) { Spacer(Modifier.weight(1f)) } } }
            val sp = m.splitList
            if (sp.isNotEmpty()) { Spacer(Modifier.height(14.dp)); Section("Every kilometre", side = m.move.tempoUnit) { val best = sp.min(); sp.forEachIndexed { i, t -> Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) { Num("${i + 1}", 22.sp, Modifier.width(34.dp), C.dim)
                Box(Modifier.weight(1f)) { Box(Modifier.fillMaxWidth((best.toFloat() / t).pow(1.6f).coerceIn(.2f, 1f)).height(28.dp).background(if (t == best) C.accent else C.raised)) }; Spacer(Modifier.width(12.dp)); Num(if (m.move == Move.RIDE) m.move.tempo(1000.0 / t) else formatClock(t), 24.sp) } } } }
            Spacer(Modifier.height(20.dp))
        }
    }
    if (asking) AlertDialog({ asking = false }, title = { Text("Delete this ${m.move.label.lowercase()}?") }, text = { Text("The route and its numbers are gone for good. The XP you earned stays.") }, confirmButton = { TextButton({ asking = false; vm.deleteMove(m.id); close() }) { Text("Delete") } }, dismissButton = { TextButton({ asking = false }) { Text("Keep") } })
}

/** The drawn route, at the top of the rewards. */
@Composable fun RouteReveal(m: MoveRow) { val route = rememberRoute(m.id); if (route.isNotEmpty()) Column(Modifier.fillMaxWidth().background(Color(0xFF1C1C1C))) { RouteSketch(route, Modifier.fillMaxWidth().height(230.dp), width = 6.dp, pad = 26.dp, draw = true); Row(Modifier.padding(16.dp, 0.dp, 16.dp, 14.dp), verticalAlignment = Alignment.Bottom) { Num(formatKm(m.meters), 44.sp, color = Color.White); Text(" km in ${formatClock(m.seconds)}", Modifier.padding(bottom = 4.dp), color = Color.White, fontWeight = FontWeight.SemiBold) } } }
