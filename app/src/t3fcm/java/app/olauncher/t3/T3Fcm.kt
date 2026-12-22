package app.olauncher.t3

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/** Push through Firebase Cloud Messaging (this build has google-services.json). */
object T3Fcm {
    fun available(context: Context) = runCatching { FirebaseApp.getApps(context).isNotEmpty() }.getOrDefault(false)

    /** This phone's push token, or null if Firebase can't give one */
    fun token(context: Context, onToken: (String?) -> Unit) {
        if (!available(context)) return onToken(null)
        runCatching {
            FirebaseMessaging.getInstance().token.addOnCompleteListener { task -> onToken(if (task.isSuccessful) task.result else null) }
        }.onFailure { onToken(null) }
    }

    fun renewToken(context: Context, onToken: (String?) -> Unit) {
        if (!available(context)) return onToken(null)
        runCatching {
            FirebaseMessaging.getInstance().deleteToken().addOnCompleteListener { token(context, onToken) }
        }.onFailure { onToken(null) }
    }
}

/** Data messages from T3 Mod (no notification block: [T3Push] builds the notification) */
class T3MessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) =
        T3Push.onMessage(applicationContext, message.data, message.priority, message.originalPriority, message.sentTime)
    override fun onNewToken(token: String) = T3Push.onNewToken(applicationContext, token)
}
