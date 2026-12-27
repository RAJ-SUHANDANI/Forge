package app.forge.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import app.forge.data.Rewards
import app.forge.data.Snapshot
import app.forge.workout.*
import forge.engine.*
import kotlinx.coroutines.delay

@Composable private fun Page(film: Footage?, photo: Int, button: String, onClick: () -> Unit, enabled: Boolean = true, header: @Composable ColumnScope.() -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BarIcons(true)
    Column(Modifier.fillMaxSize().floor().navigationBarsPadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            CompositionLocalProvider(LocalContentColor provides Color.White) { Box(Modifier.fillMaxWidth().background(Color(0xFF111111))) { if (film != null) Clip(film, Modifier.matchParentSize()) else Photo(photo, Modifier.matchParentSize(), true); Box(Modifier.matchParentSize().shade())
                Column(Modifier.fillMaxWidth().heightIn(min = 340.dp).statusBarsPadding().padding(20.dp), Arrangement.Bottom, content = header) } }
            Column(Modifier.padding(20.dp, 24.dp), Arrangement.spacedBy(26.dp), content = content)
        }
        Box(Modifier.padding(20.dp, 10.dp, 20.dp, 14.dp)) { BigButton(button, enabled = enabled, onClick = onClick) }
    }
}

@Composable fun SummaryScreen(vm: WorkoutViewModel, s: Session) {
    var asking by remember { mutableStateOf(false) }
    BackHandler { asking = true }
    Page(Footage.DEADLIFT, 0, "Claim your rewards", vm::claim, !s.busy && s.results.any { it.done > 0 }, { Huge("Work done", max = 150.dp) }) {
        Section("Your sets") { Dim("Fix a number if the count was off."); s.results.forEachIndexed { i, r ->
            if (i > 0) Rule()
            Row(Modifier.padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                ExerciseBadge(r.ex, 56.dp); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(r.ex.label, fontWeight = FontWeight.SemiBold)
                    Dim(listOfNotNull(if (r.target > 0) "goal ${r.ex.amount(r.target)}" else null, if (r.perfect > 0) "${r.perfect} perfect" else null, if (r.partials > 0) "${r.partials} half" else null).joinToString(", "), size = 13.sp)
                }
                Stepper(r.done, { vm.correct(r, it - r.done) }, r.ex.label, 0..9999, if (r.ex.timed) 5 else 1, r.ex::amount)
            }
        } }
        Section("How did it feel?") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Feel.entries.forEach { f -> Choice(f.label, s.feel == f, Modifier.weight(1f)) { vm.setFeel(f) } } }
            Spacer(Modifier.height(8.dp)); Dim("This tunes your next workouts.")
        }
    }
    if (asking) AlertDialog({ asking = false }, title = { Text("Throw this workout away?") }, text = { Text("Your reps won't be saved.") },
        confirmButton = { TextButton({ asking = false }) { Text("Keep it") } }, dismissButton = { TextButton({ asking = false; vm.discard() }) { Text("Throw away") } })
}

/** Rewards arrive one after another, so each one gets its moment. */
@Composable fun RewardsScreen(r: Rewards, onDone: () -> Unit) {
    BackHandler(onBack = onDone)
    var step by remember { mutableIntStateOf(0) }
    val calm = calmMotion()
    val big = r.levelAfter.number > r.levelBefore.number || r.newBests.isNotEmpty() || r.records.isNotEmpty() || r.streakAfter in Streaks.milestones
    LaunchedEffect(Unit) { if (calm) step = 20 else while (step < 20) { delay(480); step++ } }
    Box {
        Page(when (r.move?.move) { null -> Footage.JUMP; forge.engine.Move.RUN -> Footage.RUN; else -> null }, r.move?.move?.photo ?: 0, if (r.chest) "Get your card" else "Finish", onDone, header = { CountUp(r.xp) { Num("+$it", 170.sp) }; Text(if (r.firstToday) "XP earned. You showed up today." else "XP earned. Extra work, extra XP.", fontSize = 19.sp) }) {
            var n = 1
            r.move?.let { m -> Show(step >= n++) { RouteReveal(m) } }
            Show(step >= n++) { LevelCard(r) }
            r.records.forEach { b -> Show(step >= n++) { Best(b.title, "Up from ${b.before}", b.value) } }
            if (r.firstToday) Show(step >= n++) { StreakCard(r) }
            r.newBests.forEach { b -> Show(step >= n++) { Best("New personal best", "${b.exercise.label}, up from ${b.exercise.amount(b.before)}", b.exercise.amount(b.now)) } }
            if (r.rankAfter.index > r.rankBefore.index) Show(step >= n++) { Best("New strength rank", r.rankAfter.line, r.rankAfter.name) }
            if (r.medal > 0) Show(step >= n++) { Section("Weekly challenge", side = "${Challenges.medalNames[r.medal]} medal") { Bar(r.medal / 3f, color = medalColor(r.medal), height = 12.dp) } }
            if (r.quests.isNotEmpty()) Show(step >= n++) { Section(if (r.allQuests) "All quests complete" else "Quests complete") { r.quests.forEachIndexed { i, q -> if (i > 0) Rule(); Row(Modifier.padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Rounded.Check, null, tint = C.mark); Spacer(Modifier.width(12.dp)); Text(q.title, Modifier.weight(1f), fontSize = 17.sp); Num("+${q.xp}", 24.sp) } } } }
            if (r.achievements.isNotEmpty()) Show(step >= n++) { Section("Achievements") { r.achievements.forEachIndexed { i, a -> if (i > 0) Rule(); Row(Modifier.padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) { PlateBadge(plateColor(i), true); Spacer(Modifier.width(14.dp)); Column(Modifier.weight(1f)) { Text(a.title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold); Dim(a.detail) }; Num("+${a.xp}", 24.sp) } } } }
            Show(step >= n) { Section("Where your XP came from") { r.lines.forEach { Row(Modifier.padding(vertical = 5.dp)) { Dim(it.label, Modifier.weight(1f), size = 16.sp); Text("+${it.amount}", fontWeight = FontWeight.SemiBold) } } } }
        }
        if (big) Confetti("rewards${r.xp}")
    }
}

@Composable private fun Show(visible: Boolean, content: @Composable () -> Unit) =
    AnimatedVisibility(visible, enter = fadeIn(tween(350)) + slideInVertically(spring(dampingRatio = .65f, stiffness = 300f)) { it / 3 } + expandVertically()) { content() }

/** The loudest moment on the page, so it gets the solid colour. */
@Composable private fun Best(title: String, detail: String, big: String) = Card(color = C.accent) { CompositionLocalProvider(LocalContentColor provides C.onAccent) {
    Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Head(title); Huge(big, max = 72.dp); Text(detail, fontSize = 15.sp) }; Anim(app.forge.R.raw.trophy, 96.dp, loop = false) } } }

@Composable private fun LevelCard(r: Rewards) {
    val up = r.levelAfter.number > r.levelBefore.number
    var filled by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(200); filled = true }
    Section(if (up) "Level up! You're level ${r.levelAfter.number}" else "Level ${r.levelAfter.number}") {
        Bar(if (filled) r.levelAfter.fraction else if (up) 0f else r.levelBefore.fraction, height = 14.dp)
        Spacer(Modifier.height(8.dp)); Dim("${r.levelAfter.need - r.levelAfter.into} XP to level ${r.levelAfter.number + 1}")
    }
}

@Composable private fun StreakCard(r: Rewards) = Row(verticalAlignment = Alignment.CenterVertically) {
    FlameIcon(92.dp); Spacer(Modifier.width(10.dp)); CountUp(r.streakAfter, 700) { Num("$it", 84.sp) }; Spacer(Modifier.width(14.dp))
    Column(Modifier.weight(1f)) {
        Head(if (r.streakAfter == 1) "Your fire is lit" else "day streak")
        val left = Streaks.nextMilestone(r.streakAfter) - r.streakAfter
        Dim(if (r.streakAfter in Streaks.milestones) "Milestone reached. Take a moment to enjoy it." else "$left more ${if (left == 1) "workout" else "workouts"} to reach ${r.streakAfter + left}")
        if (r.shieldEarned) Text("You earned a streak shield", color = C.mark, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable fun medalColor(m: Int) = if (C.dark) listOf(C.dim, Color(0xFFE0995E), Color(0xFFC9D2DE), Color(0xFFFFD35C))[m] else listOf(C.dim, Color(0xFF96540F), Color(0xFF56616F), Color(0xFF8A6100))[m]

/** Everything is done: the biggest moment of the day. */
@Composable fun FullDayScreen(s: Snapshot, day: java.time.LocalDate, onShow: () -> Unit, onOpen: () -> Unit, onLater: () -> Unit) {
    BackHandler(onBack = onLater); BarIcons(true, true); LaunchedEffect(day) { onShow() }
    val number = s.fullDays.count { it <= day }; val run = FullDay.run(s.fullDays, day)
    CompositionLocalProvider(LocalContentColor provides Color.White) { Box(Modifier.fillMaxSize().background(Color(0xFF111111))) {
        Clip(Footage.LIFT, Modifier.fillMaxSize()); Box(Modifier.fillMaxSize().shade(.35f, .95f))
        Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState(), reverseScrolling = true).padding(20.dp), Arrangement.Bottom) {
            Anim(app.forge.R.raw.trophy, 150.dp, loop = false); Spacer(Modifier.height(6.dp))
            Text(if (day == s.today) "You did everything today" else "You did everything on ${day.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault())}", fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            Huge("Day complete", max = 170.dp); Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) { listOf("+${FullDay.XP}" to "XP", "$number" to if (number == 1) "full day" else "full days", "$run" to "in a row").forEach { (n, l) -> Column { Num(n, 52.sp); Text(l, fontSize = 15.sp, color = OnPhotoDim) } } }
            Spacer(Modifier.height(22.dp)); BigButton("Open your prize", icon = Icons.Rounded.CardGiftcard, shine = true, onClick = onOpen)
            Spacer(Modifier.height(10.dp)); SoftButton("Later", Modifier.fillMaxWidth(), color = Color.White, onClick = onLater)
        }
        Confetti("full$day")
    } }
}

/** The daily reward: a real card that turns over in your hand. */
@Composable fun ChestScreen(reward: Reward?, busy: Boolean, onOpen: () -> Unit, onDone: () -> Unit, grand: Boolean = false) {
    BackHandler { if (reward != null) onDone() else onOpen() }
    BarIcons(true, true)
    val calm = calmMotion(); val color = reward?.rarity?.color ?: Color.White
    val sway = if (reward == null && !calm) rememberInfiniteTransition(label = "card").animateFloat(-9f, 9f, infiniteRepeatable(tween(2200, easing = EaseInOutSine), RepeatMode.Reverse), label = "card").value else 0f
    val turn = remember { Animatable(if (reward == null) 0f else 180f) }
    LaunchedEffect(reward != null) { if (reward != null && turn.value < 180f) if (calm) turn.snapTo(180f) else turn.animateTo(180f, spring(dampingRatio = .62f, stiffness = 70f)) }
    val open = turn.value > 90f
    CompositionLocalProvider(LocalContentColor provides Color.White) { Box(Modifier.fillMaxSize().background(Color(0xFF111111))) {
        Photo(app.forge.R.drawable.ph_ring, Modifier.fillMaxSize(), true); Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .72f)))
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Huge(if (open && reward != null) reward.rarity.label else if (grand) "Your prize" else "Today's card", max = 76.dp, color = color); Text(if (open) "It's already yours." else if (grand) "For finishing the whole day." else "You earned this by showing up.", Modifier.fillMaxWidth(), fontSize = 17.sp, color = OnPhotoDim)
            Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 22.dp), Alignment.Center) {
                Box(Modifier.aspectRatio(.7f, true).graphicsLayer { rotationY = turn.value + sway; cameraDistance = 14 * density }.clickable(enabled = !busy && reward == null, role = Role.Button, onClickLabel = "Flip card", onClick = onOpen).semantics { contentDescription = if (open) "Reward card" else "Card, face down" }) {
                    if (!open) { Photo(app.forge.R.drawable.ph_bells, Modifier.fillMaxSize()); Box(Modifier.fillMaxSize().shade(.1f, .9f).border(6.dp, Color.White)); Huge("Forge", Modifier.align(Alignment.BottomStart).padding(20.dp), 110.dp) }
                    else if (reward != null) CompositionLocalProvider(LocalContentColor provides Color(0xFF111111)) { Column(Modifier.fillMaxSize().graphicsLayer { rotationY = 180f }.background(color).border(6.dp, Color.White).padding(24.dp)) {
                        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) { when (reward) { is Reward.BonusXp -> Huge("+${reward.amount}", max = 170.dp, align = TextAlign.Center); is Reward.Shield -> Icon(Icons.Rounded.Shield, null, Modifier.size(150.dp)); is Reward.NewAccent -> Box(Modifier.fillMaxSize().padding(bottom = 20.dp).background(accentOf(reward.accent))) } }
                        Huge(when (reward) { is Reward.BonusXp -> "Bonus XP"; is Reward.Shield -> "Streak shield"; is Reward.NewAccent -> "${reward.accent.label} colour" }, max = 52.dp); Spacer(Modifier.height(8.dp))
                        Text(when (reward) { is Reward.BonusXp -> "Straight into your level."; is Reward.Shield -> "Covers one missed day, all by itself."; is Reward.NewAccent -> "Switch to it any time in Me." }, fontSize = 16.sp)
                    } }
                }
            }
            BigButton(if (reward == null) "Flip it" else "See you tomorrow", color = if (reward == null) C.accent else Color.White, on = if (reward == null) C.onAccent else Color(0xFF111111), enabled = !busy) { if (reward == null) onOpen() else onDone() }
        }
        if (open && reward != null && reward.rarity >= Rarity.RARE) Confetti("card")
    } }
}

@Composable fun CalibratedScreen(e: Exercise, onDone: () -> Unit) {
    BackHandler(onBack = onDone)
    Page(e.mood, 0, "Done", onDone, header = { Huge("Learned", max = 110.dp) }) { Head("I know your ${e.label.lowercase()} now"); Dim("Counting now fits your body. You can redo this any time in Me.", size = 16.sp) }
}
