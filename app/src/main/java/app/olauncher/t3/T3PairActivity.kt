package app.olauncher.t3

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import app.olauncher.R
import kotlin.concurrent.thread

/**
 * Signs in from a pairing link opened by another app (`t3jl://pair?url=…&code=…`): scanning T3 Mod's QR with the phone's
 * camera app opens it. No screen of its own.
 */
class T3PairActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val link = intent?.dataString
        val app = applicationContext
        if (link == null) return finish()
        thread(name = "t3-pair-link") {
            val message = when (val result = T3Pairing.pair(app, link)) {
                T3Pairing.Result.Ok -> app.getString(R.string.t3_signed_in)
                T3Pairing.Result.BadLink -> app.getString(R.string.t3_wrong_link)
                is T3Pairing.Result.Failed -> result.message.ifBlank { app.getString(R.string.t3_pairing_failed) }
            }
            runOnUiThread {
                Toast.makeText(app, message, Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }
}
