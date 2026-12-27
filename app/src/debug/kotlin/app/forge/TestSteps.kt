package app.forge

import android.content.*
import app.forge.data.StepDay
import kotlinx.coroutines.launch
import java.time.LocalDate

class TestSteps : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { val app = c.applicationContext as ForgeApp; val n = i.getIntExtra("count", 0); val back = i.getIntExtra("back", -1)
        if (back >= 0) app.scope.launch { app.db.moves().save(StepDay(LocalDate.now().minusDays(back.toLong()).toString(), n)) }
        else { val more = if (last in 1 until n) n - last else 0; last = n; if (more > 0) { app.tracker.onSteps(more); app.scope.launch { app.steps.add(more, n.toLong(), System.currentTimeMillis()) } } } }
    companion object { var last = 0 }
}
