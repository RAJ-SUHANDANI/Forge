package app.forge.move

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.*
import android.os.*
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.work.*
import app.forge.*
import app.forge.R
import app.forge.data.StepReading
import app.forge.system.Reminders
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.fitness.FitnessLocal
import com.google.android.gms.fitness.LocalRecordingClient
import com.google.android.gms.fitness.data.LocalDataType
import com.google.android.gms.fitness.data.LocalField
import com.google.android.gms.fitness.request.LocalDataReadRequest
import com.google.android.gms.tasks.Task
import forge.engine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** Steps you walked, and what the phone's own counter said at that moment. */
data class Walked(val steps: Int, val count: Long, val at: Long)

/**
 * Counts steps all day without being asked. [StepService] keeps the app awake for it, [Gait] and [Motion] throw out
 * everything that is not walking, and Google's on-phone recorder fills in the time when Android had stopped the app.
 */
class StepSource(private val app: ForgeApp) {
    private val sensors = app.getSystemService(SensorManager::class.java)
    private val power = app.getSystemService(PowerManager::class.java)
    /** The version that may wake the phone loses nothing in a long sleep. Not every phone has it. */
    private val sensor: Sensor? get() = sensors.getDefaultSensor(Sensor.TYPE_STEP_COUNTER, true) ?: sensors.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
    val hasSensor get() = sensor != null
    fun allowed() = Build.VERSION.SDK_INT < 29 || app.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    /** One stream for everyone who wants to know, running only while someone does. */
    val walked: SharedFlow<Walked> by lazy { sense().shareIn(app.scope, SharingStarted.WhileSubscribed(2000)) }

    @Volatile private var seen = -1L
    private val notes = app.getSharedPreferences("steps", Context.MODE_PRIVATE)
    /** Off: every step the phone reports counts, also when it is only being moved. */
    var filter: Boolean get() = notes.getBoolean("filter", true); set(v) { notes.edit().putBoolean("filter", v).apply() }
    /** What the phone's own counter says for today, without any filter. For comparing. */
    val phoneSays = MutableStateFlow(0L)
    private fun raw(count: Long) { val d = "${java.time.LocalDate.now()}/$boot"; if (notes.getString("day", "") != d) notes.edit().putString("day", d).putLong("from", count).apply(); phoneSays.value = (count - notes.getLong("from", count)).coerceAtLeast(0) }
    private fun sense(): Flow<Walked> = callbackFlow {
        val s = sensor
        if (s == null || !allowed()) { awaitClose { }; return@callbackFlow }
        val thread = HandlerThread("steps").apply { start() }; val h = Handler(thread.looper)
        val gait = Gait(); val motion = Motion(); var last = -1L; var watching = false
        val feel = object : SensorEventListener {
            override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
            override fun onSensorChanged(e: SensorEvent) { val v = e.values; if (e.sensor.type == Sensor.TYPE_GYROSCOPE) motion.turned(v[0], v[1], v[2]) else motion.moved(e.timestamp / 1_000_000, v[0], v[1], v[2]) }
        }
        val rest = Runnable { sensors.unregisterListener(feel); watching = false; motion.clear() }
        // The motion sensors only run while the screen is on and steps are coming in, so they cost next to no battery.
        fun watch() { h.removeCallbacks(rest); h.postDelayed(rest, 9000); if (watching) return; watching = true; motion.clear()
            listOf(Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GYROSCOPE).forEach { t -> sensors.getDefaultSensor(t)?.let { sensors.registerListener(feel, it, 20_000, h) } } }
        val steps = object : SensorEventListener {
            override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
            override fun onSensorChanged(e: SensorEvent) {
                val count = e.values[0].toLong(); val before = last; last = count; seen = count; raw(count)
                if (before < 0 || count <= before) return
                val now = SystemClock.elapsedRealtime(); val at = (e.timestamp / 1_000_000).let { if (it in now - 1_800_000..now) it else now }
                val awake = power.isInteractive && now - at < 5000; if (awake) watch()
                val n = if (filter) gait.add(at, (count - before).toInt(), if (awake) motion.look() else Look.BLIND) else (count - before).toInt()
                if (n > 0) trySend(Walked(n, count, System.currentTimeMillis() - (now - at)))
            }
        }
        fun listen() { sensors.unregisterListener(steps); sensors.registerListener(steps, s, SensorManager.SENSOR_DELAY_NORMAL, if (power.isInteractive) 0 else 60_000_000, h) }
        val screen = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { sensors.flush(steps); listen() } }
        app.registerReceiver(screen, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF) }, null, h); listen()
        awaitClose { app.unregisterReceiver(screen); sensors.unregisterListener(steps); sensors.unregisterListener(feel); thread.quitSafely() }
    }.buffer(256)

    // ---- all day --------------------------------------------------------------------------------

    private var job: Job? = null
    private val one = Mutex()
    private val boot get() = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, 0)

    /** Safe to call at any time. Starts, keeps or stops the counting. */
    fun run(on: Boolean) {
        val wm = WorkManager.getInstance(app)
        if (!on || !allowed()) { job?.cancel(); job = null; wm.cancelUniqueWork("steps"); app.stopService(Intent(app, StepService::class.java)); return }
        wm.enqueueUniquePeriodicWork("steps", ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<StepWorker>(1, TimeUnit.HOURS).build())
        if (job?.isActive != true) job = app.scope.launch { catchUp()
            // Marks the time up to which everything has been looked at, so rejected movements never come back later.
            launch { while (isActive) { delay(300_000); if (seen >= 0) app.db.moves().save(StepReading(count = seen, at = System.currentTimeMillis(), boot = boot)) } }
            walked.collect { add(it.steps, it.count, it.at) } }
        // Android may refuse this from the background. The hourly check and the next opening of the app try again.
        if (!StepService.on) runCatching { app.startForegroundService(Intent(app, StepService::class.java)) }.onFailure { Log.w("Forge", "Step service has to wait", it) }
    }
    suspend fun add(steps: Int, count: Long, at: Long) { if (app.repo.addSteps(steps, count, boot, at)) reached() }

    /** Fills in the time since the last count, when the app was not running. */
    suspend fun catchUp() = one.withLock {
        val now = System.currentTimeMillis(); val count = firstCount() ?: return@withLock
        val old = app.db.moves().reading()
        val minutes = if (old != null && now - old.at > 600_000) recorded(old.at, now) else { subscribe(); null }
        if (app.repo.stepGap(count, boot, now, minutes)) reached()
    }
    private suspend fun firstCount(): Long? = withTimeoutOrNull(4000) { callbackFlow {
        val s = sensor; val l = object : SensorEventListener { override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit; override fun onSensorChanged(e: SensorEvent) { trySend(e.values[0].toLong()) } }
        if (s != null && allowed()) sensors.registerListener(l, s, SensorManager.SENSOR_DELAY_FASTEST)
        awaitClose { sensors.unregisterListener(l) }
    }.first() }

    private fun client(): LocalRecordingClient? = if (allowed() && GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(app, LocalRecordingClient.LOCAL_RECORDING_CLIENT_MIN_VERSION_CODE) == ConnectionResult.SUCCESS) FitnessLocal.getLocalRecordingClient(app) else null
    private suspend fun subscribe() { try { withTimeoutOrNull(8000) { client()?.subscribe(LocalDataType.TYPE_STEP_COUNT_DELTA)?.await() } } catch (e: CancellationException) { throw e } catch (t: Throwable) { Log.w("Forge", "Step recorder is not available", t) } }

    /** Steps per minute from Google's recorder, or null when it knows nothing. It needs no account and stays on the phone. */
    private suspend fun recorded(from: Long, to: Long): Map<Long, Int>? = try {
        subscribe()
        withTimeoutOrNull(12_000) {
            val c = client() ?: return@withTimeoutOrNull null; val out = linkedMapOf<Long, Int>(); var a = maxOf(from, to - 6 * 86_400_000L)
            while (a < to - 60_000) { val b = minOf(to, a + 86_400_000)
                c.readData(LocalDataReadRequest.Builder().aggregate(LocalDataType.TYPE_STEP_COUNT_DELTA).bucketByTime(1, TimeUnit.MINUTES).setTimeRange(a, b, TimeUnit.MILLISECONDS).build()).await()
                    .buckets.forEach { k -> val n = k.dataSets.flatMap { it.dataPoints }.sumOf { it.getValue(LocalField.FIELD_STEPS).asInt() }; if (n > 0) out.merge(k.getStartTime(TimeUnit.MINUTES), n, Int::plus) }
                a = b }
            out.takeIf { it.isNotEmpty() }
        }
    } catch (e: CancellationException) { throw e } catch (t: Throwable) { Log.w("Forge", "Step recorder is not available", t); null }

    private suspend fun reached() { val p = app.db.dao().player() ?: return; val full = app.db.dao().unlocks().any { it.id == "full:${java.time.LocalDate.now()}" }
        // "Day complete" already says it.
        if (p.reminderOn && !app.visible && !full) Reminders.show(app, "%,d steps. Goal reached.".format(p.stepGoal), "+40 XP. Your legs did that.", id = 3) }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c -> addOnCompleteListener { t -> if (c.isActive) { val e = t.exception; if (e != null) c.resumeWith(Result.failure(e)) else if (t.isCanceled) c.cancel() else c.resume(t.result) } } }

/** Checks every hour that counting is still on, and fills in what was missed. */
class StepWorker(c: Context, params: WorkerParameters) : CoroutineWorker(c, params) {
    override suspend fun doWork(): Result { val app = applicationContext as ForgeApp; if (app.db.dao().player()?.stepsOn == true) { val wasOn = StepService.on; app.steps.run(true); if (!wasOn) delay(15_000) }; return Result.success() }
}

/** Counting starts by itself after the phone restarts and after an update. */
class StartUp : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED && i.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = c.applicationContext as ForgeApp; val done = goAsync()
        app.scope.launch { try { val p = app.db.dao().player(); if (p?.stepsOn == true) app.steps.run(true); if (p != null) Reminders.schedule(app, p) } finally { done.finish() } }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
/** Keeps the app alive for counting. Android asks for a notification in return, so it shows something worth seeing. */
class StepService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val notes get() = getSystemService(NotificationManager::class.java)
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        val forge = application as ForgeApp
        notes.createNotificationChannel(NotificationChannel(CHANNEL, "Step counter", NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        try { ServiceCompat.startForeground(this, 8, note(null, 0), if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH else 0) }
        catch (e: Exception) { Log.e("Forge", "No step service", e); stopSelf(); return START_NOT_STICKY }
        if (on) return START_STICKY
        on = true
        // After Android restarted this service on its own, the counting has to start again too.
        scope.launch { if (forge.db.dao().player()?.stepsOn == true) forge.steps.run(true) else { stopSelf(); return@launch }
            // Follows the date, so it starts again from zero at midnight.
            combine(forge.day.flatMapLatest { forge.db.moves().stepsOn("$it") }.map { it ?: 0 }, forge.db.dao().playerFlow().map { it?.stepGoal ?: 7000 }) { n, goal -> n to goal }.distinctUntilChanged().conflate().collect { (n, goal) -> notes.notify(8, note(n, goal)); delay(3000) } }
        return START_STICKY
    }
    private fun note(steps: Int?, goal: Int): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notify).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false).setContentIntent(open)
        if (steps == null) return b.setContentTitle("Counting your steps").build()
        return b.setContentTitle("%,d steps".format(Locale.US, steps)).setContentText(if (steps >= goal) "Goal reached" else "%,d to go".format(Locale.US, goal - steps)).setProgress(goal, steps.coerceAtMost(goal), false).build()
    }
    override fun onDestroy() { on = false; scope.cancel(); super.onDestroy() }
    companion object { const val CHANNEL = "steps"; @Volatile var on = false; private set }
}
