package app.forge.workout

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.forge.ForgeApp
import app.forge.data.*
import app.forge.system.Feedback
import app.forge.system.Reminders
import forge.engine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.time.LocalDate

enum class Stage { SET, REST, SUMMARY, REWARDS, CHEST, CALIBRATED }

data class Session(
    val plan: WorkoutPlan, val index: Int = 0, val stage: Stage = Stage.SET, val counter: CounterState = CounterState(), val byHand: Boolean = false,
    /** You turned the camera off, or it does not work. [byHand] is also true for moves the camera cannot count. */
    val cameraOff: Boolean = false, val getReady: Int = 0,
    val handCount: Int = 0, val handRunning: Boolean = false, val restLeft: Int = 0, val restTotal: Int = 1, val setupHint: String? = null,
    val flash: String? = null, val flashId: Int = 0, val lastPerfect: Boolean = false, val results: List<SetRow> = emptyList(), val feel: Feel = Feel.RIGHT,
    val rewards: Rewards? = null, val chest: Reward? = null, val busy: Boolean = false, val error: String? = null, val best: Int = 0,
    /** Seconds left in this set and in the whole workout, for the modes that run against the clock. */
    val setLeft: Int? = null, val totalLeft: Int? = null,
) {
    val spec get() = plan.sets[index.coerceAtMost(plan.sets.lastIndex)]
    val next get() = plan.sets.getOrNull(index + 1)
    val done get() = if (byHand) handCount else if (spec.exercise.timed) (counter.holdMs / 1000).toInt() else counter.reps
    val needsCamera get() = !cameraOff && plan.sets.any { it.exercise.camera }
    val calibrating get() = plan.kind == "calibrate"
    val progress get() = if (spec.limitSec > 0) 1f - (setLeft ?: spec.limitSec).toFloat() / spec.limitSec else if (spec.target > 0) (done.toFloat() / spec.target).coerceIn(0f, 1f) else 0f
}

class WorkoutViewModel(app: Application) : AndroidViewModel(app) {
    private val forge = app as ForgeApp
    private val repo = forge.repo
    private val _s = MutableStateFlow<Session?>(null)
    val session: StateFlow<Session?> = _s
    private val _pose = MutableStateFlow<PoseFrame?>(null)
    val pose: StateFlow<PoseFrame?> = _pose

    private var snap: Snapshot? = null
    private var counter: RepCounter? = null
    private var feedback: Feedback? = null
    private var workoutId = 0L
    private var setStarted = 0L
    private var lastRepAt = 0L
    private var setClock = 0L; private var totalClock = 0L
    private var details = StringBuilder()
    private var rest: Job? = null; private var ticker: Job? = null
    private var ending = false

    fun start(plan: WorkoutPlan, s: Snapshot, byHand: Boolean) {
        if (_s.value != null || plan.sets.isEmpty()) return
        snap = s
        feedback = Feedback(forge, s.player.voice, s.player.sound, s.player.haptics)
        _s.value = Session(plan, byHand = byHand, cameraOff = byHand)
        workoutId = 0; totalClock = 0
        beginSet(0)
        ticker = viewModelScope.launch { while (isActive) { delay(250); tick() } }
    }

    private fun beginSet(i: Int) {
        val s = _s.value ?: return; val sp = snap ?: return
        val spec = s.plan.sets[i]; val e = spec.exercise
        counter = if (e.camera) RepCounter(e, if (s.calibrating) lenient(e) else sp.calibration(e), sp.player.style) else null
        handTimer?.cancel()
        val hand = s.cameraOff || !e.camera
        details = StringBuilder(); setStarted = SystemClock.elapsedRealtime(); lastRepAt = setStarted; ending = false; setClock = 0
        _s.value = s.copy(index = i, stage = Stage.SET, counter = CounterState(), handCount = 0, handRunning = false, getReady = 0, byHand = hand, setupHint = null, best = sp.best[e] ?: 0, setLeft = spec.limitSec.takeIf { it > 0 }, totalLeft = s.totalLeft ?: s.plan.totalSec.takeIf { it > 0 })
        feedback?.say(buildList { if (i == 0 && !s.calibrating) add("hello"); addAll(Voice.set(e, spec.target, spec.limitSec)); if (!hand) add("position") })
    }

    private fun lenient(e: Exercise) = when (e) {
        Exercise.PUSHUP -> Calibration(155f, 105f); Exercise.SQUAT -> Calibration(160f, 108f)
        Exercise.SITUP -> Calibration(20f, 48f); else -> Calibration.default(e)
    }

    /** Called from the camera thread. */
    fun onPose(f: PoseFrame, brightness: Float) { viewModelScope.launch(Dispatchers.Main.immediate) { handle(f, brightness) } }
    fun onCameraError(m: String) { _s.update { it?.copy(error = m, byHand = true, cameraOff = true) } }

    private fun handle(f: PoseFrame, brightness: Float) {
        val s = _s.value ?: return
        if (s.stage != Stage.SET || s.byHand || ending) { _pose.value = null; return }
        _pose.value = f
        val r = counter?.update(f) ?: return
        val hint = if (r.state.phase == Phase.ACTIVE) null else SetupGuide.check(f, brightness)
        _s.value = s.copy(counter = r.state, setupHint = hint)
        for (e in r.events) when (e) {
            CountEvent.Ready -> { feedback?.go(); feedback?.say("go"); lastRepAt = SystemClock.elapsedRealtime() }
            is CountEvent.Rep -> onRep(e)
            is CountEvent.Missed -> { feedback?.miss(); feedback?.tip(e.reason.spoken); flash(e.reason.spoken) }
            is CountEvent.HoldBroken -> { feedback?.miss(); feedback?.tip(e.hint) }
            CountEvent.HoldResumed -> feedback?.go()
            CountEvent.Lost -> if (s.spec.target > 0) feedback?.tip("lost")
        }
        if (s.spec.exercise.timed && s.spec.target > 0 && r.state.holdMs >= s.spec.target * 1000L) endSet()
    }

    private fun onRep(e: CountEvent.Rep) {
        val s = _s.value ?: return; val target = s.spec.target
        lastRepAt = SystemClock.elapsedRealtime()
        if (details.length < 20_000) details.append("${e.durationMs}:${"%.2f".format(java.util.Locale.US, e.depth)};")
        feedback?.rep(e.number, target, e.perfect)
        Voice.rep(e.number, target)?.let { feedback?.say(it) }
        flash(when { e.combo > 0 && e.combo % 5 == 0 -> "${e.combo} COMBO"; e.perfect -> "PERFECT"; else -> null }, e.perfect)
        if (target in 1..e.number) endSet()
    }

    private fun flash(text: String?, perfect: Boolean = false) { _s.update { it?.copy(flash = text, flashId = it.flashId + 1, lastPerfect = perfect) } }

    private fun tick() {
        val s = _s.value ?: return
        if (s.stage != Stage.SET || ending) return
        val now = SystemClock.elapsedRealtime()
        if (clocks(s, now) || s.byHand) return
        // A max test ends by itself once you stop.
        if (s.spec.target == 0 && s.spec.limitSec == 0 && s.done > 0) {
            val stopped = if (s.spec.exercise.timed) !s.counter.formGood && now - lastGood > 4000 else now - lastRepAt > 12_000 || (s.counter.phase == Phase.SEARCHING && now - lastRepAt > 4000)
            if (stopped) endSet()
        }
        if (s.counter.formGood && s.counter.phase == Phase.ACTIVE) lastGood = now
    }
    private var lastGood = 0L

    /** Runs the countdowns. They wait until you are in position, but not for ever. Returns true when time is up. */
    private fun clocks(s: Session, now: Long): Boolean {
        val limit = s.spec.limitSec; val total = s.plan.totalSec
        if (limit <= 0 && total <= 0) return false
        val ready = s.counter.phase == Phase.ACTIVE || now - setStarted > if (s.byHand) 3000 else 10_000
        if (total > 0 && totalClock == 0L && ready) { totalClock = now; if (s.byHand) feedback?.go() }
        if (limit > 0 && setClock == 0L && ready) { setClock = now; if (s.byHand) feedback?.go() }
        fun left(sec: Int, from: Long) = if (sec <= 0) null else if (from == 0L) sec else ((sec * 1000L - (now - from) + 999) / 1000).toInt().coerceAtLeast(0)
        val a = left(limit, setClock); val b = left(total, totalClock)
        if (a != s.setLeft || b != s.totalLeft) { _s.update { it?.copy(setLeft = a, totalLeft = b) }; if (a in 1..3 || b in 1..3) feedback?.tick() }
        if (b == 0) { feedback?.say("time"); stopEarly(); return true }
        if (a == 0) { endSet(); return true }
        return false
    }

    // ---- by hand ----
    fun setByHand(on: Boolean) {
        val s = _s.value ?: return
        if (s.stage != Stage.SET) { _s.value = s.copy(cameraOff = on); return }
        if (!s.spec.exercise.camera) return
        handTimer?.cancel()
        // Keep what has been counted so far when switching over.
        _s.value = s.copy(byHand = on, cameraOff = on, handCount = if (on) s.done else 0, handRunning = false, getReady = 0, error = null)
        if (!on) beginSet(s.index)
    }
    private var handTimer: Job? = null
    /** For moves where tapping every rep would be a nuisance. */
    fun handAll() {
        val s = _s.value ?: return
        if (s.stage != Stage.SET || ending || !s.byHand || s.spec.exercise.timed || s.spec.target <= 0) return
        _s.value = s.copy(handCount = maxOf(s.handCount, s.spec.target)); endSet()
    }
    fun handTap() {
        val s = _s.value ?: return
        if (s.stage != Stage.SET || ending) return
        if (!s.spec.exercise.timed) {
            val n = s.handCount + 1
            _s.value = s.copy(handCount = n); feedback?.rep(n, s.spec.target, false); Voice.rep(n, s.spec.target)?.let { feedback?.say(it) }
            if (s.spec.target in 1..n) endSet()
        } else if (s.handRunning) { handTimer?.cancel(); _s.value = s.copy(handRunning = false, getReady = 0) }
        else {
            // Time to get into position before the clock starts.
            _s.value = s.copy(handRunning = true, getReady = 5); feedback?.tick(); handTimer?.cancel()
            handTimer = viewModelScope.launch {
                for (left in 4 downTo 0) {
                    delay(1000)
                    val c = _s.value ?: return@launch
                    if (!c.handRunning || c.stage != Stage.SET) return@launch
                    _s.value = c.copy(getReady = left); if (left > 0) feedback?.tick() else feedback?.go()
                }
                while (isActive) {
                    delay(1000)
                    val c = _s.value ?: break
                    if (!c.handRunning || c.stage != Stage.SET) break
                    _s.value = c.copy(handCount = c.handCount + 1)
                    if (c.spec.target in 1..(c.handCount + 1)) { endSet(); break }
                }
            }
        }
    }

    // ---- moving on ----
    fun endSet() {
        val s = _s.value ?: return
        if (s.stage != Stage.SET || ending) return
        ending = true
        if (s.calibrating) { finishCalibration(s); return }
        val c = s.counter; val e = s.spec.exercise
        val date = LocalDate.now().toString()
        val counted = if (e.timed) (c.holdMs / 1000).toInt() else c.reps
        feedback?.setDone()
        viewModelScope.launch {
            if (workoutId == 0L) workoutId = repo.startWorkout(s.plan)
            repo.saveSet(SetRow(
                workoutId = workoutId, date = date, exercise = e.name, style = if (e == Exercise.PUSHUP) snap?.player?.pushupStyle else null,
                target = s.spec.target, done = s.done, counted = counted, partials = c.partials, perfect = c.perfect, bestCombo = c.bestCombo,
                seconds = ((SystemClock.elapsedRealtime() - setStarted) / 1000).toInt(), reps = details.toString(),
            ))
            val rows = repo.setsOf(workoutId)
            _s.update { it?.copy(results = rows) }
            if (s.next == null) { feedback?.say("workout_done"); _s.update { it?.copy(stage = Stage.SUMMARY) } }
            else if (s.plan.everyMinute) startRest((60 - (SystemClock.elapsedRealtime() - setStarted) / 1000).toInt().coerceIn(5, 60))
            else if (s.spec.restSec <= 0) beginSet(s.index + 1)
            else { feedback?.say("set_done"); startRest(s.spec.restSec) }
        }
    }

    private fun startRest(seconds: Int) {
        _s.update { it?.copy(stage = Stage.REST, restLeft = seconds, restTotal = seconds) }
        rest?.cancel()
        rest = viewModelScope.launch {
            while (true) {
                delay(1000)
                val s = _s.value ?: return@launch
                if (s.stage != Stage.REST) return@launch
                val left = s.restLeft - 1
                _s.value = s.copy(restLeft = left)
                if (left == 10) s.next?.let { feedback?.say(listOf("next", "x_${it.exercise.name}")) }
                if (left in 1..3) feedback?.tick()
                if (left <= 0) { beginSet(s.index + 1); return@launch }
            }
        }
    }
    fun moreRest() { _s.update { it?.copy(restLeft = it.restLeft + 15, restTotal = maxOf(it.restTotal, it.restLeft + 15)) } }
    fun skipRest() { val s = _s.value ?: return; if (s.stage == Stage.REST) { rest?.cancel(); beginSet(s.index + 1) } }

    /** Leave early but keep the work. */
    fun stopEarly() {
        val s = _s.value ?: return
        rest?.cancel(); handTimer?.cancel()
        if (s.stage == Stage.SET && s.done > 0 && !s.calibrating && !ending) {
            // Save the unfinished set as the last one.
            _s.value = s.copy(plan = s.plan.copy(sets = s.plan.sets.take(s.index + 1))); endSet()
        } else if (s.results.any { it.done > 0 }) _s.value = s.copy(stage = Stage.SUMMARY)
        else close()
    }

    fun discard() { val id = workoutId; if (id != 0L) forge.scope.launch { repo.discard(id) }; close() }

    fun correct(row: SetRow, change: Int) = viewModelScope.launch { repo.correctSet(row, row.done + change); val rows = repo.setsOf(workoutId); _s.update { it?.copy(results = rows) } }
    fun setFeel(f: Feel) = _s.update { it?.copy(feel = f) }

    fun claim() {
        val s = _s.value ?: return
        if (s.busy || s.stage != Stage.SUMMARY) return
        _s.value = s.copy(busy = true)
        viewModelScope.launch {
            val r = repo.finish(workoutId, s.feel)
            if (r == null) { close(); return@launch }
            feedback?.reveal(1)
            _s.update { it?.copy(busy = false, rewards = r, stage = Stage.REWARDS) }
            forge.scope.launch { forge.backup.auto(); forge.db.dao().player()?.let { Reminders.schedule(forge, it) } }
        }
    }

    fun afterRewards() { val s = _s.value ?: return; if (s.rewards?.chest == true) _s.value = s.copy(stage = Stage.CHEST) else close() }
    fun openChest() {
        val s = _s.value ?: return
        if (s.busy || s.chest != null) return
        _s.value = s.copy(busy = true)
        viewModelScope.launch { val r = repo.openChest(); feedback?.reveal((r?.rarity?.ordinal ?: 0) + 1); _s.update { it?.copy(chest = r, busy = false) }; if (r == null) close() }
    }

    private fun finishCalibration(s: Session) {
        val c = counter; val e = s.spec.exercise
        viewModelScope.launch {
            if (c != null && c.repDeepest.size >= 3) { repo.saveCalibration(e, Calibration.learn(e, c.repRests, c.repDeepest)); feedback?.setDone(); feedback?.say("learned"); _s.update { it?.copy(stage = Stage.CALIBRATED) } }
            else close()
        }
    }

    fun close() {
        rest?.cancel(); ticker?.cancel(); handTimer?.cancel(); feedback?.close(); feedback = null
        counter = null; workoutId = 0; _pose.value = null; _s.value = null
    }
    override fun onCleared() { feedback?.close() }
}
