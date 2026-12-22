package app.olauncher.t3

import java.time.Instant
import java.time.OffsetDateTime

object AutoInstallRules {

    const val ON = "phone.autoInstall"
    const val IDLE_MINUTES = "phone.autoInstallIdleMinutes"
    const val BATTERY = "phone.autoInstallBattery"
    const val WIFI_ONLY = "phone.autoInstallWifiOnly"

    const val ALARM_SOON_MS = 20 * 60_000L
    const val MAX_DOWNLOADS = 3
    const val MAX_COMMITS = 2
    const val CHAT_WAIT_MS = 24 * 60 * 60_000L

    class Settings(val on: Boolean = true, val idleMinutes: Int = 15, val battery: Int = 30, val wifiOnly: Boolean = true)

    fun settings(server: T3ServerSettings?): Settings {
        val d = Settings()
        return Settings(
            on = T3ServerSettingsRules.valueOf(server, ON) as? Boolean ?: d.on,
            idleMinutes = T3ServerSettingsRules.intValue(server, IDLE_MINUTES, d.idleMinutes),
            battery = T3ServerSettingsRules.intValue(server, BATTERY, d.battery),
            wifiOnly = T3ServerSettingsRules.valueOf(server, WIFI_ONLY) as? Boolean ?: d.wifiOnly,
        )
    }

    enum class Blocker(val wire: String) {
        OFF("off"),
        NOT_ALLOWED("not-allowed"),
        IN_USE("in-use"),
        BATTERY("battery"),
        NETWORK("network"),
        CALL("call"),
        RECORDING("recording"),
        ALARM("alarm"),
        CLOCK("clock"),
        SENDING("sending"),
        WRITING("writing"),
    }

    data class Phone(
        val allowed: Boolean = true,
        val screenOn: Boolean = false,
        val screenOffMs: Long? = Long.MAX_VALUE,
        val battery: Int = 100,
        val charging: Boolean = false,
        val online: Boolean = true,
        val metered: Boolean = false,
        val inCall: Boolean = false,
        val recording: Boolean = false,
        val alarmSounding: Boolean = false,
        val nextAlarmInMs: Long? = null,
        val clockRunning: Boolean = false,
        val sending: Boolean = false,
        val unsentText: Boolean = false,
    )

    fun blocker(s: Settings, p: Phone): Blocker? = when {
        !s.on -> Blocker.OFF
        !p.allowed -> Blocker.NOT_ALLOWED
        p.screenOn || p.screenOffMs == null || p.screenOffMs < s.idleMinutes * 60_000L -> Blocker.IN_USE
        !p.charging && p.battery < s.battery -> Blocker.BATTERY
        !p.online || (s.wifiOnly && p.metered) -> Blocker.NETWORK
        p.inCall -> Blocker.CALL
        p.recording -> Blocker.RECORDING
        p.alarmSounding || (p.nextAlarmInMs != null && p.nextAlarmInMs in 0..ALARM_SOON_MS) -> Blocker.ALARM
        p.clockRunning -> Blocker.CLOCK
        p.sending -> Blocker.SENDING
        p.unsentText -> Blocker.WRITING
        else -> null
    }

    private val TIMING_CHANNELS = listOf("timer", "stopwatch")

    fun timing(ongoing: Boolean, fullScreen: Boolean, category: String?, channel: String?): Boolean =
        ongoing || fullScreen || category == "alarm" || category == "stopwatch" ||
            TIMING_CHANNELS.any { channel?.contains(it, ignoreCase = true) == true }

    enum class Offer(val wire: String) { INSTALL("install"), NONE("up-to-date"), UNTESTED("untested"), OLDER("older"), GAVE_UP("gave-up") }

    data class Tries(val sha: String = "", val downloads: Int = 0, val commits: Int = 0, val refused: Boolean = false) {
        fun of(sha: String) = if (this.sha == sha) this else Tries(sha)
    }

    fun offer(info: T3AppInfo?, installedSha: String, installedCommitAt: String?, tries: Tries): Offer = when {
        info == null || info.sha256 == installedSha -> Offer.NONE
        !info.tested -> Offer.UNTESTED
        isOlder(info.commitAt, installedCommitAt) -> Offer.OLDER
        tries.of(info.sha256).let { it.refused || it.downloads >= MAX_DOWNLOADS || it.commits >= MAX_COMMITS } -> Offer.GAVE_UP
        else -> Offer.INSTALL
    }

    fun isOlder(offered: String?, installed: String?): Boolean {
        val theirs = instant(offered) ?: return true
        val ours = instant(installed) ?: return false
        return theirs.isBefore(ours)
    }

    private fun instant(text: String?): Instant? = runCatching { OffsetDateTime.parse(text).toInstant() }.getOrNull()

    enum class Chat { WAITING, TOLD, FAILED }

    fun chatAfter(status: Int?): Chat = when (status) {
        null -> Chat.TOLD
        in 400..499 -> if (status == 408 || status == 429) Chat.WAITING else Chat.FAILED
        else -> Chat.WAITING
    }

    enum class Sheet { SHOW, SKIP, LATER }

    fun sheet(byItself: Boolean, chat: Chat, ageMs: Long): Sheet = when {
        !byItself || chat == Chat.FAILED -> Sheet.SHOW
        chat == Chat.TOLD -> Sheet.SKIP
        ageMs in 0 until CHAT_WAIT_MS -> Sheet.LATER
        else -> Sheet.SHOW
    }
}
