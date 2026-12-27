package app.forge.ui

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import app.forge.MainViewModel
import app.forge.R
import androidx.compose.ui.graphics.Color
import app.forge.data.*
import forge.engine.*
import java.text.DateFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.*

@Composable fun MeTab(s: Snapshot, vm: MainViewModel, train: (WorkoutPlan) -> Unit) {
    val p = s.player
    var confirm by remember { mutableStateOf<Uri?>(null) }
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(vm::setBackupFolder) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { it?.let(vm::exportTo) }
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { it?.let(vm::csvTo) }
    val moves = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { it?.let(vm::movesCsvTo) }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { confirm = it }
    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> vm.edit { it.copy(reminderOn = ok) }; if (!ok) vm.say("Allow notifications in your phone settings to get reminders") }
    PhotoPage(Footage.BAG, 340.dp, header = { Huge(p.name.ifBlank { "Me" }, max = 140.dp); Text("Level ${s.level.number}, ${s.rank.name.lowercase()} rank", fontSize = 16.sp, color = OnPhotoDim) }) {
        block(top = 22.dp) { Card(onClick = vm::openAbout) { Row(verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Head("About you"); Dim(if (p.aboutDone) s.profile.summary else "Goal, body and injuries. Not filled in yet.") }; Icon(Icons.Rounded.Edit, "Change") } } }
        block(top = 8.dp) { LogCard(s, vm) }
        block { Section("Training") {
            Label("Minutes a day"); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf(7, 14, 21).forEach { m -> Choice("$m", p.minutes == m, Modifier.weight(1f)) { vm.edit { it.copy(minutes = m) } } } }
            Label("Push-up style"); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PushupStyle.entries.forEach { t -> Choice(t.label, p.style == t, Modifier.weight(1f)) { vm.edit { it.copy(pushupStyle = t.name) } } } }
            Label("Recovery days (up to ${Streaks.MAX_RECOVERY_DAYS})"); RecoveryPicker(p.recovery) { set -> vm.edit { it.copy(recoveryDays = set.map(DayOfWeek::getValue).sorted().joinToString(",")) } }
            Dim("Your streak is always safe on these days.", Modifier.padding(top = 8.dp), size = 13.sp)
        } }
        block { Section("Teach it your movement") { Dim("Do 5 good reps, and counting adapts to your body."); Spacer(Modifier.height(12.dp))
            Exercise.entries.filter { it.camera && !it.timed }.forEach { e -> val learned = s.states[e]?.calDeep != null
                Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { ExerciseBadge(e, 56.dp); Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Text(e.label, fontWeight = FontWeight.SemiBold); Dim(if (learned) "Learned" else "Standard settings", size = 13.sp) }; if (learned) TextButton({ vm.resetCalibration(e) }) { Text("Reset") }; SoftButton(if (learned) "Redo" else "Teach") { train(WorkoutPlan("Calibration", "", listOf(SetSpec(e, 5, 0)), "calibrate")) } } } } }
        block { Section("Steps and maps") {
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) { Text("Daily step goal", Modifier.weight(1f)); Stepper(p.stepGoal, { v -> vm.edit { it.copy(stepGoal = v) } }, "steps", 1000..40000, 500, ::thousands) }
            Toggle("Count steps all day", p.stepsOn && vm.stepsAllowed()) { v -> if (v && !vm.stepsAllowed()) vm.tab.value = 1 else vm.setSteps(v) }
            if (p.stepsOn) { val smart by vm.stepFilter.collectAsState(); val phone by vm.phoneSays.collectAsState(); Toggle("Ignore a phone that is only moved", smart, vm::setStepFilter)
                Dim("Forge counted ${thousands(s.move.steps)} today" + (if (phone > s.move.steps) ", the phone itself says ${thousands(phone.toInt())}" else "") + ". If real steps are missing, switch this off and every step the phone reports counts.", size = 13.sp) }
            Toggle("Street maps", p.maps) { v -> vm.edit { it.copy(maps = v) } }; Dim("Maps are the only thing that uses the internet. The map service sees which area is loaded, never your route or who you are. Switched off, routes are drawn without streets.", size = 13.sp) } }
        block { Section("Look") { Toggle("Dark theme", p.dark) { v -> vm.edit { it.copy(dark = v) } }; Dim("Colour. Find more on reward cards.", size = 15.sp); Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(5.dp)) { Accent.entries.forEach { a -> val have = a in s.accents; val on = p.accentColor == a
                Box(Modifier.weight(1f).height(56.dp).background(if (have) accentOf(a) else C.raised).then(if (on) Modifier.border(3.dp, C.text).padding(3.dp).border(2.dp, C.bg) else Modifier).clickable(enabled = have, role = Role.RadioButton) { vm.edit { it.copy(accent = a.name) } }.semantics { contentDescription = "${a.label}${if (have) "" else ", locked"}"; selected = on }, Alignment.Center) { if (!have) Icon(Icons.Rounded.Lock, null, Modifier.size(16.dp), tint = C.dim) } } } } }
        block { Section("During workouts") { Toggle("Voice coach", p.voice) { v -> vm.edit { it.copy(voice = v) } }
            val who by vm.coach.collectAsState(); if (p.voice) Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Coaches.entries.forEach { c -> Choice(c.label, who == c, Modifier.weight(1f)) { vm.pickCoach(c) } } }
            Toggle("Sounds", p.sound) { v -> vm.edit { it.copy(sound = v) } }; Toggle("Vibration", p.haptics) { v -> vm.edit { it.copy(haptics = v) } } } }
        block { Section("Reminders") { Toggle("Remind me", p.reminderOn) { v -> if (v && Build.VERSION.SDK_INT >= 33) notify.launch(Manifest.permission.POST_NOTIFICATIONS) else vm.edit { it.copy(reminderOn = v) } }
            if (p.reminderOn) { Row(verticalAlignment = Alignment.CenterVertically) { Text("Workout time", Modifier.weight(1f)); Stepper(p.reminderHour * 60 + p.reminderMinute, { t -> vm.edit { it.copy(reminderHour = t / 60, reminderMinute = t % 60) } }, "time", 0..1425, 15) { "%02d:%02d".format(it / 60, it % 60) } }; Spacer(Modifier.height(10.dp))
                val push by vm.push.collectAsState(); Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Push.entries.forEach { x -> Pick(x.label, x.detail, push == x) { vm.setPush(x) } } }
                Dim("You get: " + push.times(java.time.LocalTime.of(p.reminderHour, p.reminderMinute)).values.joinToString(", ") { "%02d:%02d".format(it.hour, it.minute) } + ". Only when something is still open. A finished day stays quiet.", Modifier.padding(top = 10.dp), size = 14.sp) } } }
        block { Section("Your data") { Dim("Everything stays on this phone. Backups include your routes, and protect it all if the phone is lost or the app is removed.")
            Spacer(Modifier.height(12.dp))
            Dim(if (p.backupFolder == null) "Automatic backup is off" else if (p.lastBackupAt == 0L) "Automatic backup is on" else "Last backup: ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(p.lastBackupAt))}", size = 15.sp)
            Spacer(Modifier.height(10.dp)); SoftButton(if (p.backupFolder == null) "Choose a backup folder" else "Change backup folder", Modifier.fillMaxWidth(), Icons.Rounded.Folder) { folder.launch(null) }
            Spacer(Modifier.height(8.dp)); SoftButton("Save a backup file", Modifier.fillMaxWidth(), Icons.Rounded.Save) { save.launch("forge-backup-${s.today}.json") }
            Spacer(Modifier.height(8.dp)); SoftButton("Restore from a backup", Modifier.fillMaxWidth(), Icons.Rounded.Restore) { open.launch(arrayOf("application/json", "application/octet-stream", "text/*")) }
            Spacer(Modifier.height(8.dp)); SoftButton("Export for a spreadsheet", Modifier.fillMaxWidth(), Icons.Rounded.TableChart) { csv.launch("forge-history-${s.today}.csv") }
            Spacer(Modifier.height(8.dp)); SoftButton("Export walks and runs", Modifier.fillMaxWidth(), Icons.Rounded.Route) { moves.launch("forge-moves-${s.today}.csv") } } }
        block { Section("Credits") { Dim("Maps: OpenFreeMap, © OpenMapTiles, data from OpenStreetMap contributors. Photos from StockSnap, free to use under CC0. Videos from Mixkit under its free licence. Glute bridge: Marianne Gilbak on Wikimedia Commons, CC BY-SA 4.0, cropped and recoloured. The coach is a computer voice, recorded with Qwen3-TTS, Apache 2.0. Animated flame and trophy: Google Noto Emoji, CC BY 4.0. Typefaces: Barlow and Barlow Condensed, Open Font License.") } }
        block(top = 24.dp) { Dim("Stop if something hurts. If you have an injury or a health condition, check with a doctor first.") }
    }
    confirm?.let { u -> AlertDialog({ confirm = null }, title = { Text("Restore this backup?") }, text = { Text("It replaces everything currently in the app.") }, confirmButton = { TextButton({ vm.restore(u); confirm = null }) { Text("Restore") } }, dismissButton = { TextButton({ confirm = null }) { Text("Cancel") } }) }
}

@Composable private fun Label(t: String) = Dim(t, Modifier.padding(top = 16.dp, bottom = 8.dp))
@Composable private fun Toggle(label: String, on: Boolean, set: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 54.dp).toggleable(on, role = Role.Switch, onValueChange = set), verticalAlignment = Alignment.CenterVertically) { Text(label, Modifier.weight(1f)); Switch(on, null) }

@Composable private fun RecoveryPicker(days: Set<DayOfWeek>, change: (Set<DayOfWeek>) -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) { DayOfWeek.entries.forEach { d -> val on = d in days
    Box(Modifier.weight(1f).height(48.dp).clip(Slant).background(if (on) C.text else C.raised).clickable(enabled = on || days.size < Streaks.MAX_RECOVERY_DAYS, role = Role.Checkbox) { change(if (on) days - d else days + d) }.semantics { selected = on; contentDescription = d.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault()) }, Alignment.Center) { Text(d.getDisplayName(java.time.format.TextStyle.NARROW, Locale.getDefault()), color = if (on) C.bg else C.text, fontWeight = FontWeight.Bold) } } }

@Composable private fun LogCard(s: Snapshot, vm: MainViewModel) {
    val old = s.logs[s.today.toString()]
    var weight by remember(s.today) { mutableStateOf(old?.weight?.toString() ?: "") }; var sleep by remember(s.today) { mutableStateOf(old?.sleep?.toString() ?: "") }; var note by remember(s.today) { mutableStateOf(old?.note ?: "") }
    var open by remember { mutableStateOf(false) }
    fun num(t: String, r: ClosedFloatingPointRange<Double>) = t.replace(',', '.').toDoubleOrNull()?.takeIf { it in r }
    val bad = (weight.isNotBlank() && num(weight, 20.0..400.0) == null) || (sleep.isNotBlank() && num(sleep, 0.0..24.0) == null)
    Card { Row(Modifier.clickable { open = !open }, verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f)) { Head("Today's notes"); Dim(if (old == null) "Weight, sleep and thoughts. Optional." else listOfNotNull(old.weight?.let { "$it kg" }, old.sleep?.let { "$it h sleep" }, old.note.ifBlank { null }).joinToString(", ").ifBlank { "Empty" }) }; Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (open) "Close" else "Open", tint = C.dim) }
        AnimatedVisibility(open) { Column(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) { val shape = Edge; val keys = KeyboardOptions(keyboardType = KeyboardType.Decimal)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { OutlinedTextField(weight, { weight = it.take(6) }, Modifier.weight(1f), label = { Text("Weight, kg") }, singleLine = true, keyboardOptions = keys, shape = shape); OutlinedTextField(sleep, { sleep = it.take(5) }, Modifier.weight(1f), label = { Text("Sleep, hours") }, singleLine = true, keyboardOptions = keys, shape = shape) }
            OutlinedTextField(note, { note = it.take(500) }, Modifier.fillMaxWidth(), label = { Text("Note") }, shape = shape); if (bad) Text("Please check the numbers", color = MaterialTheme.colorScheme.error, fontSize = 14.sp)
            BigButton("Save", enabled = !bad) { vm.saveLog(DayLog(s.today.toString(), num(weight, 20.0..400.0), num(sleep, 0.0..24.0), null, note.trim())); open = false } } } }
}

// ---- first launch -----------------------------------------------------------------------------

@Composable fun Welcome(vm: MainViewModel) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    var name by rememberSaveable { mutableStateOf("") }; var minutes by rememberSaveable { mutableIntStateOf(14) }; var know by rememberSaveable { mutableStateOf(false) }
    val about = rememberSaveable(saver = AboutState.Saver) { AboutState(Profile()) }
    // What you type wins; the rest follows from what you said about yourself.
    val typed = remember { mutableStateMapOf<Exercise, Int>() }
    val start = about.profile.startMaxes()
    fun maxOf(e: Exercise) = typed[e] ?: start.getValue(e).toInt()
    var rest by remember { mutableStateOf(setOf(DayOfWeek.THURSDAY, DayOfWeek.SUNDAY)) }; var style by remember { mutableStateOf(PushupStyle.FULL) }
    androidx.activity.compose.BackHandler(step > 0) { step-- }
    val shots = listOf(R.drawable.ph_ropes, R.drawable.ph_torso, R.drawable.ph_back, R.drawable.ph_plank, R.drawable.ph_kick, R.drawable.ph_plate, R.drawable.ph_ring, R.drawable.ph_side)
    val ask = listOf("Forge", "What do you want?", "Your body", "Make it yours", "How much time?", "Where are you now?", "Recovery days", "Set up your phone")
    BarIcons(true, step == 0)
    val next = @Composable { BigButton(if (step == 0) "Let's go" else if (step == 7) "Light the fire" else "Next", enabled = step != 2 || about.numbersOk) { if (step < 7) step++ else vm.finishWelcome(name.trim(), minutes, about.profile, Exercise.entries.associateWith(::maxOf), rest, style) } }
    AnimatedContent(step, Modifier.fillMaxSize().floor(), transitionSpec = { (fadeIn() + slideInHorizontally { if (targetState > initialState) it / 3 else -it / 3 }) togetherWith fadeOut() }, label = "step") { n ->
        if (n == 0) CompositionLocalProvider(LocalContentColor provides Color.White) { Box(Modifier.fillMaxSize().background(Color(0xFF111111))) { Clip(Footage.ROPES, Modifier.fillMaxSize()); Box(Modifier.fillMaxSize().shade(.3f, .96f))
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState(), reverseScrolling = true).padding(20.dp), Arrangement.Bottom) {
                Huge("Forge", max = 230.dp); Text("Your phone counts every rep. You show up.", fontSize = 19.sp, lineHeight = 26.sp); Spacer(Modifier.height(20.dp))
                OutlinedTextField(name, { name = it.take(20) }, Modifier.fillMaxWidth(), label = { Text("Your name (optional)") }, singleLine = true, shape = Edge, colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White, focusedLabelColor = Color.White, unfocusedLabelColor = Color.White, focusedBorderColor = Color.White, unfocusedBorderColor = Color.White.copy(alpha = .6f), cursorColor = Color.White))
                Spacer(Modifier.height(14.dp)); next() } } }
        else Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Box(Modifier.fillMaxWidth().height(if (n == 7) 290.dp else 250.dp).background(Color(0xFF111111))) { Photo(shots[n], Modifier.fillMaxSize(), n != 7, if (n == 3) BiasAlignment(0f, -.7f) else Alignment.Center); Box(Modifier.fillMaxSize().shade(.55f, .9f))
                    Row(Modifier.statusBarsPadding().padding(20.dp, 12.dp).fillMaxWidth(), Arrangement.spacedBy(4.dp)) { for (i in 1..7) Box(Modifier.weight(1f).height(4.dp).background(if (i <= n) Color.White else Color.White.copy(alpha = .3f))) }
                    if (n != 7) Huge(ask[n], Modifier.align(Alignment.BottomStart).padding(20.dp), 58.dp, Color.White) }
                Column(Modifier.padding(20.dp, 18.dp), Arrangement.spacedBy(12.dp)) { when (n) {
                1 -> { GoalPart(about) }
                2 -> { Dim(WHY_BODY, size = 16.sp); BodyPart(about) }
                3 -> { CarePart(about) }
                4 -> { Dim("Start smaller than you think. Consistency beats intensity.", size = 16.sp); listOf(7 to "Easy to keep up", 14 to "A solid daily habit", 21 to "Serious progress").forEach { (m, t) -> Pick("$m minutes", t, minutes == m) { minutes = m } } }
                5 -> { Dim("No wrong answer. Your plan adjusts after every workout.", size = 16.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Choice("Start me off", !know, Modifier.weight(1f)) { know = false; typed.clear() }; Choice("I know my maxes", know, Modifier.weight(1f)) { know = true } }
                    if (!know) Dim("Based on your answers, you start from about ${about.profile.allowed.take(3).joinToString { "${it.amount(maxOf(it))} ${it.label.lowercase()}" }} as your best.")
                    if (know) Card { about.profile.allowed.forEach { e -> Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) { ExerciseBadge(e, 48.dp); Spacer(Modifier.width(10.dp)); Text(e.label, Modifier.weight(1f), fontWeight = FontWeight.SemiBold); Stepper(maxOf(e), { typed[e] = it }, e.label, 1..600, if (e.timed) 5 else 1, e::amount) } } }
                    if (Exercise.PUSHUP in about.profile.allowed) { Dim("Push-ups", Modifier.padding(top = 6.dp)); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PushupStyle.entries.forEach { t -> Choice(t.label, style == t, Modifier.weight(1f)) { style = t } } } } }
                6 -> { Dim("Muscles grow while you rest. Your streak is safe on these days, so rest never feels like losing.", size = 16.sp); RecoveryPicker(rest) { rest = it }; Spacer(Modifier.height(8.dp)); Note(Icons.Rounded.Shield, "You also start with one shield. It covers a missed day by itself."); Note(Icons.Rounded.Bolt, "No energy? A 2-minute Spark keeps your streak too.") }
                else -> { Huge(ask[7], max = 64.dp); Dim("The photo above is what your phone should see.", size = 16.sp); Guide("1", "Lean your phone upright on the floor against a wall or a bottle."); Guide("2", "Step 2 to 3 metres away and stand side-on."); Guide("3", "Hold the start position until you hear \"Go\". Then just train."); Dim("The camera picture is never saved and never leaves your phone.") }
                } }
            }
            Box(Modifier.padding(20.dp, 10.dp, 20.dp, 14.dp)) { next() }
        }
    }
}

@Composable private fun Guide(n: String, t: String) = Row(verticalAlignment = Alignment.CenterVertically) { Num(n, 48.sp, Modifier.width(26.dp), C.mark); Spacer(Modifier.width(14.dp)); Text(t, fontSize = 17.sp, lineHeight = 23.sp) }

