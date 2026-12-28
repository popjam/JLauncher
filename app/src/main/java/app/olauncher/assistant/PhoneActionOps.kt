package app.olauncher.assistant

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.Settings
import app.olauncher.helper.MyAccessibilityService
import app.olauncher.helper.isAccessServiceEnabled
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.TimeUnit

internal object PhoneActionOps : OpArea {

    const val SYSTEM_SETTINGS = "Modify system settings"
    const val DND_ACCESS = "Do Not Disturb access"

    private const val SOUND = "sound"
    private const val VOLUME = "volume"
    private const val BRIGHTNESS = "brightness"
    private const val DND = "dnd"

    private const val SERVICE_WAIT_MS = 5_000L
    private const val LAUNCH_WAIT_MS = 5_000L
    private const val ALARM_WAIT_MS = 8_000L
    private const val CHANGE_WAIT_MS = 2_000L
    private const val STEP_MS = 200L

    private val MODES = mapOf(
        "normal" to AudioManager.RINGER_MODE_NORMAL,
        "vibrate" to AudioManager.RINGER_MODE_VIBRATE,
        "silent" to AudioManager.RINGER_MODE_SILENT,
    )

    private val STREAMS = mapOf(
        "media" to AudioManager.STREAM_MUSIC,
        "ring" to AudioManager.STREAM_RING,
        "alarm" to AudioManager.STREAM_ALARM,
    )

    private fun audio(c: Context) = c.getSystemService(AudioManager::class.java)
    private fun notifications(c: Context) = c.getSystemService(NotificationManager::class.java)

    private val NO_ROW = Locks.none("has no row")

    override val ops: List<Op> = listOf(
        Op("alarm.set", offMain = true, locks = NO_ROW, apply = ::alarm),
        Op("timer.set", offMain = true, locks = NO_ROW, apply = ::timer),
        Op("sound.mode", offMain = true, locks = NO_ROW, apply = ::soundMode),
        Op("volume.set", offMain = true, locks = NO_ROW, apply = ::volume),
        Op("brightness.set", offMain = true, locks = NO_ROW, apply = ::brightness),
        Op("torch.set", offMain = true, locks = NO_ROW, apply = ::torch),
        Op("dnd.set", offMain = true, locks = NO_ROW, apply = ::dnd),
    )

    override val restorers: List<Restorer> = listOf(
        Restorer(SOUND, run = ::restoreSound),
        Restorer(VOLUME, run = ::restoreVolume),
        Restorer(BRIGHTNESS, run = ::restoreBrightness),
        Restorer(DND, run = ::restoreDnd),
    )

    private fun until(ms: Long, done: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + ms
        while (!done()) {
            if (SystemClock.elapsedRealtime() >= end || Looper.myLooper() == Looper.getMainLooper()) return false
            Thread.sleep(STEP_MS)
        }
        return true
    }

    internal fun failed(message: String): Nothing = AssistantRules.refuse(AssistantRules.Code.FAILED, message)

    internal fun launch(context: Context, send: Intent, blocked: String = "Android blocked opening the clock app.", refused: String = "The clock app didn't accept it.") {
        if (isAccessServiceEnabled(context)) until(SERVICE_WAIT_MS) { MyAccessibilityService.service != null }
        val service = MyAccessibilityService.service ?: AssistantRules.needsPermission("accessibility")
        if (send.resolveActivity(context.packageManager) == null) AssistantRules.missing("No clock app on the phone takes this.")
        val token = UUID.randomUUID().toString()
        val wait = PhoneActionActivity.Waiting()
        PhoneActionActivity.waiting[token] = wait
        try {
            runCatching { service.startActivity(PhoneActionActivity.intent(service, send, token)) }
            if (!wait.latch.await(LAUNCH_WAIT_MS, TimeUnit.MILLISECONDS)) failed(blocked)
            if (!wait.sent) failed(refused)
        } finally {
            PhoneActionActivity.waiting.remove(token)
        }
    }

    private fun nextAlarmAt(context: Context): Long? =
        context.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime

    private fun stamp(ms: Long): String =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

    fun clockState(context: Context): JSONObject = JSONObject().put("nextAlarm", nextAlarmAt(context)?.let(::stamp) ?: "none")

    private fun alarm(c: Ctx): Applied {
        val (hour, minute) = PhoneRules.time(c.str("time")) ?: AssistantRules.invalid("time must be HH:MM")
        val days = PhoneRules.days(c.optList("days")) ?: AssistantRules.invalid("days are mon to sun")
        val send = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, minute)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        c.optStr("label")?.let { send.putExtra(AlarmClock.EXTRA_MESSAGE, it) }
        if (days.isNotEmpty()) send.putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, ArrayList(days.map(PhoneRules::calendarDay)))
        val expected = PhoneRules.nextAlarm(ZonedDateTime.now(), hour, minute, days).toInstant().toEpochMilli()
        launch(c.context, send)
        fun minutes(ms: Long) = ms / 60_000L
        var next: Long? = null
        val seen = until(ALARM_WAIT_MS) {
            next = nextAlarmAt(c.context)
            next?.let { minutes(it) <= minutes(expected) } == true
        }
        if (!seen) failed("The clock app didn't set the alarm.")
        return Applied(null, jsonOf("alarm" to stamp(expected), "confirmed" to (minutes(next!!) == minutes(expected))))
    }

    private fun timer(c: Ctx): Applied {
        val seconds = c.int("seconds")
        if (seconds !in 1..PhoneRules.MAX_TIMER_SECONDS) AssistantRules.invalid("seconds must be 1 to ${PhoneRules.MAX_TIMER_SECONDS}")
        val send = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        c.optStr("label")?.let { send.putExtra(AlarmClock.EXTRA_MESSAGE, it) }
        launch(c.context, send)
        return Applied(null, jsonOf("seconds" to seconds))
    }

    private fun <T> allowed(block: () -> T): T = try {
        block()
    } catch (e: SecurityException) {
        AssistantRules.needsPermission(DND_ACCESS)
    }

    private fun needsDnd(context: Context) {
        if (!notifications(context).isNotificationPolicyAccessGranted) AssistantRules.needsPermission(DND_ACCESS)
    }

    private fun modeName(mode: Int) = MODES.entries.first { it.value == mode }.key

    private fun soundMode(c: Ctx): Applied {
        val name = c.str("mode").lowercase()
        val mode = MODES[name] ?: AssistantRules.invalid("mode is normal, vibrate or silent")
        val audio = audio(c.context)
        val before = audio.ringerMode
        val filter = notifications(c.context).currentInterruptionFilter
        if (mode == AudioManager.RINGER_MODE_SILENT || before == AudioManager.RINGER_MODE_SILENT) needsDnd(c.context)
        allowed { audio.ringerMode = mode }
        if (!until(CHANGE_WAIT_MS) { audio.ringerMode == mode }) failed("The phone didn't change the sound mode.")
        val tombstone = Tombstones.put(c.context, SOUND, JSONObject().put("mode", before).put("filter", filter).put("after", mode))
        return Applied(modeName(before), name, tombstone)
    }

    private fun restoreFilter(context: Context, filter: Int) {
        val manager = notifications(context)
        if (filter == NotificationManager.INTERRUPTION_FILTER_UNKNOWN || manager.currentInterruptionFilter == filter) return
        needsDnd(context)
        manager.setInterruptionFilter(filter)
    }

    private fun conflict(): Nothing = AssistantRules.refuse(AssistantRules.Code.CONFLICT, AssistantRules.Messages.CONFLICT)

    private fun restoreSound(c: Ctx, data: JSONObject): Any {
        val audio = audio(c.context)
        if (audio.ringerMode != data.getInt("after")) conflict()
        val mode = data.getInt("mode")
        allowed {
            audio.ringerMode = mode
            restoreFilter(c.context, data.getInt("filter"))
        }
        return modeName(mode)
    }

    private fun minVolume(audio: AudioManager, stream: Int) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) audio.getStreamMinVolume(stream) else 0

    private fun volume(c: Ctx): Applied {
        val name = c.str("stream").lowercase()
        val stream = STREAMS[name] ?: AssistantRules.invalid("stream is media, ring or alarm")
        val percent = c.int("percent")
        if (percent !in 0..100) AssistantRules.invalid("percent must be 0 to 100")
        val audio = audio(c.context)
        if (audio.isVolumeFixed) failed("This phone's volume is fixed.")
        val max = audio.getStreamMaxVolume(stream)
        val index = PhoneRules.volumeIndex(percent, minVolume(audio, stream), max)
        val before = audio.getStreamVolume(stream)
        val mode = audio.ringerMode
        val filter = notifications(c.context).currentInterruptionFilter
        allowed { audio.setStreamVolume(stream, index, 0) }
        if (!until(CHANGE_WAIT_MS) { audio.getStreamVolume(stream) == index }) failed("The phone didn't change the volume.")
        val tombstone = Tombstones.put(c.context, VOLUME, JSONObject().put("stream", name).put("volume", before).put("after", index)
            .put("mode", mode).put("filter", filter))
        return Applied(PhoneRules.volumePercent(before, max), PhoneRules.volumePercent(index, max), tombstone)
    }

    private fun restoreVolume(c: Ctx, data: JSONObject): Any {
        val stream = STREAMS.getValue(data.getString("stream"))
        val audio = audio(c.context)
        if (audio.getStreamVolume(stream) != data.getInt("after")) conflict()
        val before = data.getInt("volume")
        allowed {
            if (stream == AudioManager.STREAM_RING && audio.ringerMode != data.getInt("mode")) audio.ringerMode = data.getInt("mode")
            if (stream != AudioManager.STREAM_RING || data.getInt("mode") == AudioManager.RINGER_MODE_NORMAL) audio.setStreamVolume(stream, before, 0)
            if (stream == AudioManager.STREAM_RING) restoreFilter(c.context, data.getInt("filter"))
        }
        return PhoneRules.volumePercent(before, audio.getStreamMaxVolume(stream))
    }

    private fun systemSetting(name: String, fallback: Int): Int {
        val res = Resources.getSystem()
        val id = res.getIdentifier(name, "integer", "android")
        return if (id == 0) fallback else runCatching { res.getInteger(id) }.getOrDefault(fallback)
    }

    private fun minBrightness() = systemSetting("config_screenBrightnessSettingMinimum", 1)
    private fun maxBrightness() = systemSetting("config_screenBrightnessSettingMaximum", 255)

    private fun brightnessMode(context: Context) =
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)

    private fun brightnessLevel(context: Context) =
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, minBrightness())

    private fun writeBrightness(context: Context, mode: Int, level: Int?) {
        if (!Settings.System.canWrite(context)) AssistantRules.needsPermission(SYSTEM_SETTINGS)
        val resolver = context.contentResolver
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, mode)
        if (level != null) Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, level)
    }

    private fun brightnessName(mode: Int, level: Int): Any =
        if (mode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) "auto" else PhoneRules.brightnessPercent(level, minBrightness(), maxBrightness())

    private fun brightness(c: Ctx): Applied {
        val raw = c.str("percent").trim().lowercase()
        val percent = if (raw == "auto") null else raw.toIntOrNull()?.takeIf { it in 0..100 }
            ?: AssistantRules.invalid("percent is 0 to 100, or auto")
        val beforeMode = brightnessMode(c.context)
        val beforeLevel = brightnessLevel(c.context)
        val mode = if (percent == null) Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC else Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        val level = percent?.let { PhoneRules.brightnessLevel(it, minBrightness(), maxBrightness()) }
        writeBrightness(c.context, mode, level)
        if (brightnessMode(c.context) != mode || (level != null && brightnessLevel(c.context) != level)) failed("The phone didn't change the brightness.")
        val tombstone = Tombstones.put(c.context, BRIGHTNESS, JSONObject().put("mode", beforeMode).put("level", beforeLevel)
            .put("afterMode", mode).put("afterLevel", level ?: JSONObject.NULL))
        return Applied(brightnessName(beforeMode, beforeLevel), percent ?: "auto", tombstone)
    }

    private fun restoreBrightness(c: Ctx, data: JSONObject): Any {
        val changed = brightnessMode(c.context) != data.getInt("afterMode") ||
            (!data.isNull("afterLevel") && brightnessLevel(c.context) != data.getInt("afterLevel"))
        if (changed) conflict()
        writeBrightness(c.context, data.getInt("mode"), data.getInt("level"))
        return brightnessName(data.getInt("mode"), data.getInt("level"))
    }

    private fun torch(c: Ctx): Applied {
        val on = c.bool("on")
        val cameras = c.context.getSystemService(CameraManager::class.java)
        val withFlash = runCatching {
            cameras.cameraIdList.filter { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        }.getOrDefault(emptyList())
        val id = withFlash.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }
            ?: withFlash.firstOrNull() ?: AssistantRules.missing("This phone has no torch.")
        runCatching { cameras.setTorchMode(id, on) }.onFailure { failed("The torch is busy: the camera may be in use.") }
        return Applied(null, on)
    }

    private fun filterOn(context: Context) = notifications(context).currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL

    private fun dnd(c: Ctx): Applied {
        val on = c.bool("on")
        needsDnd(c.context)
        val manager = notifications(c.context)
        val before = manager.currentInterruptionFilter
        val wasOn = filterOn(c.context)
        if (wasOn != on) {
            manager.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL)
            if (!until(CHANGE_WAIT_MS) { filterOn(c.context) == on }) failed("The phone didn't change Do Not Disturb.")
        }
        val tombstone = Tombstones.put(c.context, DND, JSONObject().put("filter", before).put("after", on))
        return Applied(wasOn, on, tombstone)
    }

    private fun restoreDnd(c: Ctx, data: JSONObject): Any {
        if (filterOn(c.context) != data.getBoolean("after")) conflict()
        val before = data.getInt("filter")
        needsDnd(c.context)
        restoreFilter(c.context, before)
        return before != NotificationManager.INTERRUPTION_FILTER_ALL
    }
}
