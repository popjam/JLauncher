package app.olauncher.t3

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import app.olauncher.R
import app.olauncher.ui.Mascot
import app.olauncher.ui.Sheet
import kotlin.concurrent.thread

/**
 * Signs in from a pairing link opened by another app (`t3jl://pair?url=…&code=…`): scanning T3 Mod's QR with the phone's
 * camera app opens it. A sheet names the server first, so a link from anywhere can't sign the phone in unasked; no other screen.
 */
class T3PairActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val link = intent?.dataString
        val app = applicationContext
        val server = link?.let { runCatching { T3Api.parsePairing(it) }.getOrNull() }?.first
        if (link == null || server == null) {
            if (link != null) Toast.makeText(app, R.string.t3_wrong_link, Toast.LENGTH_LONG).show()
            return finish()
        }
        val current = T3Store(app).takeIf { it.signedIn }?.server
        Sheet(this)
            .setMascot(Mascot.WARNING)
            .setTitle(R.string.t3_sign_in)
            .setMessage(listOfNotNull(hostOf(server), current?.let { getString(R.string.t3_replaces, hostOf(it)) }).joinToString("\n"))
            .setNegativeButton(R.string.cancel) { _, _ -> finish() }
            .setPositiveButton(R.string.t3_sign_in) { _, _ -> pair(link) }
            .setOnDismissListener { if (!pairing) finish() }
            .show()
    }

    private var pairing = false

    private fun hostOf(url: String) = runCatching { java.net.URI(url).let { u -> if (u.port > 0) "${u.host}:${u.port}" else u.host } }.getOrNull() ?: url

    private fun pair(link: String) {
        pairing = true
        val app = applicationContext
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
