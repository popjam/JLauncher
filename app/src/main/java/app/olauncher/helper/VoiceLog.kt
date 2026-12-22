package app.olauncher.helper

import android.content.Context
import android.os.Build
import android.provider.Settings
import android.speech.SpeechRecognizer
import org.json.JSONArray
import org.json.JSONObject

object VoiceLog {

    private const val KEY = "log"
    private const val KEPT = 20

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("voice_log", Context.MODE_PRIVATE)

    private fun entries(context: Context) = runCatching { JSONArray(prefs(context).getString(KEY, "[]")) }.getOrDefault(JSONArray())

    fun add(context: Context, lengthMs: Long, heard: LiveDictation?, live: Boolean, worked: Boolean, waitMs: Long) {
        val entry = JSONObject().put("at", System.currentTimeMillis()).put("seconds", lengthMs / 1000)
            .put("how", if (live) "live" else "recording").put("worked", worked).put("waitMs", waitMs)
        if (heard != null) {
            entry.put("sessions", heard.sessions).put("engine", heard.engine)
            heard.why?.let { entry.put("why", it) }
        }
        val old = entries(context)
        val all = JSONArray().put(entry)
        for (i in 0 until minOf(old.length(), KEPT - 1)) all.put(old.get(i))
        prefs(context).edit().putString(KEY, all.toString()).apply()
    }

    fun state(context: Context): JSONObject = JSONObject()
        .put("android", Build.VERSION.SDK_INT)
        .put("onPhone", Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context))
        .put("service", Settings.Secure.getString(context.contentResolver, "voice_recognition_service").orEmpty().substringBefore('/'))
        .put("recordings", entries(context))
}
