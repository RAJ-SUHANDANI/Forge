package app.forge.system

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Log
import androidx.work.WorkManager
import app.forge.*
import app.forge.R
import app.forge.data.Player
import forge.engine.*
import kotlinx.coroutines.launch
import java.time.*

/** Reminders through the day. What they say follows from how the day is going, and a finished day is left in peace. */
object Reminders {
    private const val DAILY = "daily"; private const val PRIZES = "prizes"; const val NOTE = 1
    private fun manager(c: Context) = c.getSystemService(NotificationManager::class.java)

    fun channels(c: Context) = manager(c).createNotificationChannels(listOf(
        NotificationChannel(DAILY, "Reminders", NotificationManager.IMPORTANCE_HIGH), NotificationChannel(PRIZES, "Goals and prizes", NotificationManager.IMPORTANCE_DEFAULT)))

    private fun prefs(c: Context) = c.getSharedPreferences("reminders", Context.MODE_PRIVATE)
    fun push(c: Context) = Push.entries.find { it.name == prefs(c).getString("push", null) } ?: Push.NORMAL
    fun setPush(c: Context, p: Push) = prefs(c).edit().putString("push", p.name).apply()

    private fun alarm(c: Context, slot: Slot, later: Boolean = false) = PendingIntent.getBroadcast(c, slot.ordinal + if (later) 50 else 0,
        Intent(c, ReminderReceiver::class.java).setAction(if (later) "later" else "slot").putExtra("slot", slot.name), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Sets the next alarm for every moment of the day, and removes those that are not wanted. Safe to call at any time. */
    fun schedule(c: Context, p: Player) {
        // Versions before 1.5 used another way.
        WorkManager.getInstance(c).run { cancelUniqueWork("main"); cancelUniqueWork("last") }
        val am = c.getSystemService(AlarmManager::class.java); val times = if (p.reminderOn) push(c).times(LocalTime.of(p.reminderHour, p.reminderMinute)) else emptyMap()
        for (s in Slot.entries) { val at = times[s]; if (at == null) { am.cancel(alarm(c, s)); if (!p.reminderOn) am.cancel(alarm(c, s, true)); continue }
            ring(am, next(at, ZonedDateTime.now()).toInstant().toEpochMilli(), alarm(c, s)) }
    }
    /** On the minute. Without the exact kind Android may be up to an hour late. */
    private fun ring(am: AlarmManager, at: Long, i: PendingIntent) = if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, i) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, i)
    fun next(at: LocalTime, now: ZonedDateTime): ZonedDateTime = now.toLocalDate().atTime(at).atZone(now.zone).let { if (it.isAfter(now.plusSeconds(30))) it else now.toLocalDate().plusDays(1).atTime(at).atZone(now.zone) }
    fun later(c: Context, slot: Slot) { manager(c).cancel(NOTE); ring(c.getSystemService(AlarmManager::class.java), System.currentTimeMillis() + 30 * 60_000, alarm(c, slot, true)) }

    fun allowed(c: Context) = Build.VERSION.SDK_INT < 33 || c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    private fun open(c: Context, go: Go) = PendingIntent.getActivity(c, 100 + go.ordinal, Intent(c, MainActivity::class.java).setAction("go.${go.name}").putExtra("go", go.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun show(c: Context, title: String, body: String, go: Go = Go.OPEN, slot: Slot? = null, id: Int = NOTE, picture: Int = 0) {
        if (!allowed(c)) return
        val b = Notification.Builder(c, if (slot != null) DAILY else PRIZES).setSmallIcon(R.drawable.ic_notify).setColor(0xFFE3301B.toInt()).setContentTitle(title).setContentText(body)
            .setStyle(Notification.BigTextStyle().bigText(body)).setContentIntent(open(c, Go.OPEN)).setAutoCancel(true).setCategory(if (slot != null) Notification.CATEGORY_REMINDER else Notification.CATEGORY_STATUS)
        fun button(label: String, i: PendingIntent) = b.addAction(Notification.Action.Builder(null, label, i).build())
        when (go) { Go.PLAN -> { button("Start", open(c, Go.PLAN)); button("2-minute Spark", open(c, Go.SPARK)) }; Go.SPARK -> button("Start Spark", open(c, Go.SPARK)); Go.WALK -> button("Start a walk", open(c, Go.WALK)); Go.OPEN -> Unit }
        if (slot != null && slot != Slot.LAST) button("In 30 min", PendingIntent.getBroadcast(c, 80 + slot.ordinal, Intent(c, ReminderReceiver::class.java).setAction("snooze").putExtra("slot", slot.name), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        // A reminder that has gone stale disappears by itself.
        if (slot != null) b.setTimeoutAfter(4 * 3_600_000L)
        if (picture != 0) runCatching { b.setLargeIcon(BitmapFactory.decodeResource(c.resources, picture, BitmapFactory.Options().apply { inSampleSize = 4 })) }
        manager(c).notify(id, b.build())
    }
    /** Once you are in the app, its messages have done their job. */
    fun clear(c: Context) = listOf(NOTE, 3, 4).forEach { manager(c).cancel(it) }
    fun fullDay(c: Context, d: LocalDate) { manager(c).cancel(NOTE); show(c, if (d == LocalDate.now()) "Day complete!" else "Yesterday was a full day!", "You finished everything. Your prize is ready to open.", id = 4, picture = R.drawable.ph_bells) }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val app = c.applicationContext as ForgeApp; val slot = Slot.entries.find { it.name == i.getStringExtra("slot") } ?: return
        if (i.action == "snooze") { Reminders.later(app, slot); return }
        val done = goAsync()
        app.scope.launch { try {
            app.checkDay(); val p = app.db.dao().player() ?: return@launch
            if (p.reminderOn) { val now = app.repo.now(); if (now != null && !app.visible && app.tracker.live.value == null) Nudges.text(slot, now)?.let { n -> Reminders.show(app, n.title, n.text, n.go, slot) } }
            if (i.action != "later") Reminders.schedule(app, p)
        } catch (e: Exception) { Log.e("Forge", "Reminder failed", e) } finally { done.finish() } }
    }
}
