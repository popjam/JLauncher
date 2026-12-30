package app.olauncher.alarm

import android.content.Context
import android.content.Intent
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import app.olauncher.R
import app.olauncher.helper.showToast
import app.olauncher.ui.RowIcons
import app.olauncher.ui.Style

class AlarmSaveActivity : AppCompatActivity() {

    private val main = Handler(Looper.getMainLooper())
    private var camera: AlarmCamera? = null
    private var reading = false
    private var saved = false

    private val alarmId get() = intent.getStringExtra(ID).orEmpty()
    private val task get() = AlarmTask.of(intent.getStringExtra(TASK))

    override fun onResume() {
        super.onResume()
        if (AlarmStore.get(this, alarmId) == null) return finish()
        when (task) {
            AlarmTask.SCAN -> scan()
            AlarmTask.PHOTO -> photo()
            AlarmTask.TAG -> tag()
            else -> finish()
        }
    }

    override fun onPause() {
        camera?.stop()
        camera = null
        if (reading) runCatching { NfcAdapter.getDefaultAdapter(this)?.disableReaderMode(this) }
        reading = false
        super.onPause()
    }

    private fun keep(by: (Alarm) -> Alarm) {
        if (saved || isFinishing) return
        saved = true
        if (!AlarmStore.change(this, alarmId, by)) AlarmStore.refusal(this, alarmId)?.let { showToast(it) }
        finish()
    }

    private fun cameraGone() {
        showToast(getString(R.string.alarm_camera_failed))
        finish()
    }

    private fun AlarmKit.close() = button(getString(R.string.cancel), false) { finish() }

    private fun scan() = with(AlarmKit(this)) {
        val view = AlarmCamera(context, { frame -> CodeReader.read(frame)?.let { code -> main.post { keep { it.copy(code = code) } } } }) { cameraGone() }
        camera = view
        setContentView(page(column(text(getString(R.string.alarm_save_code), Style.TEXT_TITLE, bold = true), framed(view, 240, accent).gap(20)), close()))
    }

    private fun photo() = with(AlarmKit(this)) {
        val note = text("", Style.TEXT_BODY, Style.WARNING)
        var frame: GrayFrame? = null
        val view = AlarmCamera(context, { frame = it }) { cameraGone() }
        camera = view
        val shot = shutter {
            val now = frame ?: return@shutter
            val seen = PhotoMatch.shades(now.pixels, now.width, now.height)
            if (PhotoMatch.plain(seen)) note.text = getString(R.string.alarm_photo_plain) else keep { it.copy(photo = PhotoMatch.pack(seen)) }
        }
        setContentView(page(column(text(getString(R.string.alarm_save_photo), Style.TEXT_TITLE, bold = true), framed(view, 240, accent).gap(16), shot.gap(16), note.gap(10)), close()))
    }

    private fun tag() = with(AlarmKit(this)) {
        val nfc = NfcAdapter.getDefaultAdapter(context) ?: return@with run { showToast(getString(R.string.alarm_no_nfc)); finish() }
        val words = text(getString(if (nfc.isEnabled) R.string.alarm_save_tag else R.string.alarm_nfc_off), Style.TEXT_TITLE, bold = true)
        val on = button(getString(R.string.alarm_nfc_on), true) { runCatching { startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) } }
        on.visibility = if (nfc.isEnabled) View.GONE else View.VISIBLE
        setContentView(page(column(icon(RowIcons.WIFI, Style.LOCKDOWN_ON_DARK, 110), words.gap(22)), column(on, close())))
        if (!nfc.isEnabled) return@with
        reading = true
        nfc.enableReaderMode(this@AlarmSaveActivity, { t: Tag ->
            main.post { if (AlarmTasks.realTag(t.id)) keep { it.copy(tag = AlarmTags.word(t.id)) } else words.text = getString(R.string.alarm_tag_changes) }
        }, AlarmTags.FLAGS, null)
    }

    companion object {
        private const val ID = "id"
        private const val TASK = "task"

        fun intent(c: Context, id: String, task: AlarmTask): Intent = Intent(c, AlarmSaveActivity::class.java).putExtra(ID, id).putExtra(TASK, task.id)
    }
}
