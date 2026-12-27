package app.forge.move

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.*
import android.os.*
import android.util.Log
import androidx.core.app.ServiceCompat
import app.forge.*
import app.forge.data.*
import app.forge.system.Feedback
import forge.engine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** What the screen shows while you are moving. */
data class Live(
    val row: MoveRow, val paused: Boolean = false, val lines: List<List<Spot>> = emptyList(), val here: Spot? = null, val accuracy: Float? = null,
    val speed: Double? = null, val gpsOff: Boolean = false, val interval: Interval? = null, val goalReached: Boolean = false, val finishing: Boolean = false,
) {
    val move get() = row.move
    val goal get() = MoveGoal.valueOf(row.goal)
    val searching get() = !row.indoor && here == null
    /** How far along the goal is, or null without one. */
    val progress: Float? get() = when (goal) { MoveGoal.OPEN -> null; MoveGoal.DISTANCE -> (row.meters / row.target).toFloat(); MoveGoal.TIME -> row.seconds.toFloat() / row.target; MoveGoal.INTERVALS -> row.seconds.toFloat() / Intervals.total(row.target) }?.coerceIn(0f, 1f)
}

/** Keeps one walk or run going, no matter which screen is open. Everything here runs on the main thread. */
class MoveTracker(private val app: ForgeApp) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _live = MutableStateFlow<Live?>(null)
    val live: StateFlow<Live?> = _live
    val liveId get() = _live.value?.row?.id ?: 0

    private var track: Track? = null
    private var feedback: Feedback? = null
    private var ticker: Job? = null
    private var starting = false
    private var kg = Burn.USUAL_KG; private var stepMeters = .7
    private var ranBefore = 0L; private var since = 0L
    private var lastStepAt = 0L; private var indoorMs = 0L
    private var waiting = mutableListOf<LivePoint>(); private var savedAt = 0L; private var saidKm = 0

    fun start(m: Move, indoor: Boolean, goal: MoveGoal, target: Int, s: Snapshot, failed: (String) -> Unit) {
        if (_live.value != null || starting) return
        starting = true
        scope.launch {
            try {
                val row = app.repo.startMove(m, indoor, goal, target)
                track = Track(m); kg = s.kg; stepMeters = Steps.length(m, s.cm)
                ranBefore = 0; since = SystemClock.elapsedRealtime(); lastStepAt = since; indoorMs = 0; waiting = mutableListOf(); savedAt = since; saidKm = 0
                feedback = Feedback(app, s.player.voice, s.player.sound, s.player.haptics)
                _live.value = Live(row, interval = if (goal == MoveGoal.INTERVALS) Intervals.at(0, target) else null)
                try { app.startForegroundService(Intent(app, MoveService::class.java)) } catch (t: Throwable) { Log.e("Forge", "Recording could not start", t); drop(); failed("Recording could not start. Please try again."); return@launch }
                feedback?.go(); feedback?.say(if (goal == MoveGoal.INTERVALS) "warm_up" else "go_${m.name}")
                ticker = launch { while (isActive) { delay(1000); tick() } }
            } finally { starting = false }
        }
    }

    private fun elapsed() = ranBefore + if (_live.value?.paused == true) 0 else SystemClock.elapsedRealtime() - since

    fun onFix(l: Location) {
        val s = _live.value ?: return; val t = track ?: return
        if (s.row.indoor || s.finishing || l.isMock && !BuildConfig.DEBUG) return
        val f = Fix(l.elapsedRealtimeNanos / 1_000_000, l.latitude, l.longitude, if (l.hasAccuracy()) l.accuracy else 50f, if (l.hasAltitude()) l.altitude else null)
        val good = f.accuracy <= 35
        val added = !s.paused && t.add(f)
        if (added) waiting += LivePoint(moveId = s.row.id, line = t.lines.lastIndex, lat = f.lat, lon = f.lon)
        _live.value = s.copy(accuracy = f.accuracy, gpsOff = false, here = if (good) Spot(f.lat, f.lon) else s.here, lines = if (added) t.lines.map { it.toList() } else s.lines)
        if (added) numbers()
    }
    fun onGps(on: Boolean) { _live.update { it?.copy(gpsOff = !on) } }

    fun onSteps(n: Int) {
        val s = _live.value ?: return; val now = SystemClock.elapsedRealtime()
        if (s.paused || s.finishing || n <= 0) { lastStepAt = now; return }
        indoorMs += minOf(now - lastStepAt, n * 1500L); lastStepAt = now
        _live.value = s.copy(row = s.row.copy(steps = s.row.steps + n)); numbers()
    }

    /** Brings the row up to date with everything measured so far. */
    private fun numbers() {
        val s = _live.value ?: return; val t = track ?: return; val now = SystemClock.elapsedRealtime(); val sec = (elapsed() / 1000).toInt()
        val meters = if (s.row.indoor) s.row.steps * stepMeters else t.meters
        val moving = (if (s.row.indoor) (indoorMs / 1000).toInt() else t.movingSec).coerceAtMost(sec)
        val row = s.row.copy(seconds = sec, movingSec = moving, meters = meters, climb = t.climb, fast = t.fast, splits = t.splits.joinToString(","), kcal = Burn.move(s.move, meters, moving, t.climb, kg).toInt())
        _live.value = s.copy(row = row, speed = if (s.paused) null else if (row.indoor) (if (now - lastStepAt < 12_000 && moving > 5) meters / moving else null) else t.speedNow(now))
        val km = (meters / 1000).toInt()
        if (km > saidKm) { saidKm = km; feedback?.setDone(); feedback?.say(Voice.kilometre(km, sec, t.splits.lastOrNull()?.takeIf { s.move != Move.RIDE && km > 1 })) }
    }

    private suspend fun tick() {
        val s = _live.value ?: return
        if (s.paused || s.finishing) return
        numbers(); val n = _live.value ?: return
        if (n.goal == MoveGoal.INTERVALS) {
            val i = Intervals.at(n.row.seconds, n.row.target); val was = n.interval
            if (i != null && was != null && (i.run != was.run || i.round != was.round)) { feedback?.go(); feedback?.say(if (!i.run) listOf("walk") else listOf("run", if (i.round == i.rounds) "last_round" else "round${i.round.coerceIn(1, 15)}")) } else if (i != null && i.left in 1..3) feedback?.tick()
            _live.value = n.copy(interval = i)
        }
        if (!n.goalReached && (n.progress ?: 0f) >= 1f) { _live.update { it?.copy(goalReached = true) }; feedback?.reveal(2); feedback?.say("goal") }
        if (SystemClock.elapsedRealtime() - savedAt > 5000) save()
    }
    private suspend fun save() { val s = _live.value ?: return; savedAt = SystemClock.elapsedRealtime(); val p = waiting; waiting = mutableListOf(); runCatching { app.repo.saveMove(s.row, p) }.onFailure { waiting = (p + waiting).toMutableList() } }

    fun pause() { val s = _live.value ?: return; if (s.paused || s.finishing) return; ranBefore = elapsed(); track?.breakLine(); _live.value = s.copy(paused = true, speed = null); feedback?.say("paused"); scope.launch { save() } }
    fun resume() { val s = _live.value ?: return; if (!s.paused || s.finishing) return; since = SystemClock.elapsedRealtime(); lastStepAt = since; _live.value = s.copy(paused = false); feedback?.go(); feedback?.say("resumed") }

    /** Null when it was too short to keep. */
    suspend fun finish(): Rewards? = withContext(scope.coroutineContext) {
        val s = _live.value ?: return@withContext null
        if (s.finishing) return@withContext null
        if (!s.paused) { numbers(); ranBefore = elapsed() }
        _live.update { it?.copy(paused = true, finishing = true) }
        ticker?.cancel()
        app.repo.saveMove(_live.value!!.row.copy(endedAt = System.currentTimeMillis()), waiting); waiting = mutableListOf()
        val r = app.repo.finishMove(s.row.id); if (r != null) feedback?.reveal(1); close(); r
    }
    fun drop() { val id = liveId; close(); if (id != 0L) app.scope.launch { app.repo.discardMove(id) } }
    private fun close() { ticker?.cancel(); ticker = null; feedback?.close(); feedback = null; track = null; _live.value = null; app.stopService(Intent(app, MoveService::class.java)) }
}

/** Keeps GPS and steps running with the screen off. The notification is Android's rule: you can always see that it is on. */
class MoveService : Service(), LocationListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val forge get() = application as ForgeApp
    private var wake: PowerManager.WakeLock? = null
    private var running = false
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val t = forge.tracker
        when (i?.action) { PAUSE -> { t.pause(); return START_NOT_STICKY }; RESUME -> { t.resume(); return START_NOT_STICKY } }
        val s = t.live.value
        if (running) return START_NOT_STICKY
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, "Walks and runs", NotificationManager.IMPORTANCE_LOW))
        val indoor = s?.row?.indoor == true; val steps = forge.steps.allowed()
        try {
            val type = if (Build.VERSION.SDK_INT < 29) 0 else (if (indoor) 0 else ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) or (if (steps && Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH else 0)
            ServiceCompat.startForeground(this, 7, note(s), type)
        } catch (e: Exception) { Log.e("Forge", "No foreground recording", e); t.drop(); stopSelf(); return START_NOT_STICKY }
        if (s == null) { stopSelf(); return START_NOT_STICKY }
        running = true
        // Long enough for any day out, and it cannot be forgotten on for ever.
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "forge:move").apply { acquire(12 * 3600_000L) }
        if (!indoor) locate()
        if (steps) scope.launch { forge.steps.walked.collect { t.onSteps(it.steps) } }
        scope.launch { t.live.filterNotNull().map { Triple(it.paused, (it.row.meters / 10).toInt(), it.goalReached) }.distinctUntilChanged().conflate().collect { t.live.value?.let { l -> getSystemService(NotificationManager::class.java).notify(7, note(l)) }; delay(2000) } }
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission") private fun locate() {
        val lm = getSystemService(LocationManager::class.java)
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED || LocationManager.GPS_PROVIDER !in lm.allProviders) { forge.tracker.onGps(false); return }
        forge.tracker.onGps(lm.isProviderEnabled(LocationManager.GPS_PROVIDER))
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper())
    }
    override fun onLocationChanged(l: Location) = forge.tracker.onFix(l)
    override fun onProviderDisabled(p: String) = forge.tracker.onGps(false)
    override fun onProviderEnabled(p: String) = forge.tracker.onGps(true)
    @Deprecated("Needed on Android 9") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) = Unit

    private fun note(l: Live?): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notify).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open).setCategory(Notification.CATEGORY_WORKOUT)
        if (l == null) return b.setContentTitle("Forge").build()
        b.setContentTitle("${formatKm(l.row.meters)} km").setContentText(if (l.paused) "${l.move.verb} paused at ${formatClock(l.row.seconds)}" else l.move.verb)
        if (!l.paused) b.setUsesChronometer(true).setShowWhen(true).setWhen(System.currentTimeMillis() - l.row.seconds * 1000L)
        if (!l.finishing) b.addAction(Notification.Action.Builder(null, if (l.paused) "Resume" else "Pause", PendingIntent.getService(this, if (l.paused) 2 else 1, Intent(this, MoveService::class.java).setAction(if (l.paused) RESUME else PAUSE), PendingIntent.FLAG_IMMUTABLE)).build())
        return b.build()
    }

    override fun onDestroy() { runCatching { getSystemService(LocationManager::class.java).removeUpdates(this) }; scope.cancel(); wake?.let { if (it.isHeld) it.release() }; super.onDestroy() }
    companion object { const val CHANNEL = "move"; const val PAUSE = "pause"; const val RESUME = "resume" }
}
