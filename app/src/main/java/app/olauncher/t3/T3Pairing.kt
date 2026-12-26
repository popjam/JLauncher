package app.olauncher.t3

import android.content.Context
import android.os.Build
import app.olauncher.helper.CrashLog
import app.olauncher.helper.Reach

/** Signing in: the pairing link T3 Mod's QR holds (`t3jl://pair?url=<base>&code=<code>`) traded for this phone's token */
object T3Pairing {

    sealed class Result {
        object Ok : Result()
        object BadLink : Result()
        class Failed(val message: String) : Result()
    }

    /** Pairs with the server in [text] (a scanned or pasted link). Blocks: call off the main thread. */
    fun pair(context: Context, text: String): Result {
        val app = context.applicationContext
        val (url, code) = runCatching { T3Api.parsePairing(text) }.getOrNull() ?: return Result.BadLink
        return try {
            val token = T3Api(url).pair(code, Build.MODEL ?: "Phone")
            val store = T3Store(app)
            T3Usage.clear(app)
            store.server = url
            store.token = token
            Reach.serverAnswered()
            store.fcmSent = null
            T3Push.register(app)
            T3Sync.refresh(app, force = true)
            Result.Ok
        } catch (e: T3Failure) {
            Result.Failed(e.message ?: "")
        } catch (e: Exception) {
            // A reply that isn't the phone API's JSON (a wrong address answering) must not take the launcher down
            CrashLog.record(e, fatal = false)
            Result.Failed(e.message ?: e.javaClass.simpleName)
        }
    }
}
