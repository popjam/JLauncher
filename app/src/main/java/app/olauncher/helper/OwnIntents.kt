package app.olauncher.helper

import android.content.Context
import android.content.Intent
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom

object OwnIntents {

    private const val EXTRA = "app.olauncher.own"
    private const val FILE = "own-intents"
    private const val BYTES = 32

    @Volatile private var kept: String? = null

    fun marked(context: Context, intent: Intent): Intent = intent.putExtra(EXTRA, secret(context))

    fun isOwn(context: Context, intent: Intent?): Boolean =
        matches(runCatching { intent?.getStringExtra(EXTRA) }.getOrNull(), secret(context))

    fun matches(given: String?, secret: String): Boolean =
        given != null && secret.isNotEmpty() && MessageDigest.isEqual(given.toByteArray(), secret.toByteArray())

    fun fresh(): String = ByteArray(BYTES).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    @Synchronized
    private fun secret(context: Context): String {
        kept?.let { return it }
        val file = File(context.applicationContext.noBackupFilesDir, FILE)
        val read = runCatching { file.readText() }.getOrNull()?.takeIf { it.length == BYTES * 2 }
        return (read ?: fresh().also { made ->
            val tmp = File(file.path + ".tmp")
            runCatching {
                tmp.writeText(made)
                tmp.renameTo(file)
            }
        }).also { kept = it }
    }
}
