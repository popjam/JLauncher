package app.olauncher.data

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import app.olauncher.helper.DeviceTime
import app.olauncher.helper.PowerRules
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Full app backup: every launcher setting (home apps, gestures, appearance, lockdown, ...) plus the
 * mood tracker data, in one JSON file.
 *
 * Settings are copied generically from SharedPreferences, so new settings are included without
 * changes here. Keys that only describe this device or session are listed in [EXCLUDED_KEYS].
 */
object BackupManager {

    const val BACKUP_FILE_NAME = "jlauncher_backup.json"
    private const val LEGACY_BACKUP_FILE_NAME = "jlauncher_mood.json"
    private const val VERSION = 2
    private const val SYNC_DELAY_MS = 2_000L
    private const val MUSIC_WAITING = "BACKUP_MUSIC_WAITING"
    private const val DAILY_SYNC_MS = 24 * 60 * 60 * 1000L

    // Backup bookkeeping, kept with the settings but never backed up themselves
    private const val LAST_SYNC = "BACKUP_LAST_SYNC"
    private const val SYNC_FAILED = "BACKUP_SYNC_FAILED"
    // "<folder>\n<document uri>": the file last written, reused so Drive's half-loaded listings can't make copies
    private const val BACKUP_DOC = "BACKUP_DOC"
    private const val BACKUP_FOLDER = "BACKUP_FOLDER"
    private const val STOPPED_TOLD = "BACKUP_STOPPED_TOLD"
    private const val STOPPED_AFTER_MS = 2 * DAILY_SYNC_MS
    private const val LISTING_WAIT_MS = 15_000L
    private const val LISTING_STEP_MS = 500L

    private val EXCLUDED_KEYS = setOf(
        LAST_SYNC,
        SYNC_FAILED,
        BACKUP_DOC,
        BACKUP_FOLDER,
        STOPPED_TOLD,
        MUSIC_WAITING,
        "FIRST_OPEN",                   // first-run setup state
        "LOCKDOWN_PASSWORD_PLAINTEXT",  // the password itself, kept only on the phone
        "LOCKDOWN_UNTIL_ELAPSED",       // timed lockdown's end by this phone's clock since it started (its wall clock end is kept)
        "LOCKDOWN_UNTIL_BOOT",
        // A wait to unlock is only for this phone
        "LOCKDOWN_WAIT_REQUESTED_AT",
        "LOCKDOWN_WAIT_REQUESTED_ELAPSED",
        "LOCKDOWN_WAIT_BOOT",
        "LOCKDOWN_GRAYSCALE_APPLIED",     // whether this phone's grayscale was turned on by lockdown
        "HOME_PAGE",                    // page currently shown on the home screen
        "LOCK_MODE",                    // depends on accessibility/admin being enabled on this phone
        "LOCK_MODE_PENDING",            // waiting on accessibility being enabled on this phone (before ACCESSIBILITY_ASKED_FOR)
        "ACCESSIBILITY_ASKED_FOR",      // the setting waiting on accessibility being enabled on this phone
        "SCREEN_TIME_LAST_UPDATED",
        "WEATHER_DATA",                 // cached forecast and location for this phone
        "WEATHER_LAST_UPDATED",
        "WEATHER_LATITUDE",
        "WEATHER_LONGITUDE",
        "WEATHER_PLACE",
        "USAGE_HISTORY_LAST_UPDATED",
        "LAUNCHER_RECREATE_TIMESTAMP",
    )

    /**
     * Backed up, but changing too often (every lockdown tick) to write the backup each time: picked up by
     * the next other change or the daily sync
     */
    val QUIET_KEYS = setOf(
        "LOCKDOWN_BREAK_POOL",
        "LOCKDOWN_ON_SINCE",
        "LOCKDOWN_LOG",
        "LOCKDOWN_BLOCKED_DAYS",
    )

    /** Whether a change to [key] writes the backup soon after */
    fun syncsOnChange(key: String?) = key !in EXCLUDED_KEYS && key !in QUIET_KEYS

    private val io = Executors.newSingleThreadScheduledExecutor()
    private var pendingSync: ScheduledFuture<*>? = null
    private var pendingMusic: ScheduledFuture<*>? = null
    @Volatile
    private var lastSyncedJson: String? = null
    private var settingsListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    // --- Building and restoring ---

    fun buildBackup(context: Context): JSONObject = JSONObject().apply {
        put("app", "JLauncher")
        put("version", VERSION)
        put("settings", settingsToJson(prefs(context)))
        put("mood", MoodStore(context).toBackupJson())
        // Everything else kept on the phone: purchases, music, places, sleep, steps and the like
        put("extras", JSONObject().apply {
            EXTRA_PREFS.forEach { name -> put(name, settingsToJson(extra(context, name))) }
        })
        // Tama's pet: the newest readable save
        app.olauncher.tama.TamaSession.backup(context)?.let { put("tama", it) }
    }

    /**
     * Restores a backup. Settings in the backup replace local ones (settings it doesn't contain are
     * left alone), and mood data is merged. Accepts older mood-only exports too.
     * Returns the number of mood days in the backup.
     */
    fun restore(context: Context, backup: JSONObject, keepSettings: Boolean = false): Int {
        backup.optJSONObject("settings")?.let { settings ->
            // During lockdown, settings the phone already has stay as they are, so a restore can't loosen it
            restoreSettings(prefs(context), if (keepSettings) onlyMissing(prefs(context), settings) else settings)
        }
        val mood = backup.optJSONObject("mood") ?: backup.takeIf { it.has("days") }
        val days = mood?.let { MoodStore(context).restoreFrom(it) } ?: 0
        // Histories fill in what the phone hasn't got, so restoring an older backup never loses newer data
        val summary = mutableListOf(context.resources.getQuantityString(app.olauncher.R.plurals.restored_days, days, days))
        backup.optJSONObject("extras")?.let { extras ->
            fun count(name: String, key: String): Int = runCatching {
                val value = extras.getJSONObject(name).getJSONObject(key).getString("value")
                if (value.trimStart().startsWith("[")) JSONArray(value).length() else JSONObject(value).length()
            }.getOrDefault(0)
            listOf(
                Triple("spending", "purchases", app.olauncher.R.plurals.restored_purchases),
                Triple("music", "days", app.olauncher.R.plurals.restored_music),
                Triple("sleep", "nights", app.olauncher.R.plurals.restored_sleep),
                Triple("social", "changes", app.olauncher.R.plurals.restored_places),
            ).forEach { (name, key, plural) ->
                val n = count(name, key)
                if (n > 0) summary += context.resources.getQuantityString(plural, n, n)
            }
        }
        context.getSharedPreferences(RESTORE_STATE, 0).edit().putString(RESTORE_SUMMARY, summary.joinToString("\n")).apply()
        backup.optJSONObject("extras")?.let { extras ->
            extras.keys().forEach { name ->
                if (name !in EXTRA_PREFS) return@forEach
                val prefs = extra(context, name)
                val missing = extras.optJSONObject(name)?.let { onlyMissing(prefs, it) } ?: return@forEach
                restoreSettings(prefs, missing)
            }
            app.olauncher.alarm.AlarmPlanner.restore(context)
            redoMigrations(context, extras)
            app.olauncher.helper.Arrangement.moveLists(context)
        }
        app.olauncher.helper.AutoStats.afterRestore(context)
        // Tama's pet comes back only when it's newer than the phone's
        backup.optJSONObject("tama")?.let { app.olauncher.tama.TamaSession.restore(context, it) }
        return days
    }

    /**
     * A backup from before the one place list (or the fixed shop names): what this phone made from
     * nothing before the restore is dropped, so the restored homes, work, places and rules are moved over.
     */
    private fun redoMigrations(context: Context, extras: JSONObject) {
        val places = extras.optJSONObject("places")
        val social = extras.optJSONObject("social")
        val oldPlaces = social?.keys()?.asSequence()?.any { it.endsWith("Ssid") } == true ||
            places?.keys()?.asSequence()?.any { it == "named" || it.startsWith("learned") } == true
        if (oldPlaces && places?.has(app.olauncher.helper.Places.ALL) != true) app.olauncher.helper.Places.redoMigration(context)
        val spending = extras.optJSONObject("spending")
        if (spending != null && !spending.has(app.olauncher.helper.Spending.NAMES_FIXED)) app.olauncher.helper.Spending.redoNameMigration(context)
    }

    /** The entries the phone doesn't have yet */
    internal fun onlyMissing(prefs: SharedPreferences, entries: JSONObject) =
        JSONObject().apply { entries.keys().forEach { key -> if (!prefs.contains(key)) put(key, entries.get(key)) } }

    /** When the backup was written, if it records it (older backups don't). */
    fun savedAt(backup: JSONObject): Long? = backup.optLong("savedAt").takeIf { it > 0 }

    fun read(context: Context, uri: Uri): JSONObject? = try {
        context.contentResolver.openInputStream(uri)?.use { JSONObject(it.readBytes().decodeToString()) }
    } catch (e: Exception) {
        e.printStackTrace()
        null
    }

    fun export(context: Context, uri: Uri): Boolean = try {
        val json = buildBackup(context).put("savedAt", System.currentTimeMillis()).toString(2)
        context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(json.toByteArray()) }
        true
    } catch (e: Exception) {
        e.printStackTrace()
        false
    }

    private fun settingsToJson(prefs: SharedPreferences) = JSONObject().apply {
        prefs.all.toSortedMap().forEach { (key, value) ->
            if (key in EXCLUDED_KEYS || value == null) return@forEach
            val entry = when (value) {
                is Boolean -> typed("boolean", value)
                is Int -> typed("int", value)
                is Long -> typed("long", value)
                is Float -> typed("float", value.toDouble())
                is String -> typed("string", value)
                is Set<*> -> typed("stringSet", JSONArray(value.filterIsInstance<String>().sorted()))
                else -> return@forEach
            }
            put(key, entry)
        }
    }

    private fun typed(type: String, value: Any) = JSONObject().put("type", type).put("value", value)

    private fun restoreSettings(prefs: SharedPreferences, settings: JSONObject) {
        val editor = prefs.edit()
        settings.keys().forEach { key ->
            if (key in EXCLUDED_KEYS) return@forEach
            val entry = settings.optJSONObject(key) ?: return@forEach
            try {
                when (entry.getString("type")) {
                    "boolean" -> editor.putBoolean(key, entry.getBoolean("value"))
                    "int" -> editor.putInt(key, entry.getInt("value"))
                    "long" -> editor.putLong(key, entry.getLong("value"))
                    "float" -> editor.putFloat(key, entry.getDouble("value").toFloat())
                    "string" -> editor.putString(key, entry.getString("value"))
                    "stringSet" -> {
                        val array = entry.getJSONArray("value")
                        editor.putStringSet(key, (0 until array.length()).map { array.getString(it) }.toSet())
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        // Synchronous, so the activity can be recreated with the restored values straight after
        editor.commit()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(Prefs.FILE_NAME, 0)

    private const val RESTORE_STATE = "restore_state"
    private const val RESTORE_SUMMARY = "summary"

    /** What the last restore brought back, once: shown after the app restarts with it */
    fun takeRestoreSummary(context: Context): String? {
        val prefs = context.getSharedPreferences(RESTORE_STATE, 0)
        val summary = prefs.getString(RESTORE_SUMMARY, null) ?: return null
        prefs.edit().remove(RESTORE_SUMMARY).apply()
        return summary
    }

    /** The other settings files backed up: histories JLauncher keeps itself, and the choices made on its pages */
    private val EXTRA_PREFS = listOf(
        "spending", "music", "social", "sleep", "steps", "phone_apps", "phone_habits", "auto_stats", "swipe_targets", "stats_home", "places", "people", "weather_days", "arrangement", "period_modes", "card_controls", "list_pages", app.olauncher.helper.ItemIcons.PREFS,
        app.olauncher.helper.HomeLooks.PREFS,
        app.olauncher.helper.RowNames.PREFS,
        app.olauncher.alarm.AlarmStore.PREFS,
        app.olauncher.helper.NotificationHistory.PREFS,
        app.olauncher.helper.JournalSummaries.NAME,
    )

    private fun extra(context: Context, name: String): SharedPreferences =
        if (name == app.olauncher.alarm.AlarmStore.PREFS) app.olauncher.alarm.AlarmStore.prefs(context) else context.getSharedPreferences(name, 0)

    // --- Backup folder ---

    fun backupFolder(context: Context): String =
        prefs(context).getString(BACKUP_FOLDER, null) ?: MoodStore(context).load().backupFolder

    fun setBackupFolder(context: Context, treeUri: Uri?) {
        if (treeUri == null) DeviceTime.keepFolder(context)
        prefs(context).edit().putString(BACKUP_FOLDER, treeUri?.toString().orEmpty()).remove(SYNC_FAILED).apply()
        MoodStore(context).update { it.backupFolder = treeUri?.toString().orEmpty() }
        lastSyncedJson = null
        requestSync(context)
    }

    private fun keepFolderLink(context: Context) {
        if (prefs(context).contains(BACKUP_FOLDER)) return
        val folder = MoodStore(context).load().backupFolder
        if (folder.isNotEmpty()) prefs(context).edit().putString(BACKUP_FOLDER, folder).apply()
    }

    private fun turnedOff(context: Context) = prefs(context).getString(BACKUP_FOLDER, null)?.isEmpty() == true

    internal fun stopped(hasFolder: Boolean, turnedOff: Boolean, unreadable: Boolean, failing: Boolean, lastSaved: Long, now: Long): Boolean =
        lastSaved > 0 && !turnedOff && (!hasFolder || unreadable || failing && now - lastSaved > STOPPED_AFTER_MS)

    fun hasStopped(context: Context): Boolean = stopped(backupFolder(context).isNotEmpty(), turnedOff(context),
        MoodStore(context).isUnreadable(), isFolderFailing(context), lastSaved(context), System.currentTimeMillis())

    fun stopTold(context: Context) = prefs(context).getLong(STOPPED_TOLD, 0L) == lastSaved(context)

    fun setStopTold(context: Context) = prefs(context).edit().putLong(STOPPED_TOLD, lastSaved(context)).apply()

    fun resumeIn(context: Context, treeUri: Uri): Boolean {
        if (backupFolder(context).isNotEmpty() || turnedOff(context) || lastSaved(context) == 0L || MoodStore(context).isUnreadable()) return false
        if (context.contentResolver.persistedUriPermissions.none { it.uri == treeUri && it.isWritePermission }) return false
        val backup = findBackupInFolder(context, treeUri)?.let { read(context, it) } ?: return false
        if (!covers(buildBackup(context), backup)) return false
        setBackupFolder(context, treeUri)
        return true
    }

    internal fun covers(local: JSONObject, backup: JSONObject): Boolean {
        fun days(from: JSONObject) = from.optJSONObject("mood")?.optJSONObject("days")?.keys()?.asSequence()?.toSet().orEmpty()
        fun stats(from: JSONObject) = from.optJSONObject("mood")?.optJSONArray("stats")
            ?.let { list -> (0 until list.length()).mapNotNull { list.optJSONObject(it)?.optString("id") }.toSet() }.orEmpty()
        fun kept(from: JSONObject, name: String, key: String): Int = runCatching {
            val value = from.getJSONObject("extras").getJSONObject(name).getJSONObject(key).getString("value")
            if (value.trimStart().startsWith("[")) JSONArray(value).length() else JSONObject(value).length()
        }.getOrDefault(0)
        return days(local).containsAll(days(backup)) && stats(local).containsAll(stats(backup)) &&
            listOf("spending" to "purchases", "music" to "days", "sleep" to "nights", "social" to "changes")
                .all { (name, key) -> kept(local, name, key) >= kept(backup, name, key) }
    }

    /** When the backup in the linked folder was last saved or found up to date; 0 if never */
    fun lastSaved(context: Context): Long = prefs(context).getLong(LAST_SYNC, 0L)

    /** True when a folder is linked but backups to it aren't working (access lost or the last write failed). */
    fun isFolderFailing(context: Context): Boolean {
        val folder = backupFolder(context)
        if (folder.isEmpty()) return false
        val uri = Uri.parse(folder)
        val hasAccess = context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
        return !hasAccess || prefs(context).getBoolean(SYNC_FAILED, false)
    }

    /** The backup file in a picked folder, if there is one (including the older mood-only name). */
    fun findBackupInFolder(context: Context, treeUri: Uri): Uri? {
        val end = android.os.SystemClock.elapsedRealtime() + LISTING_WAIT_MS
        var files = listFolderComplete(context, treeUri)
        while (files == null && android.os.SystemClock.elapsedRealtime() < end) {
            Thread.sleep(LISTING_STEP_MS)
            files = listFolderComplete(context, treeUri)
        }
        if (files == null) return null
        return (files[BACKUP_FILE_NAME] ?: files[LEGACY_BACKUP_FILE_NAME])
            ?.let { DocumentsContract.buildDocumentUriUsingTree(treeUri, it) }
    }

    private fun listFolderComplete(context: Context, treeUri: Uri): Map<String, String>? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri, DocumentsContract.getTreeDocumentId(treeUri)
        )
        return try {
            context.contentResolver.query(
                childrenUri,
                arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null
            )?.use { cursor ->
                val files = mutableMapOf<String, String>()
                while (cursor.moveToNext()) files[cursor.getString(1)] = cursor.getString(0)
                val loading = cursor.extras?.getBoolean(DocumentsContract.EXTRA_LOADING, false) == true
                if (loading && BACKUP_FILE_NAME !in files) null else files
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /** The backup file to write: the one written last time, else the folder's, else a new one (only when the folder's listing is complete) */
    private fun backupDoc(context: Context, prefs: SharedPreferences, folder: String, treeUri: Uri, reuse: Boolean): Uri {
        if (reuse) prefs.getString(BACKUP_DOC, null)?.split('\n')?.takeIf { it.size == 2 && it[0] == folder }
            ?.let { return Uri.parse(it[1]) }
        val files = listFolderComplete(context, treeUri) ?: throw IllegalStateException("Drive's listing isn't ready yet")
        val doc = files[BACKUP_FILE_NAME]?.let { DocumentsContract.buildDocumentUriUsingTree(treeUri, it) }
            ?: DocumentsContract.createDocument(
                context.contentResolver,
                DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri)),
                "application/json",
                BACKUP_FILE_NAME
            ) ?: throw IllegalStateException("Couldn't create the backup file")
        prefs.edit().putString(BACKUP_DOC, "$folder\n$doc").apply()
        return doc
    }

    /** Writes the backup to the linked folder shortly after changes. No-op outside the main process. */
    fun requestSync(context: Context) {
        val appContext = context.applicationContext
        if (!isMainProcess(appContext)) return
        synchronized(this) {
            pendingSync?.cancel(false)
            pendingSync = io.schedule({ syncNow(appContext) }, SYNC_DELAY_MS, TimeUnit.MILLISECONDS)
        }
    }

    fun requestMusicSync(context: Context) {
        val app = context.applicationContext
        if (Prefs(app).musicBackupMinutes <= 0) return requestSync(app)
        if (!isMainProcess(app)) return
        prefs(app).edit().putBoolean(MUSIC_WAITING, true).apply()
        scheduleMusic(app)
    }

    private fun scheduleMusic(app: Context) = synchronized(this) {
        if (pendingMusic?.isDone == false) return
        val delay = PowerRules.musicBackupInMs(Prefs(app).musicBackupMinutes, lastSaved(app), System.currentTimeMillis())
        pendingMusic = io.schedule({ if (musicWaits(app)) requestSync(app) }, delay, TimeUnit.MILLISECONDS)
    }

    private fun musicWaits(context: Context) = prefs(context).getBoolean(MUSIC_WAITING, false)

    fun musicBackupChanged(context: Context) {
        val app = context.applicationContext
        synchronized(this) {
            pendingMusic?.cancel(false)
            pendingMusic = null
        }
        if (musicWaits(app)) scheduleMusic(app)
    }

    fun syncIfStale(context: Context) {
        if (musicWaits(context) && isMainProcess(context)) scheduleMusic(context.applicationContext)
        if (System.currentTimeMillis() - prefs(context).getLong(LAST_SYNC, 0L) >= DAILY_SYNC_MS)
            requestSync(context)
    }

    internal fun withSavedAt(json: String, at: Long): String =
        if (json.endsWith("\n}")) json.removeSuffix("\n}") + ",\n  \"savedAt\": $at\n}"
        else JSONObject(json).put("savedAt", at).toString(2)

    private fun syncNow(context: Context) {
        val prefs = prefs(context)
        val music = musicWaits(context)
        if (music) prefs.edit().remove(MUSIC_WAITING).apply()
        val folder = backupFolder(context)
        if (folder.isEmpty()) return
        try {
            check(!MoodStore(context).isUnreadable()) { "The stats can't be read" }
            val json = buildBackup(context).toString(2)
            if (json != lastSyncedJson) {
                val treeUri = Uri.parse(folder)
                val bytes = withSavedAt(json, System.currentTimeMillis()).toByteArray()
                fun write(doc: Uri) = (context.contentResolver.openOutputStream(doc, "wt")
                    ?: throw IllegalStateException("Couldn't open the backup file")).use { it.write(bytes) }
                try {
                    write(backupDoc(context, prefs, folder, treeUri, reuse = true))
                } catch (e: Exception) {
                    // The remembered file was deleted or moved: find it (or make it) again
                    prefs.edit().remove(BACKUP_DOC).apply()
                    write(backupDoc(context, prefs, folder, treeUri, reuse = false))
                }
                lastSyncedJson = json
            }
            prefs.edit().putLong(LAST_SYNC, System.currentTimeMillis()).remove(SYNC_FAILED).apply()
        } catch (e: Exception) {
            e.printStackTrace()
            prefs.edit().putBoolean(SYNC_FAILED, true).apply()
            if (music) prefs.edit().putBoolean(MUSIC_WAITING, true).apply()
        }
    }

    /** Keeps the backup folder up to date whenever a setting changes. Call once from the launcher. */
    fun watchSettings(context: Context) {
        if (settingsListener != null) return
        val appContext = context.applicationContext
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (syncsOnChange(key)) requestSync(appContext)
        }
        settingsListener = listener
        prefs(appContext).registerOnSharedPreferenceChangeListener(listener)
        io.execute { runCatching { keepFolderLink(appContext) } }
    }

    private fun isMainProcess(context: Context): Boolean {
        val name = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) Application.getProcessName()
        else try {
            File("/proc/self/cmdline").readText().trim('\u0000', ' ')
        } catch (e: Exception) {
            context.packageName
        }
        return name == context.packageName
    }
}
