package app.forge

import android.app.Application
import androidx.room.Room
import app.forge.data.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import android.content.*
import android.util.Log
import app.forge.system.Reminders
import java.time.LocalDate

class ForgeApp : Application() {
    /** Walks and runs from before this moment cannot still be going. */
    val startedAt = System.currentTimeMillis()
    /** For work that must finish even if a screen closes. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db by lazy { Room.databaseBuilder(this, ForgeDb::class.java, "forge.db").addMigrations(ForgeDb.from1to2, ForgeDb.from2to3).build() }
    val repo by lazy { Repository(db) }
    val backup by lazy { Backup(this, db) }
    val steps by lazy { app.forge.move.StepSource(this) }
    val tracker by lazy { app.forge.move.MoveTracker(this) }

    /** Today's date. Changes at midnight, or the moment the phone wakes up after it. */
    val day = MutableStateFlow(LocalDate.now())
    fun checkDay() { day.value = LocalDate.now() }
    /** True while you are looking at the app, so it does not also send a notification. */
    @Volatile var visible = false

    override fun onCreate() {
        super.onCreate()
        Reminders.channels(this)
        // Timers stand still while the phone sleeps, so the clock itself has to report the new day.
        val clock = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { checkDay()
            if (i.action == Intent.ACTION_TIME_CHANGED || i.action == Intent.ACTION_TIMEZONE_CHANGED) scope.launch { db.dao().player()?.let { Reminders.schedule(this@ForgeApp, it) } } } }
        registerReceiver(clock, IntentFilter().apply { listOf(Intent.ACTION_TIME_TICK, Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_SCREEN_ON).forEach(::addAction) })
        scope.launch { day.drop(1).collect { d -> runCatching { repo.beginDay(d) }.onFailure { Log.e("Forge", "The new day could not start", it) } } }
        scope.launch { repo.fullDays.collect { d -> if (!visible) Reminders.fullDay(this@ForgeApp, d) } }
    }
}
