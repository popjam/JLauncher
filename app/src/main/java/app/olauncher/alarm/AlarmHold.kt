package app.olauncher.alarm

import android.app.KeyguardManager
import android.content.Context
import android.nfc.NfcAdapter
import android.os.PowerManager
import app.olauncher.helper.MyAccessibilityService

internal object AlarmHold {

    enum class Errand { NFC, UNLOCK }

    private const val ERRAND_MS = 60_000L
    private const val SETTINGS = "com.android.settings"
    private const val SYSTEM_UI = "com.android.systemui"
    private val EMERGENCY = setOf("com.android.phone", "com.android.server.telecom", "com.android.emergency", "com.google.android.apps.safetyhub")

    private var errand: Errand? = null
    private var errandEnds = 0L

    fun allow(kind: Errand) {
        errand = kind
        errandEnds = AlarmStore.now() + ERRAND_MS
    }

    fun back() {
        errand = null
    }

    fun returns(rings: Boolean, inFront: Boolean, screenOn: Boolean, inCall: Boolean, onErrand: Boolean, app: String?): Boolean =
        rings && !inFront && screenOn && !inCall && !onErrand && app !in EMERGENCY

    fun errandGoesOn(kind: Errand?, msLeft: Long, done: Boolean, app: String?, own: String): Boolean = when {
        kind == null || msLeft <= 0 || done -> false
        kind == Errand.UNLOCK -> true
        else -> app == null || app == SETTINGS || app == SYSTEM_UI || app == own
    }

    fun due(c: Context, run: AlarmRun): Boolean {
        if (!run.rings || AlarmActivity.inFront) return false
        val app = runCatching { MyAccessibilityService.service?.rootInActiveWindow?.packageName?.toString() }.getOrNull()
        val done = when (errand) {
            Errand.NFC -> NfcAdapter.getDefaultAdapter(c)?.isEnabled != false
            Errand.UNLOCK -> !c.getSystemService(KeyguardManager::class.java).isKeyguardLocked
            null -> true
        }
        return returns(true, false, c.getSystemService(PowerManager::class.java).isInteractive, AlarmPhone.inCall(c),
            errandGoesOn(errand, errandEnds - AlarmStore.now(), done, app, c.packageName), app)
    }

    fun homeShown(c: Context) {
        if (AlarmRunner.run(c)?.rings != true || AlarmPhone.inCall(c) || !c.getSystemService(PowerManager::class.java).isInteractive) return
        back()
        runCatching { c.startActivity(AlarmActivity.intent(c)) }
    }
}
