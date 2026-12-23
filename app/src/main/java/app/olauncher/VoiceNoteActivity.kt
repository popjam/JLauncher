package app.olauncher

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import app.olauncher.data.Prefs
import app.olauncher.helper.VoiceNotes
import app.olauncher.ui.MIC_REQUEST
import app.olauncher.ui.missingForRecording
import app.olauncher.ui.showRecorder
import java.time.LocalDate

class VoiceNoteActivity : AppCompatActivity() {

    companion object {
        var showing = false
            private set
    }

    private var popup = false

    override fun attachBaseContext(context: Context) {
        val config = Configuration(context.resources.configuration)
        config.fontScale = Prefs(context).textSizeScale
        applyOverrideConfiguration(config)
        super.attachBaseContext(context)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppCompatDelegate.setDefaultNightMode(Prefs(this).appTheme)
        super.onCreate(savedInstanceState)
        val missing = missingForRecording(this)
        if (missing.isEmpty()) record() else requestPermissions(missing, MIC_REQUEST)
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        @Suppress("DEPRECATION")
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != MIC_REQUEST) return
        // The notification is only nice to have: the mic is what's needed
        if (VoiceNotes.canRecord(this)) record()
        else {
            Toast.makeText(this, R.string.voice_allow_mic, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun record() {
        if (popup) return
        popup = true
        showRecorder(this, lifecycle, LocalDate.now(), onClosed = {
            popup = false
            if (!isFinishing) finish()
        })
    }

    override fun onStart() {
        super.onStart()
        showing = true
    }

    override fun onStop() {
        showing = false
        super.onStop()
    }
}
