package app.olauncher.helper

import android.content.Context
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.provider.DocumentsContract
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

internal object DriveListing {

    private const val SETTLE_MS = 300L

    class Doc(val id: String, val size: Long)

    fun find(context: Context, tree: Uri, parentId: String, name: String, limitMs: Long, askAgain: Boolean): FreshLook.Result<Doc> {
        val resolver = context.contentResolver
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, parentId)
        val changes = Semaphore(0)
        val thread = HandlerThread("drive-listing").apply { start() }
        val observer = object : ContentObserver(Handler(thread.looper)) {
            override fun onChange(selfChange: Boolean) = changes.release()
        }
        var open: Cursor? = null
        fun close() {
            open?.let { cursor ->
                runCatching { cursor.unregisterContentObserver(observer) }
                runCatching { cursor.close() }
            }
            open = null
        }
        try {
            return FreshLook(
                now = SystemClock::elapsedRealtime,
                list = {
                    runCatching {
                        resolver.query(children, COLUMNS, null, null, null)?.let { cursor ->
                            close()
                            open = cursor
                            changes.drainPermits()
                            cursor.registerContentObserver(observer)
                            FreshLook.Listing(read(cursor, name), cursor.extras?.getBoolean(DocumentsContract.EXTRA_LOADING, false) == true)
                        }
                    }.getOrNull()
                },
                refresh = { listOf(children, parent).forEach { runCatching { resolver.refresh(it, null, null) } } },
                pause = { ms ->
                    val settle = minOf(SETTLE_MS, ms)
                    Thread.sleep(settle)
                    changes.tryAcquire(ms - settle, TimeUnit.MILLISECONDS)
                },
            ).find(limitMs, askAgain)
        } finally {
            close()
            thread.quitSafely()
        }
    }

    private fun read(cursor: Cursor, name: String): Doc? {
        var found: Doc? = null
        while (cursor.moveToNext()) if (cursor.getString(1) == name) found = Doc(cursor.getString(0), if (cursor.isNull(2)) 0L else cursor.getLong(2))
        return found
    }

    private val COLUMNS = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_SIZE,
    )
}
