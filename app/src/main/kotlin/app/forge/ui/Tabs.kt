package app.forge.ui

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import app.forge.MainViewModel
import app.forge.data.*
import forge.engine.*
import java.time.*
import java.time.format.*
import java.util.Locale

private val short = DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())
private val long = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.getDefault())
private fun DayOfWeek.letter() = getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault())
private fun setsText(e: Exercise, sets: List<Int>) = if (sets.distinct().size > 1) "${e.amount(sets.min())} to ${e.amount(sets.max())}" else if (sets.size > 1) "${sets.size} × ${e.amount(sets[0])}" else e.amount(sets[0])

/** A row with a photo on the left and a number on the right, divided by thin lines. */
@Composable private fun PhotoRow(e: Exercise, title: String, detail: String?, number: String, faint: Boolean = false) = Row(Modifier.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
    ExerciseBadge(e, 60.dp); Spacer(Modifier.width(14.dp))
    Column(Modifier.weight(1f)) { Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold); if (detail != null) Dim(detail) }
    Spacer(Modifier.width(10.dp)); if (faint) Dim(number) else Num(number)
}

// ---- Today ------------------------------------------------------------------------------------

@Composable fun TodayTab(s: Snapshot, vm: MainViewModel, train: (WorkoutPlan) -> Unit) {
    val done = s.streak.trainedOn(s.today); val p = s.plan
    val (hello, line) = remember(s) { Coach.greeting(s.streak, s.today, s.recovery, s.player.name, LocalTime.now().hour) }
    val tall = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * .68f).dp.coerceIn(420.dp, 680.dp)
    PhotoPage(p.exercises.first().mood, tall, top = {
        Row(Modifier.semantics(true) { contentDescription = "${s.streak.current} day streak" }, verticalAlignment = Alignment.CenterVertically) { FlameIcon(40.dp, s.streak.current > 0); Spacer(Modifier.width(4.dp)); Num("${s.streak.current}", 38.sp); Spacer(Modifier.width(8.dp)); Text("day\nstreak", fontSize = 13.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold) }
    }, header = {
        if (done || s.recovery) Text(if (done) "Done for today" else "Recovery day, so this is optional", fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Huge(p.name, max = 132.dp); Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) { listOf("${p.minutes}" to "min", "${p.sets.size}" to "sets", "${p.exercises.size}" to "moves").forEach { (n, l) -> Row(verticalAlignment = Alignment.Bottom) { Num(n, 44.sp); Spacer(Modifier.width(5.dp)); Text(l, Modifier.padding(bottom = 4.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold) } } }
        Spacer(Modifier.height(18.dp))
        if (done) SoftButton("Train again for extra XP", Modifier.fillMaxWidth(), Icons.Rounded.Replay, Color.White) { train(p) }
        else { BigButton("Start", shine = true) { train(p) }; Spacer(Modifier.height(10.dp)); SoftButton("Low energy? Do the 2-minute Spark", Modifier.fillMaxWidth(), Icons.Rounded.Bolt, Color.White) { train(s.spark) } }
    }) {
        block(top = 26.dp) { FullDayCard(s) { vm.openPrize(it) } }
        block(top = 30.dp) { WeekBar(s, hello, line) }
        if (s.player.chests > 0 && done) block(top = 18.dp) { Banner("Your reward card is ready", "Flip it to see what you got", vm::openStoredChest) }
        if (!s.player.aboutDone) block(top = 18.dp) { Banner("Make this plan yours", "Goal, body and injuries. Takes a minute.", vm::openAbout) }
        if (s.streak.shieldedDays.any { it >= s.today.minusDays(2) }) block(top = 18.dp) { Note(Icons.Rounded.Shield, "A shield covered your missed day. Your streak is still alive.") }
        block(top = 14.dp) { MoveStrip(s) { vm.tab.value = 1 } }
        block { Section("The work") {
            p.exercises.forEachIndexed { i, e -> if (i > 0) Rule(); PhotoRow(e, e.label, if (e.camera) null else "You count this one", setsText(e, p.sets.filter { it.exercise == e }.map { it.target })) }
            if (s.player.aboutDone) { Spacer(Modifier.height(6.dp)); Dim("Made for: ${s.profile.summary}") }
        } }
        block { val n = s.quests.count { it.done(s.dayStats) }; Section("Today's quests", side = if (n == 3) "All done" else "$n of 3") {
            s.quests.forEachIndexed { i, q -> val ok = q.done(s.dayStats); if (i > 0) Rule()
                Row(Modifier.padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(30.dp, 28.dp).clip(Slant).background(if (ok) C.accent else Color.Transparent).border(2.dp, if (ok) C.accent else C.dim, Slant).semantics { contentDescription = if (ok) "Done" else "Not done yet" }, Alignment.Center) { if (ok) Icon(Icons.Rounded.Check, null, Modifier.size(20.dp), tint = C.onAccent) }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) { Text(q.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold); if (!ok && q.target > 1) { Spacer(Modifier.height(8.dp)); Bar(q.progress(s.dayStats).toFloat() / q.target, height = 4.dp) } }
                    Spacer(Modifier.width(14.dp)); Dim("+${q.xp} XP")
                } }
        } }
        item { ChallengeBand(s) }
        block { Section("Level ${s.level.number}", side = "${s.level.need - s.level.into} XP to level ${s.level.number + 1}") { Bar(s.level.fraction, height = 12.dp) } }
        nearest(s)?.let { a -> block { Section(if (a.fraction(s.lifetime) >= .75f) "Almost there" else "Next achievement", side = "${a.value(s.lifetime)} of ${a.target}") { Text(a.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold); Dim(a.detail); Spacer(Modifier.height(12.dp)); Bar(a.fraction(s.lifetime)) } } }
    }
}

/** The three things that make a day complete, filling up as you go. */
@Composable private fun FullDayCard(s: Snapshot, open: (LocalDate) -> Unit) {
    val full = s.today in s.fullDays; val parts = s.parts; val waiting = s.prizes.firstOrNull()
    Section(if (full) "Day complete" else "Full day", side = if (full) (if (s.fullRun > 1) "${s.fullRun} in a row" else "Nice work") else "${parts.count { it.done }} of ${parts.size}") {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(2.dp)) { parts.forEach { p -> val on = p.done || full; val fill by androidx.compose.animation.core.animateFloatAsState(if (on) 1f else p.fraction, androidx.compose.animation.core.tween(900), label = "part"); val body = C.card; val hot = C.accent
            Column(Modifier.weight(1f).height(104.dp).clip(Slant).drawBehind { drawRect(body); val h = size.height * fill; drawRect(hot, Offset(0f, size.height - h), Size(size.width, h), alpha = if (on) 1f else .55f) }.semantics(true) { contentDescription = "${p.title}: ${if (on) "done" else if (p.goal > 1) "${p.now} of ${p.goal}" else "not done yet"}" }.padding(vertical = 12.dp), Arrangement.SpaceBetween, Alignment.CenterHorizontally) {
                val ink = if (on) C.onAccent else C.text
                Box(Modifier.height(44.dp), Alignment.Center) { if (on) Icon(Icons.Rounded.Check, null, Modifier.size(42.dp), tint = ink) else if (p.goal > 1) Num(if (p.goal > 99) thousands(p.now) else "${p.now}/${p.goal}", 34.sp, color = ink) else Icon(Icons.Rounded.FitnessCenter, null, Modifier.size(34.dp), tint = ink) }
                Text(p.title.uppercase(), color = ink, fontFamily = Loud, fontSize = 19.sp, fontWeight = FontWeight.Black, maxLines = 1) } } }
        Spacer(Modifier.height(10.dp))
        if (waiting != null) BigButton("Open your prize", icon = Icons.Rounded.CardGiftcard, shine = true) { open(waiting) }
        else if (full) Dim("Prize opened. That makes ${s.fullDays.size} full ${if (s.fullDays.size == 1) "day" else "days"} so far.", size = 15.sp)
        else Dim(if (parts.size == 1) "Finish it for a prize card, rare or better." else "Finish everything for a prize card, ${if ((s.fullDays.size + 1) % 7 == 0) "epic" else "rare"} or better.", size = 15.sp)
    }
}

private fun nearest(s: Snapshot) = Achievements.all.filter { "ach:${it.id}" !in s.unlocks && it.fraction(s.lifetime) < 1f && it.value(s.lifetime) > 0 }.maxByOrNull { it.fraction(s.lifetime) }

@Composable private fun Banner(title: String, detail: String, onClick: () -> Unit) = Card(color = C.accent, onClick = onClick) { Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { CompositionLocalProvider(LocalContentColor provides C.onAccent) { Head(title); Text(detail, fontSize = 15.sp) } }; Icon(Icons.Rounded.ArrowForward, null, Modifier.size(28.dp), tint = C.onAccent) } }

/** The day's movement in one line. Opens the Move tab. */
@Composable private fun MoveStrip(s: Snapshot, onClick: () -> Unit) = Row(Modifier.fillMaxWidth().background(C.card).clickable(role = Role.Button, onClickLabel = "Open Move", onClick = onClick).padding(16.dp, 14.dp), verticalAlignment = Alignment.CenterVertically) {
    val d = s.move; listOf(thousands(d.steps) to "steps", formatKm(d.meters) to "km", "${d.kcal}" to "kcal").forEach { (n, l) -> Column(Modifier.weight(1f)) { Num(n, 32.sp); Dim(l) } }; Icon(Icons.Rounded.ArrowForward, null)
}

/** This week on the bar: every trained day adds a pair of plates. */
@Composable private fun WeekBar(s: Snapshot, hello: String, line: String) {
    val week = (0..6).map { Challenges.weekStart(s.today).plusDays(it.toLong()) }; val days = week.count { "$it" in s.trainedDays }; val done = s.streak.trainedOn(s.today)
    Column(Modifier.fillMaxWidth()) {
        Head(hello); Spacer(Modifier.height(3.dp)); Dim(line, size = 16.sp); Spacer(Modifier.height(16.dp))
        Barbell(days, Modifier.semantics { contentDescription = "$days ${if (days == 1) "day" else "days"} trained this week" }, !done)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.Bottom) { CountUp(barWeight(days).toInt()) { Num("$it", 60.sp) }; Text(" KG", Modifier.padding(bottom = 6.dp), fontFamily = Loud, fontSize = 28.sp, fontWeight = FontWeight.Black); Spacer(Modifier.width(12.dp))
            Dim(if (done) "on this week's bar" else "Train today to load ${Plates[days.coerceAtMost(6)].second.let { if (it % 1.0 == 0.0) "${it.toInt()}" else "$it" }} kg a side", Modifier.weight(1f).padding(bottom = 7.dp), size = 15.sp) }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(3.dp)) { var n = 0; week.forEach { d -> val on = "$d" in s.trainedDays; val now = d == s.today; val shield = d in s.streak.shieldedDays; val rest = d.dayOfWeek in s.player.recovery; val c = if (on) Plates[n++].first else C.card
            val state = when { on -> "trained"; shield -> "covered by a shield"; rest -> "recovery day"; else -> "not trained" }; val ink = if (on && c.luminance() > .3f) Color(0xFF0E0F11) else if (on) Color.White else if (now) C.text else C.dim
            Box(Modifier.weight(1f).height(42.dp).clip(Slant).background(c).then(if (now && !on) Modifier.border(2.dp, C.text, Slant) else Modifier).semantics(true) { contentDescription = "${d.dayOfWeek.letter()}, $state" }, Alignment.Center) {
                if (shield) Icon(Icons.Rounded.Shield, null, Modifier.size(19.dp), tint = C.mark) else if (rest && !on) Icon(Icons.Rounded.Bedtime, null, Modifier.size(17.dp), tint = ink) else Text(d.dayOfWeek.letter().take(3).uppercase(), Modifier.clearAndSetSemantics { }, color = ink, fontFamily = Loud, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1) } } }
    }
}

@Composable private fun ChallengeBand(s: Snapshot) {
    val c = s.challenge; val n = s.weekProgress; val m = c.medal(n); val left = Planner.daysBetween(s.today, Challenges.weekStart(s.today).plusDays(6)).toInt()
    CompositionLocalProvider(LocalContentColor provides Color.White) { Box(Modifier.padding(top = 34.dp).fillMaxWidth().background(Color(0xFF111111))) {
        Photo(c.exercise.photo, Modifier.matchParentSize()); Box(Modifier.matchParentSize().shade(.6f, .9f).background(Color.Black.copy(alpha = .38f)))
        Column(Modifier.fillMaxWidth().padding(20.dp, 22.dp)) {
            Row { Column(Modifier.weight(1f)) { Head("Weekly challenge"); Dim("${c.exercise.label}, ${if (left == 0) "last day" else if (left == 1) "1 day left" else "$left days left"}", size = 15.sp, color = OnPhotoDim) } }
            Spacer(Modifier.height(64.dp)); Num(c.exercise.amount(n), 104.sp); Spacer(Modifier.height(12.dp))
            Bar(n.toFloat() / c.gold, color = C.glow, track = Color.White.copy(alpha = .3f), height = 8.dp); Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { listOf(c.bronze, c.silver, c.gold).forEachIndexed { i, t -> Text("${Challenges.medalNames[i + 1]} ${c.exercise.amount(t)}", Modifier.semantics { contentDescription = "${Challenges.medalNames[i + 1]} at ${c.exercise.amount(t)}, ${if (m > i) "won" else "not yet"}" }, color = if (m > i) C.glow else OnPhotoDim, fontWeight = FontWeight.Bold) } }
        }
    } }
}

// ---- Progress ---------------------------------------------------------------------------------

@Composable fun ProgressTab(s: Snapshot, vm: MainViewModel) {
    var ex by remember { mutableStateOf(s.profile.allowed.first()) }
    var span by remember { mutableIntStateOf(14) }
    var open by remember { mutableStateOf<LocalDate?>(null) }
    var all by remember { mutableStateOf(false) }
    PhotoPage(Footage.BARS, 400.dp, header = { Huge("Progress", max = 120.dp); Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth()) { listOf("${s.workouts.size}" to "workouts", "${s.streak.best}" to "best streak", "${s.sets.filter { !it.ex.timed }.sumOf { it.done }}" to "total reps", "%.0f".format(Locale.US, s.moves.sumOf { it.meters } / 1000) to "km moved").forEach { (n, l) -> Column(Modifier.weight(1f)) { Num(n, 46.sp); Dim(l, color = OnPhotoDim) } } }
    }) {
        if (s.workouts.isEmpty() && s.moves.isEmpty()) block(top = 22.dp) { Note(Icons.Rounded.AutoGraph, "Your first workout will light this page up.") }
        block { Section("Your work") {
            Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { Exercise.entries.forEach { e -> Choice(e.label, ex == e) { ex = e } } }
            Spacer(Modifier.height(6.dp)); Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf(7 to "Week", 14 to "2 weeks", 30 to "Month").forEach { (n, l) -> Choice(l, span == n) { span = n } } }
            Spacer(Modifier.height(20.dp))
            val values = remember(s, ex, span) { val m = s.sets.filter { it.ex == ex }.groupBy { it.date }.mapValues { (_, l) -> l.sumOf { it.done } }; (span - 1 downTo 0).map { val d = s.today.minusDays(it.toLong()); d to (m[d.toString()] ?: 0) } }
            Chart(values, ex)
        } }
        block { val goal = listOf(1, 7, 30, 75, 150).firstOrNull { it > s.fullDays.size }; Section("Full days", side = if (s.fullRun > 0) "${s.fullRun} in a row" else null) {
            Row(verticalAlignment = Alignment.CenterVertically) { Num("${s.fullDays.size}", 76.sp); Spacer(Modifier.width(18.dp)); Column(Modifier.weight(1f)) { Dim(if (goal == null) "Every full-day trophy is yours." else "${goal - s.fullDays.size} more for the next trophy", size = 16.sp); if (goal != null) { Spacer(Modifier.height(10.dp)); Bar(s.fullDays.size.toFloat() / goal, height = 12.dp) } } } } }
        block { Section("Strength rank", side = s.rank.name) { Dim(s.rank.line, size = 16.sp); Spacer(Modifier.height(6.dp))
            Exercise.entries.filter { it.camera }.forEachIndexed { i, e -> val b = s.best[e] ?: 0; if (i > 0) Rule(); PhotoRow(e, e.label, Ranks.nextTarget(e, b)?.let { "Next step at ${e.amount(it)}" } ?: "Top step reached", if (b > 0) e.amount(b) else "None yet", b == 0) }
            Spacer(Modifier.height(8.dp)); Dim("Best single sets seen by the camera. Knee and raised push-ups don't count here.") } }
        val own = Exercise.entries.filter { !it.camera && (s.best[it] ?: 0) > 0 }
        if (own.isNotEmpty()) block { Section("Bests you counted") { own.forEachIndexed { i, e -> if (i > 0) Rule(); PhotoRow(e, e.label, null, e.amount(s.best.getValue(e))) } } }
        block { Section("Last 15 weeks", side = "Tap a day to see it") { Heat(s) { open = it } } }
        val list = Achievements.all.sortedWith(compareByDescending<Achievement> { "ach:${it.id}" in s.unlocks }.thenByDescending { it.fraction(s.lifetime) })
        block { Section("Achievements", side = "${Achievements.all.count { "ach:${it.id}" in s.unlocks }} of ${Achievements.all.size}") {
            (if (all) list else list.take(6)).forEachIndexed { i, a -> val on = "ach:${a.id}" in s.unlocks; if (i > 0) Rule()
                Row(Modifier.padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) { PlateBadge(plateColor(i), on); Spacer(Modifier.width(14.dp)); Column(Modifier.weight(1f)) { Text(a.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold); Dim(a.detail); if (!on) { Spacer(Modifier.height(7.dp)); Bar(a.fraction(s.lifetime), height = 4.dp) } }; Spacer(Modifier.width(12.dp)); Dim("+${a.xp} XP") } }
            Spacer(Modifier.height(10.dp)); SoftButton(if (all) "Show fewer" else "Show all achievements", Modifier.fillMaxWidth()) { all = !all }
        } }
    }
    open?.let { DaySheet(s, it, { id -> open = null; vm.detail.value = id }) { open = null } }
}

@Composable private fun Chart(values: List<Pair<LocalDate, Int>>, e: Exercise) {
    val top = values.maxOf { it.second }; val color = C.mark; val track = C.raised
    var sel by remember(values) { mutableStateOf<Int?>(null) }
    val shown = sel?.let { values[it] }
    Row(verticalAlignment = Alignment.Bottom) { Num(e.amount(shown?.second ?: values.sumOf { it.second }), 56.sp); Spacer(Modifier.width(10.dp)); Dim(shown?.first?.format(short) ?: "in total", Modifier.padding(bottom = 6.dp), size = 15.sp) }
    Spacer(Modifier.height(10.dp))
    Row(Modifier.fillMaxWidth().height(140.dp), Arrangement.spacedBy(if (values.size > 20) 3.dp else 6.dp), Alignment.Bottom) {
        values.forEachIndexed { i, (d, v) -> Box(Modifier.weight(1f).fillMaxHeight().clickable(onClickLabel = d.format(short)) { sel = if (sel == i) null else i }.semantics { contentDescription = "${d.format(short)}, ${e.amount(v)}" }, Alignment.BottomCenter) {
            Box(Modifier.fillMaxWidth().fillMaxHeight(if (top == 0 || v == 0) .025f else (v.toFloat() / top).coerceAtLeast(.05f)).background(if (v == 0) track else if (sel == null || sel == i) color else color.copy(alpha = .4f))) } }
    }
    Spacer(Modifier.height(6.dp)); Row { Dim(values.first().first.format(short), Modifier.weight(1f), size = 12.sp); Dim("Today", size = 12.sp) }
}

@Composable private fun Heat(s: Snapshot, onDay: (LocalDate) -> Unit) {
    val xp = remember(s) { (s.sets.map { it.date to Xp.ofSet(SetScore(it.ex, it.done, it.target, 0, 0)) } + s.moves.map { it.date to (it.meters / 1000 * it.move.xpPerKm).toInt().coerceAtLeast(1) }).groupBy({ it.first }, { it.second }).mapValues { (_, l) -> l.sum() } }
    val top = (xp.values.maxOrNull() ?: 1).coerceAtLeast(1); val start = Challenges.weekStart(s.today).minusWeeks(14)
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp)) { for (w in 0..14) Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) { for (d in 0..6) { val day = start.plusDays(w * 7L + d); val v = xp[day.toString()] ?: 0
        val color = when { day > s.today -> Color.Transparent; v > 0 -> C.mark.copy(alpha = .35f + .65f * v / top); day in s.streak.shieldedDays -> C.dim.copy(alpha = .5f); else -> C.raised }
        Box(Modifier.fillMaxWidth().aspectRatio(1f).background(color).then(if (v > 0) Modifier.clickable { onDay(day) }.semantics { contentDescription = day.format(short) } else Modifier)) } } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun DaySheet(s: Snapshot, d: LocalDate, move: (Long) -> Unit, close: () -> Unit) = ModalBottomSheet(close, containerColor = C.bg, shape = Edge) {
    Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding().padding(bottom = 32.dp).verticalScroll(rememberScrollState())) {
        Title(d.format(short))
        s.workouts.filter { it.date == d.toString() }.sortedBy { it.startedAt }.forEach { w ->
            Spacer(Modifier.height(18.dp)); Row { Head(w.name, Modifier.weight(1f)); Text("+${w.xp} XP", color = C.mark, fontWeight = FontWeight.Bold) }
            s.sets.filter { it.workoutId == w.id }.forEach { r -> Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) { ExerciseBadge(r.ex, 34.dp); Spacer(Modifier.width(10.dp)); Text(r.ex.label, Modifier.weight(1f)); Text(r.ex.amount(r.done) + if (r.target > 0) " of ${r.ex.amount(r.target)}" else "", fontWeight = FontWeight.Bold) } }
        }
        s.moves.filter { it.date == d.toString() }.forEach { m -> Spacer(Modifier.height(10.dp)); MoveLine(m) { move(m.id) } }
        s.steps[d.toString()]?.let { Spacer(Modifier.height(14.dp)); Dim("${thousands(it)} steps", size = 16.sp) }
        s.logs[d.toString()]?.let { l -> Spacer(Modifier.height(16.dp)); Dim(listOfNotNull(l.weight?.let { "$it kg" }, l.sleep?.let { "$it h sleep" }, l.note.ifBlank { null }).joinToString(", ")) }
    }
}

// ---- Plan -------------------------------------------------------------------------------------

@Composable fun PlanTab(s: Snapshot, vm: MainViewModel, train: (WorkoutPlan) -> Unit) {
    var editing by remember { mutableStateOf<Routine?>(null) }
    editing?.let { RoutineEditor(it, { editing = null }) { r -> vm.saveRoutine(r); editing = null }; return }
    PhotoPage(Footage.LIFT, 330.dp, header = { Huge("Plan", max = 150.dp) }) {
        block { Section("Coming up") {
            for (i in 0..6) { val d = s.today.plusDays(i.toLong()); val rest = d.dayOfWeek in s.player.recovery
                val p = if (i == 0) s.plan else Planner.workout(Exercise.entries.associateWith { s.maxOf(it) }, s.player.minutes, d, rest, s.profile)
                if (i > 0) Rule()
                Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.width(58.dp)) { Num("${d.dayOfMonth}", 30.sp, color = if (i == 0) C.mark else C.text); Dim(if (i == 0) "Today" else d.dayOfWeek.letter(), size = 13.sp) }; Column(Modifier.weight(1f)) { Text(if (rest) "Recovery" else p.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold); Dim(if (rest) "Rest, or ${p.minutes} easy minutes" else p.exercises.joinToString { it.label }) }; if (i == 0 && s.streak.trainedOn(d)) Icon(Icons.Rounded.Check, "Done", tint = C.mark) else if (!rest) Dim("${p.minutes} min") } }
        } }
        item { Column(Modifier.padding(top = 30.dp)) { Section("Modes", Modifier.padding(horizontal = 20.dp), side = "Built from your numbers") { }
            LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(Mode.entries) { m -> ModeTile(m, s, train) } } } }
        block { Section("Max tests") { Dim("Test every few weeks. It sets your targets and your rank."); Spacer(Modifier.height(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { s.profile.allowed.chunked(2).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { row.forEach { MaxTile(s, it, Modifier.weight(1f), train) } } } } } }
        block { Section("My routines") {
            if (s.routines.isEmpty()) Dim("Build your own workout and it will live here.", size = 16.sp)
            s.routines.forEachIndexed { i, r -> val p = remember(r) { r.plan() }; if (i > 0) Rule()
                Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Text(r.name, fontSize = 17.sp, fontWeight = FontWeight.SemiBold); Dim("${p.sets.size} sets, ${p.minutes} min") }; RoundIcon(Icons.Rounded.Edit, "Edit ${r.name}") { editing = r }; Spacer(Modifier.width(6.dp)); RoundIcon(Icons.Rounded.PlayArrow, "Start ${r.name}", bg = C.accent, tint = C.onAccent) { train(p) } } }
            Spacer(Modifier.height(12.dp)); SoftButton("New routine", Modifier.fillMaxWidth(), Icons.Rounded.Add) { editing = Routine(name = "", sets = Routine.encode(listOf(SetSpec(Exercise.PUSHUP, 8, 45), SetSpec(Exercise.SQUAT, 12, 45)))) }
        } }
    }
}

private val Mode.still get() = when (this) { Mode.TABATA -> Footage.ROPES.still; Mode.INTERVALS -> Footage.BAG.still; Mode.EVERY_MINUTE -> Footage.DEADLIFT.still; Mode.MAX_ROUNDS -> Footage.JUMP.still; Mode.LADDER -> Footage.PUSH.still; Mode.CORE -> app.forge.R.drawable.ph_situp; Mode.LEGS -> Footage.SQUAT.still }
@Composable private fun ModeTile(m: Mode, s: Snapshot, train: (WorkoutPlan) -> Unit) { val p = remember(s) { m.plan(Exercise.entries.associateWith { s.maxOf(it) }, s.profile) }
    Box(Modifier.size(236.dp, 310.dp).background(Color(0xFF111111)).clickable(onClickLabel = "Start ${m.label}", role = Role.Button) { train(p) }) {
        Photo(m.still, Modifier.matchParentSize()); Box(Modifier.matchParentSize().shade(.1f, .95f))
        CompositionLocalProvider(LocalContentColor provides Color.White) { Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) { Huge(m.label, max = 58.dp); Spacer(Modifier.height(4.dp)); Text(m.line, fontSize = 14.sp, lineHeight = 19.sp, color = OnPhotoDim); Spacer(Modifier.height(8.dp)); Text("${p.minutes} min. " + p.exercises.joinToString { it.label }, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold) } }
    } }

@Composable private fun MaxTile(s: Snapshot, e: Exercise, m: Modifier, train: (WorkoutPlan) -> Unit) = Box(m.heightIn(min = 170.dp).background(Color(0xFF111111)).clickable(onClickLabel = "Test ${e.label}", role = Role.Button) { train(Planner.maxTest(e)) }) {
    Photo(e.photo, Modifier.matchParentSize(), align = BiasAlignment(0f, -.45f)); Box(Modifier.matchParentSize().shade(.1f, .9f))
    CompositionLocalProvider(LocalContentColor provides Color.White) { Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) { Num(e.amount(s.maxOf(e).toInt()), 58.sp); Text(e.label, fontWeight = FontWeight.SemiBold) } }
}

@Composable private fun RoutineEditor(r: Routine, close: () -> Unit, save: (Routine) -> Unit) {
    androidx.activity.compose.BackHandler(onBack = close)
    var name by remember { mutableStateOf(r.name) }
    val sets = remember { r.plan().sets.toMutableStateList() }
    val vm = LocalMain.current
    BarIcons(false)
    LazyColumn(Modifier.fillMaxSize().background(C.bg).statusBarsPadding().imePadding(), contentPadding = WindowInsets.navigationBars.add(WindowInsets(20.dp, 12.dp, 20.dp, BarSpace + 24.dp)).asPaddingValues(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Row(verticalAlignment = Alignment.CenterVertically) { RoundIcon(Icons.Rounded.Close, "Close", onClick = close); Spacer(Modifier.width(12.dp)); Title(if (r.id == 0L) "New routine" else "Edit routine") } }
        item { OutlinedTextField(name, { name = it.take(30) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true, shape = Edge) }
        itemsIndexed(sets) { i, st -> Card(pad = 14.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) { ExerciseBadge(st.exercise, 38.dp); Spacer(Modifier.width(10.dp)); Text(st.exercise.label, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                if (i > 0) RoundIcon(Icons.Rounded.KeyboardArrowUp, "Move up") { val a = sets[i]; sets[i] = sets[i - 1]; sets[i - 1] = a }
                if (sets.size > 1) { Spacer(Modifier.width(6.dp)); RoundIcon(Icons.Rounded.Delete, "Remove") { sets.removeAt(i) } } }
            Spacer(Modifier.height(10.dp)); Row(verticalAlignment = Alignment.CenterVertically) { Dim(if (st.exercise.timed) "Hold" else "Reps", Modifier.weight(1f)); Stepper(st.target, { sets[i] = st.copy(target = it) }, "target", 1..600, if (st.exercise.timed) 5 else 1, st.exercise::amount) }
            Row(verticalAlignment = Alignment.CenterVertically) { Dim("Rest after", Modifier.weight(1f)); Stepper(st.restSec, { sets[i] = st.copy(restSec = it) }, "rest", 0..300, 5, ::formatSeconds) }
        } }
        item { Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { Exercise.entries.forEach { e -> SoftButton("+ ${e.label}") { if (sets.size < 40) sets += SetSpec(e, if (e.timed) 30 else 10, 45) } } } }
        item { BigButton("Save", enabled = name.isNotBlank()) { save(r.copy(name = name.trim(), sets = Routine.encode(sets))) } }
        if (r.id != 0L) item { TextButton({ vm.deleteRoutine(r.id); close() }, Modifier.fillMaxWidth()) { Text("Delete routine", color = MaterialTheme.colorScheme.error) } }
    }
}
val LocalMain = staticCompositionLocalOf<MainViewModel> { error("no vm") }
