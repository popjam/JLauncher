package app.olauncher.t3

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder

/** Push isn't set up in this build (no google-services.json): nothing arrives and no token is sent. See app/build.gradle. */
object T3Fcm {
    @Suppress("UNUSED_PARAMETER")
    fun available(context: Context) = false

    @Suppress("UNUSED_PARAMETER")
    fun token(context: Context, onToken: (String?) -> Unit) = onToken(null)

    @Suppress("UNUSED_PARAMETER")
    fun renewToken(context: Context, onToken: (String?) -> Unit) = onToken(null)
}

/** Stands in for the Firebase service the manifest names, so a build without Firebase has the same manifest */
class T3MessagingService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
}
