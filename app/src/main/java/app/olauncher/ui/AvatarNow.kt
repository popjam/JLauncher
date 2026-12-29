package app.olauncher.ui

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.core.content.ContextCompat
import app.olauncher.helper.Bedtime
import app.olauncher.helper.Away
import app.olauncher.helper.MusicNow
import app.olauncher.helper.Reach
import app.olauncher.helper.ScreenToday
import app.olauncher.helper.appUsagePermissionGranted
import app.olauncher.t3.AssistantChat
import app.olauncher.t3.AssistantState
import app.olauncher.t3.Avatar
import app.olauncher.t3.AvatarMixStore
import app.olauncher.t3.OffPhoneStore
import app.olauncher.t3.PhoneNow
import app.olauncher.t3.Portrait
import app.olauncher.t3.T3Assistant
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3Avatars
import app.olauncher.t3.T3Moods
import app.olauncher.t3.T3Signals
import java.time.LocalTime

object AvatarNow {

    private const val LOCKED = "locked"
    const val BEDTIME = "bedtime"

    fun name(context: Context, now: Long = System.currentTimeMillis()): String? {
        val chat = T3AssistantStore.chat(context) ?: return null
        return T3Moods.avatarName(chat.faceSchedule, chat.avatar, now)
    }

    internal fun avatar(context: Context): Avatar? {
        if (!HomeDrawing.available(context)) return null
        return name(context)?.let { T3Avatars.get(context, it) }
    }

    fun phone(context: Context, listening: Boolean = false): PhoneNow {
        val battery = runCatching {
            ContextCompat.registerReceiver(context.applicationContext, null, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        }.getOrNull()
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val charging = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val used = if (!context.appUsagePermissionGranted()) null else ScreenToday.ms(context)
        val time = LocalTime.now()
        return PhoneNow(time.hour * 60 + time.minute, T3Gate.assistantShut(context), listening, Bedtime.on(), charging, MusicNow.on(context),
            if (level >= 0 && scale > 0) level * 100 / scale else null, used?.let { (it / 60_000L).toInt() }, away(context),
            used?.let { OffPhoneStore.moodMinutes(context, it) })
    }

    private fun away(context: Context): String? {
        val gone = Reach.away(context) ?: Away.COMPUTER.takeIf {
            T3Assistant.availabilityNow(T3AssistantStore.chat(context), System.currentTimeMillis()) == "offline"
        }
        return Reach.words(context, gone)
    }

    private class Look(val chat: AssistantChat, val avatar: Avatar, val signs: Avatar?, val phone: PhoneNow, val server: Map<String, AssistantState>) {
        fun portrait() = T3Moods.pick(chat.moods, avatar, signs, phone, server)
        fun moods() = T3Moods.on(chat.moods, avatar, signs, phone, server)
    }

    private fun look(context: Context, listening: Boolean): Look? {
        val avatar = avatar(context) ?: return null
        val chat: AssistantChat = T3AssistantStore.chat(context) ?: return null
        val now = System.currentTimeMillis()
        val phone = phone(context, listening)
        return Look(chat, avatar, T3Avatars.get(context, Avatar.SIGNS), phone,
            T3Moods.serverOn(T3AssistantStore.states(context, now), now, T3AssistantStore.statesRead(context).at, if (phone.away != null) "offline" else T3Assistant.availabilityNow(chat, now)))
    }

    fun portrait(context: Context, listening: Boolean = false): Portrait? = look(context, listening)?.let {
        T3Signals.report(context, it.chat, it.phone)
        it.portrait()
    }

    fun moods(context: Context): Set<String> = look(context, listening = false)?.moods().orEmpty()

    fun awake(context: Context): Portrait? = look(context, listening = false)?.let { look ->
        T3Moods.pick(look.chat.moods.filter { it.name != BEDTIME }, look.avatar, look.signs, look.phone, look.server)
    }

    var told = false

    private fun locked(look: Look): Portrait? = look.avatar.moods[LOCKED]?.let { Portrait(it, null, LOCKED, null) }
        ?: look.signs?.moods?.get(LOCKED)?.let { sign -> look.avatar.moods[T3Moods.NORMAL]?.let { Portrait(it, sign, LOCKED, null) } }

    fun onHome(context: Context): Portrait? {
        val look = look(context, listening = false) ?: return null
        T3Signals.report(context, look.chat, look.phone)
        if (told) locked(look)?.let { return it }
        val mix = AvatarMixStore.now(context) { look.moods() } ?: return look.portrait()
        return Portrait(mix.drawing, null, null, null, mixed = true)
    }

    fun report(context: Context) {
        val chat = T3AssistantStore.chat(context) ?: return
        if (T3Moods.watchesMusic(chat.moods)) T3Signals.report(context, chat, phone(context), retry = true)
    }

    fun needsScreenTime(context: Context): Boolean =
        avatar(context) != null && T3AssistantStore.chat(context)?.let { T3Moods.watchesScreen(it.moods) } == true
}
