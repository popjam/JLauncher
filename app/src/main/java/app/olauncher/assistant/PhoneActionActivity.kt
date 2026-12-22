package app.olauncher.assistant

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch

class PhoneActionActivity : Activity() {

    internal class Waiting {
        val latch = CountDownLatch(1)
        @Volatile var sent = false
    }

    companion object {
        private const val SEND = "send"
        private const val TOKEN = "token"
        internal val waiting = ConcurrentHashMap<String, Waiting>()

        internal fun intent(from: android.content.Context, send: Intent, token: String): Intent =
            Intent(from, PhoneActionActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(SEND, send)
                .putExtra(TOKEN, token)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val wait = waiting.remove(intent.getStringExtra(TOKEN).orEmpty())
        if (wait != null) {
            @Suppress("DEPRECATION")
            val send = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) intent.getParcelableExtra(SEND, Intent::class.java)
            else intent.getParcelableExtra(SEND)
            wait.sent = send != null && runCatching { startActivity(send) }.isSuccess
            wait.latch.countDown()
        }
        finish()
    }
}
