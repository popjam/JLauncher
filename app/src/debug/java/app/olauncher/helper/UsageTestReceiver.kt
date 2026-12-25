package app.olauncher.helper

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import app.olauncher.helper.usageStats.EventLogWrapper
import kotlin.concurrent.thread

class UsageTestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        thread {
            runCatching {
                val (first, full, kept) = EventLogWrapper(app).compareToday()
                val differs = (full.keys + kept.keys).filter { full[it] != kept[it] }
                val result = if (differs.isEmpty()) "same" else if (first != full) "ANDROID CHANGED ITS ANSWER " + differs.joinToString { "$it first=${first[it]} full=${full[it]} kept=${kept[it]}" } else "DIFFERS " + differs.joinToString { "$it full=${full[it]} kept=${kept[it]}" }
                Log.i("UsageCheck", "$result at=${System.currentTimeMillis()} apps=${full.size} fullMs=${full.values.sum()} keptMs=${kept.values.sum()}")
            }.onFailure { Log.e("UsageCheck", "failed", it) }
            pending.finish()
        }
    }
}
