package app.forge

import android.app.Application
import android.net.Uri
import android.os.Bundle
import androidx.activity.*
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.lifecycle.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.forge.data.*
import app.forge.system.CoachVoice
import app.forge.system.Feedback
import app.forge.system.Reminders
import app.forge.ui.*
import app.forge.workout.*
import forge.engine.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.DayOfWeek

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val forge = app as ForgeApp
    private val repo = forge.repo
    val snapshot = repo.snapshot.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    data class ChestUi(val reward: Reward? = null, val busy: Boolean = false, val prize: java.time.LocalDate? = null)
    val chest = MutableStateFlow<ChestUi?>(null)

    fun say(m: String) { messages.tryEmit(m) }
    /** Not while a workout is open, or it would be mistaken for an interrupted one. */
    fun refresh() = viewModelScope.launch { runCatching { repo.openDay(appStarted = forge.startedAt); checkReminder(); forge.steps.run(forge.db.dao().player()?.stepsOn == true) }.onFailure { say("Could not open today's plan. Please restart the app.") } }
    /** The switch must never say "on" when Android would block the notification, for example after restoring on a new phone. */
    private suspend fun checkReminder() {
        val allowed = Reminders.allowed(forge)
        val p = forge.db.dao().player() ?: return
        if (p.reminderOn && !allowed) { repo.editPlayer { it.copy(reminderOn = false) }; Reminders.schedule(forge, p.copy(reminderOn = false)) }
        // Reminders start switched on, once. After that your choice stays.
        else if (p.onboarded && allowed && !asked.getBoolean("reminders", false)) { asked.edit().putBoolean("reminders", true).apply(); repo.editPlayer { it.copy(reminderOn = true) }; Reminders.schedule(forge, p.copy(reminderOn = true)) }
        else Reminders.schedule(forge, p)
    }
    val push = MutableStateFlow(Reminders.push(app))
    fun setPush(p: Push) { Reminders.setPush(forge, p); push.value = p; edit { it } }
    val stepFilter = MutableStateFlow(forge.steps.filter)
    fun setStepFilter(on: Boolean) { forge.steps.filter = on; stepFilter.value = on }
    val phoneSays get() = forge.steps.phoneSays
    /** What a tapped reminder asked for. */
    val go = MutableStateFlow<Go?>(null)
    /** The full day whose celebration was closed without opening the prize. */
    val prizeLater = MutableStateFlow<java.time.LocalDate?>(null)
    fun openPrize(d: java.time.LocalDate) { chest.value = ChestUi(prize = d) }
    fun cheer() { val p = snapshot.value?.player ?: return; if (p.voice) preview.say(listOf("full_day")); val f = Feedback(forge, false, p.sound, p.haptics); f.reveal(3); f.close() }
    fun edit(f: (Player) -> Player) = viewModelScope.launch { repo.editPlayer(f); forge.db.dao().player()?.let { Reminders.schedule(forge, it) } }
    fun finishWelcome(name: String, minutes: Int, who: Profile, max: Map<Exercise, Int>, rest: Set<DayOfWeek>, style: PushupStyle) = viewModelScope.launch {
        repo.saveProfile(who); repo.setMaxes(max)
        repo.editPlayer { it.copy(onboarded = true, name = name, minutes = minutes, recoveryDays = rest.map(DayOfWeek::getValue).sorted().joinToString(","), pushupStyle = style.name) }
    }
    val tab = MutableStateFlow(0)

    // Walks and runs
    val live = forge.tracker.live
    val liveHidden = MutableStateFlow(false)
    val setup = MutableStateFlow<Move?>(null)
    val detail = MutableStateFlow<Long?>(null)
    val rewards = MutableStateFlow<Rewards?>(null)
    val routes = java.util.concurrent.ConcurrentHashMap<Long, List<List<Spot>>>()
    suspend fun route(id: Long) = routes[id] ?: repo.route(id).also { routes[id] = it }
    fun setSteps(on: Boolean) = viewModelScope.launch { repo.editPlayer { it.copy(stepsOn = on) }; forge.steps.run(on) }
    fun startMove(m: Move, indoor: Boolean, goal: MoveGoal, target: Int) { val s = snapshot.value ?: return; liveHidden.value = false; forge.tracker.start(m, indoor, goal, target, s, ::say); setup.value = null }
    fun pauseMove() = forge.tracker.pause()
    fun resumeMove() = forge.tracker.resume()
    fun dropMove() = forge.tracker.drop()
    fun finishMove() = viewModelScope.launch { val r = forge.tracker.finish(); if (r == null) say("Too short to save") else { rewards.value = r; forge.scope.launch { forge.backup.auto(); forge.db.dao().player()?.let { Reminders.schedule(forge, it) } } } }
    fun afterMove() { val card = rewards.value?.chest == true; rewards.value = null; if (card) openStoredChest() }
    fun deleteMove(id: Long) = viewModelScope.launch { repo.discardMove(id); routes.remove(id) }
    fun movesCsvTo(u: Uri) = file("Walks and runs exported", "Export failed. Please try another place.") { forge.backup.write(u, forge.backup.movesCsv()) }
    private val previewer = lazy { CoachVoice(getApplication()) }; private val preview by previewer
    override fun onCleared() { if (previewer.isInitialized()) preview.close() }
    val coach = MutableStateFlow(CoachVoice.chosen(app))
    /** Switches the coach and lets you hear the new one straight away. */
    fun pickCoach(c: Coaches) { CoachVoice.choose(getApplication(), c); coach.value = c; preview.say(listOf("hello")) }
    fun stepsAllowed() = forge.steps.allowed()
    /** Test builds run on simulated phones, which have no step sensor. */
    fun hasStepSensor() = forge.steps.hasSensor || forge.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
    private val asked = app.getSharedPreferences("asked", android.content.Context.MODE_PRIVATE)
    /** True once, the first time the app is open and ready, so counting can start without looking for a button. */
    fun firstTimeForSteps() = !asked.getBoolean("steps", false).also { asked.edit().putBoolean("steps", true).apply() }
    val about = MutableStateFlow(false)
    fun openAbout() { about.value = true }
    fun closeAbout() { about.value = false }
    fun saveAbout(who: Profile) = viewModelScope.launch { repo.saveProfile(who); tab.value = 0; about.value = false }
    fun saveRoutine(r: Routine) = viewModelScope.launch { repo.saveRoutine(r) }
    fun deleteRoutine(id: Long) = viewModelScope.launch { repo.deleteRoutine(id) }
    fun saveLog(l: DayLog) = viewModelScope.launch { repo.saveLog(l); say("Saved") }
    fun resetCalibration(e: Exercise) = viewModelScope.launch { repo.saveCalibration(e, null) }

    fun openStoredChest() { chest.value = ChestUi() }
    fun openChest() { val c = chest.value ?: return; if (c.busy || c.reward != null) return; chest.value = c.copy(busy = true); viewModelScope.launch {
        val r = repo.openChest(prize = c.prize); chest.value = r?.let { ChestUi(it, prize = c.prize) }
        snapshot.value?.player?.let { p -> val f = Feedback(forge, false, p.sound, p.haptics); f.reveal((r?.rarity?.ordinal ?: 0) + 1); f.close() } } }
    fun closeChest() { chest.value = null }

    private fun file(ok: String, bad: String, work: suspend () -> Unit) = viewModelScope.launch { runCatching { work() }.onSuccess { say(ok) }.onFailure { say(bad) } }
    fun setBackupFolder(u: Uri) = viewModelScope.launch {
        val ok = runCatching { forge.backup.rememberFolder(u) }.isSuccess
        if (ok) { repo.editPlayer { it.copy(backupFolder = u.toString()) }; say(if (forge.backup.auto()) "Backup is on. First copy saved." else "Could not write to that folder. Please pick another.") } else say("Could not use that folder. Please pick another.")
    }
    fun exportTo(u: Uri) = file("Backup saved", "Backup failed. Please try another place.") { forge.backup.write(u, forge.backup.export()) }
    fun csvTo(u: Uri) = file("History exported", "Export failed. Please try another place.") { forge.backup.write(u, forge.backup.csv()) }
    fun restore(u: Uri) = file("Welcome back. Everything is restored.", "That file is not a working Forge backup. Nothing was changed.") { forge.backup.restore(forge.backup.read(u)); repo.openDay(); checkReminder(); forge.db.dao().player()?.let { Reminders.schedule(forge, it) } }
}

@OptIn(ExperimentalLayoutApi::class)
class MainActivity : ComponentActivity() {
    private val main: MainViewModel by viewModels()
    private val workout: WorkoutViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) asked(intent)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        val none = Color.Transparent.toArgb(); enableEdgeToEdge(SystemBarStyle.dark(none), SystemBarStyle.dark(none))
        setContent {
            val s by main.snapshot.collectAsStateWithLifecycle()
            val session by workout.session.collectAsStateWithLifecycle()
            val chest by main.chest.collectAsStateWithLifecycle()
            val about by main.about.collectAsStateWithLifecycle()
            val live by main.live.collectAsStateWithLifecycle()
            val hidden by main.liveHidden.collectAsStateWithLifecycle()
            val later by main.prizeLater.collectAsStateWithLifecycle()
            val setup by main.setup.collectAsStateWithLifecycle()
            val detail by main.detail.collectAsStateWithLifecycle()
            val earned by main.rewards.collectAsStateWithLifecycle()
            val dark = s?.player?.dark ?: true
            LifecycleResumeEffect(Unit) { val app = application as ForgeApp; app.visible = true; Reminders.clear(app); app.checkDay(); if (workout.session.value == null) main.refresh(); onPauseOrDispose { app.visible = false } }
            ForgeTheme(s?.player?.accentColor ?: Accent.MINT, dark) {
                CompositionLocalProvider(LocalMain provides main) {
                    val snap = s; val w = session; val c = chest; val l = live; val go = setup; val e = earned; val d = detail?.let { id -> s?.moves?.find { it.id == id } }
                    Box(Modifier.fillMaxSize().background(C.bg)) {
                        when {
                            snap == null -> Unit
                            !snap.player.onboarded -> Welcome(main)
                            w != null -> when (w.stage) {
                                Stage.SET, Stage.REST -> WorkoutScreen(workout, w, snap.player.frontCamera) { main.edit { it.copy(frontCamera = !it.frontCamera) } }
                                Stage.SUMMARY -> SummaryScreen(workout, w)
                                Stage.REWARDS -> w.rewards?.let { RewardsScreen(it, workout::afterRewards) }
                                Stage.CHEST -> ChestScreen(w.chest, w.busy, workout::openChest, workout::close)
                                Stage.CALIBRATED -> CalibratedScreen(w.spec.exercise, workout::close)
                            }
                            l != null && !hidden -> LiveScreen(l, snap, main)
                            e != null -> RewardsScreen(e, main::afterMove)
                            c != null -> ChestScreen(c.reward, c.busy, main::openChest, main::closeChest, c.prize != null)
                            snap.prizes.any { it != later } -> snap.prizes.first { it != later }.let { d -> FullDayScreen(snap, d, main::cheer, { main.openPrize(d) }) { main.prizeLater.value = d } }
                            about -> AboutScreen(snap.player, main::closeAbout) { main.saveAbout(it) }
                            go != null -> MoveSetup(go, snap, main)
                            d != null -> MoveDetail(d, snap, main)
                            else -> ThemeReveal { Home(snap) }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) { super.onNewIntent(intent); asked(intent) }
    private fun asked(i: android.content.Intent?) { main.go.value = Go.entries.find { it.name == i?.getStringExtra("go") }.takeIf { i != null && i.flags and android.content.Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0 } }

    @Composable private fun Home(s: Snapshot) {
        val tab = main.tab.collectAsStateWithLifecycle().value
        val bar = remember { SnackbarHostState() }
        val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) { if (main.stepsAllowed()) main.setSteps(true); main.refresh() }
        LaunchedEffect(Unit) { if (main.firstTimeForSteps() && main.hasStepSensor()) { val need = listOfNotNull(android.Manifest.permission.ACTIVITY_RECOGNITION.takeIf { !main.stepsAllowed() }, android.Manifest.permission.POST_NOTIFICATIONS.takeIf { android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED })
            if (need.isEmpty()) main.setSteps(true) else ask.launch(need.toTypedArray()) } }
        LaunchedEffect(Unit) { main.messages.collect { bar.showSnackbar(it) } }
        val live = main.live.collectAsStateWithLifecycle().value
        val train: (WorkoutPlan) -> Unit = { if (live != null) main.say("Finish your ${live.move.label.lowercase()} first") else workout.start(it, s, byHand = false) }
        val go = main.go.collectAsStateWithLifecycle().value
        LaunchedEffect(go) { if (go != null) { main.go.value = null; when (go) { Go.PLAN -> { main.tab.value = 0; if (!s.streak.trainedOn(s.today)) train(s.plan) }; Go.SPARK -> { main.tab.value = 0; train(s.spark) }; Go.WALK -> if (live == null) main.setup.value = Move.WALK; Go.OPEN -> main.tab.value = 0 } } }
        androidx.activity.compose.BackHandler(tab != 0) { main.tab.value = 0 }
        Box(Modifier.fillMaxSize()) {
            AnimatedContent(tab, Modifier.fillMaxSize(), transitionSpec = { val way = if (targetState > initialState) 1 else -1; (fadeIn(tween(260)) + slideInHorizontally(tween(320)) { it / 6 * way }) togetherWith fadeOut(tween(160)) }, label = "tab") { when (it) { 0 -> TodayTab(s, main, train); 1 -> MoveTab(s, main); 2 -> PlanTab(s, main, train); 3 -> ProgressTab(s, main); else -> MeTab(s, main, train) } }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                SnackbarHost(bar)
                if (live != null) LiveStrip(live) { main.liveHidden.value = false }
                if (!WindowInsets.isImeVisible) Row(Modifier.fillMaxWidth().background(C.card).navigationBarsPadding().padding(horizontal = 6.dp).selectableGroup()) { listOf("Today", "Move", "Plan", "Progress", "Me").forEachIndexed { i, n -> val on = tab == i
                    val w by animateFloatAsState(if (on) 1f else 0f, spring(dampingRatio = .75f, stiffness = 420f), label = "tab line")
                    // The chosen tab is a solid leaning block that shoots in from the left.
                    Box(Modifier.weight(if (n == "Progress") 1.35f else 1f).height(BarSpace).selectable(on, role = Role.Tab) { main.tab.value = i }.padding(vertical = 10.dp), Alignment.Center) {
                        Box(Modifier.fillMaxSize().graphicsLayer { scaleX = w.coerceIn(0f, 1.1f); transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, .5f) }.clip(Slant).background(C.accent))
                        val dp = with(LocalDensity.current) { 21.dp.toSp() }; Text(n.uppercase(), Modifier.clearAndSetSemantics { contentDescription = n }, fontFamily = Loud, fontSize = dp, fontWeight = FontWeight.Black, color = if (on) C.onAccent else C.dim, maxLines = 1, softWrap = false) } } }
            }
        }
    }
}
