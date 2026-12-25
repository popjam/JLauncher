package app.olauncher.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import androidx.core.content.ContextCompat
import app.olauncher.helper.MusicNow
import app.olauncher.helper.Reach
import app.olauncher.helper.ScreenToday

class AvatarWatch(context: Context, private val onChange: () -> Unit) {

    private val app = context.applicationContext
    private var registered = false
    private var battery = -1

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_BATTERY_CHANGED) {
                val now = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 2 + if (intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0) 1 else 0
                val before = battery
                battery = now
                if (before == -1 || before == now) return
            }
            onChange()
        }
    }

    fun on(wanted: Boolean) {
        if (wanted == registered) return
        registered = wanted
        if (wanted) MusicNow.addListener(onChange) else MusicNow.removeListener(onChange)
        if (wanted) ScreenToday.addListener(onChange) else ScreenToday.removeListener(onChange)
        if (wanted) Reach.addListener(app, onChange) else Reach.removeListener(app, onChange)
        if (!wanted) {
            runCatching { app.unregisterReceiver(receiver) }
            return
        }
        battery = -1
        runCatching {
            ContextCompat.registerReceiver(app, receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED).apply {
                addAction(Intent.ACTION_TIME_TICK)
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            }, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }
}
