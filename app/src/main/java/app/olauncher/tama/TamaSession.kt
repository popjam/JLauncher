package app.olauncher.tama

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.SecureRandom
import java.time.LocalDateTime
import java.util.Base64

/**
 * The two save slots in `filesDir/tama` (`save-a.tama`, `save-b.tama`): the desktop's scheme, each save
 * written whole to a temporary file, synced and renamed over its slot, with a rising sequence number
 * (odd ones in A, even in B), so a save cut short leaves the other slot whole.
 */
object TamaSaves {
    /** The main pet's folder, whichever core this process runs (the experimental one's Copy real pet reads it) */
    private const val MAIN_DIR = "tama"
    private val SLOTS = listOf("save-a.tama", "save-b.tama")

    /** A readable save: its bytes and when it was made */
    class Save(val bytes: ByteArray, val stamp: TamaRules.Stamp)

    /** What the slots hold: the readable saves, and whether any slot file was there at all */
    class Slots(val saves: List<Save>, val found: Boolean) {
        val newest: Save? get() = saves.maxByOrNull { it.stamp.sequence }
    }

    /** This process's save folder: `tama`, or `tama-exp` in the experimental process ([TamaCore]) */
    fun dir(context: Context) = File(context.filesDir, TamaCore.current.dir)

    /**
     * The main pet's slots, read-only (never written, never created): for Copy real pet in the experimental process.
     * Each is checked by this process's core, so a save its core can't read doesn't show.
     */
    fun readMain(context: Context): Slots = read(File(context.filesDir, MAIN_DIR))

    /** Changes whenever a slot is written: each slot's time and size */
    fun version(context: Context): String = SLOTS.joinToString("|") { name ->
        val file = File(dir(context), name)
        "${file.lastModified()}:${file.length()}"
    }

    /** A save's timestamp and sequence, or null when it doesn't decode */
    fun stamp(bytes: ByteArray): TamaRules.Stamp? {
        val out = DoubleArray(2)
        if (!TamaNative.check(bytes, out)) return null
        return TamaRules.Stamp(out[1].toLong(), out[0].toLong())
    }

    fun read(context: Context): Slots = read(dir(context))

    private fun read(dir: File): Slots {
        var found = false
        val saves = SLOTS.mapNotNull { name ->
            val file = File(dir, name)
            if (!file.isFile) return@mapNotNull null
            found = true
            val bytes = runCatching { file.readBytes() }.getOrNull() ?: return@mapNotNull null
            stamp(bytes)?.let { Save(bytes, it) }
        }
        return Slots(saves, found)
    }

    fun keepUnreadable(dir: File) {
        SLOTS.map { File(dir, it) }.filter { it.isFile }.forEach { file ->
            runCatching { file.copyTo(File(dir, "${file.name}.unreadable"), overwrite = true) }
        }
    }

    /** Writes [bytes] into the slot for [sequence]; false when it couldn't */
    fun write(context: Context, bytes: ByteArray, sequence: Long): Boolean = writeSlot(context, SLOTS[TamaRules.slot(sequence)], bytes)

    /** Writes [bytes] into both slots (a restored pet), so neither can bring back the one before */
    fun writeBoth(context: Context, bytes: ByteArray): Boolean = SLOTS.all { writeSlot(context, it, bytes) }

    private fun writeSlot(context: Context, name: String, bytes: ByteArray): Boolean = runCatching {
        val dir = dir(context)
        dir.mkdirs()
        val target = File(dir, name)
        val temporary = File(dir, "$name.tmp")
        FileOutputStream(temporary).use { out ->
            out.write(bytes)
            out.flush()
            out.fd.sync()
        }
        if (!temporary.renameTo(target)) throw java.io.IOException("rename failed")
        true
    }.getOrDefault(false)
}

/**
 * The live pet (one per process, driven only by the Play page and its tools pages on the main thread) and what's read about
 * it elsewhere. Saves on every button action, every 30 s and when the page stops. An unreadable save
 * blocks play ([blocked]): the files are kept and nothing is saved until Reset or Import.
 */
object TamaSession {

    /** Why play is blocked */
    enum class Block { UNREADABLE, TIME_OUT_OF_RANGE }

    private const val AUTOSAVE_SECONDS = 30.0
    private const val BACKUP_GAP_MS = 15 * 60_000L

    // Written on the main thread, read by [snapshot] off it
    @Volatile
    var loaded = false
        private set
    @Volatile
    var blocked: Block? = null
        private set
    private var sequence = 0L
    private var sinceSave = 0.0

    /** When the page stopped (wall clock, ms), for the time away; 0 while it's showing */
    @Volatile
    private var stoppedAt = 0L
    private var lastBackupRequest = 0L

    /** What background readers see of the live pet, refreshed with every save */
    @Volatile
    private var live: TamaSnapshot? = null

    private val random = SecureRandom()

    private fun now() = System.currentTimeMillis()

    /** How long no page has run the pet (ms; 0 while one does): a Tools page tells a new visit by it */
    fun idleMs(): Long = if (stoppedAt > 0) now() - stoppedAt else 0L

    /** How many pages hold the live pet (Play, Tools, Stats): two for a moment while one hands over to the other */
    private var holders = 0

    /**
     * A page that shows the pet is being built (beside the one shown, say) but isn't running it: loads it the
     * first time, so the page can draw it; its time counts as away until a page [start]s it
     */
    fun prepare(context: Context) {
        if (loaded) return
        load(context)
        loaded = true
        if (holders == 0) stoppedAt = now()
    }

    /**
     * A page running the pet (Play, Tools or Stats) is showing: the first time, loads the newest readable save
     * (caught up to now) or starts a new pet; after every page stopped, the time away catches up (an
     * activity on screen doesn't see it), unless [feedAway] is false (a file was being picked: paused time).
     */
    fun start(context: Context, feedAway: Boolean = true) {
        holders++
        if (!loaded) {
            load(context)
            loaded = true
        } else if (stoppedAt > 0 && blocked == null && feedAway) {
            val away = (now() - stoppedAt) / 1000.0
            if (away > 0) TamaNative.away(away)
        }
        stoppedAt = 0
        TamaNative.setSpeed(TamaOptions.speed(context).toDouble())
        TamaNative.invalidateFrame()
    }

    private fun load(context: Context) {
        val slots = TamaSaves.read(context)
        val newest = slots.newest
        when {
            newest != null -> when (TamaNative.load(newest.bytes, now().toDouble(), keepExperiments = false)) {
                TamaNative.LOAD_OK -> {
                    blocked = null
                    sequence = newest.stamp.sequence
                    refresh()
                }
                TamaNative.LOAD_TIME_OUT_OF_RANGE -> blocked = Block.TIME_OUT_OF_RANGE
                else -> blocked = Block.UNREADABLE
            }
            slots.found -> blocked = Block.UNREADABLE
            else -> {
                newPet(keepPlayer = false)
                blocked = null
                sequence = 0
                save(context)
            }
        }
    }

    /** A new egg asking for its date, time and name, offered the phone's */
    private fun newPet(keepPlayer: Boolean) {
        val now = LocalDateTime.now()
        TamaNative.newPet(random.nextInt(), keepPlayer, now.year, now.monthValue, now.dayOfMonth, now.hour, now.minute)
    }

    /** One frame's real time passed; saves when it's been a while */
    fun tick(context: Context, seconds: Double) {
        sinceSave += seconds
        if (sinceSave >= AUTOSAVE_SECONDS) save(context)
    }

    /** Saves the live pet into the next slot; false when blocked or it couldn't */
    fun save(context: Context): Boolean {
        sinceSave = 0.0
        if (blocked != null) return false
        val next = sequence + 1
        val bytes = TamaNative.encode(now().toDouble(), next.toDouble()) ?: return false
        if (!TamaSaves.write(context, bytes, next)) return false
        sequence = next
        refresh()
        inspected = null
        TamaLog.drain(context)
        return true
    }

    /**
     * A page running the pet stopped (left, or the screen locked): every button let go and saved; once no
     * page holds the pet, the time is noted for the time away
     */
    fun stop(context: Context) {
        holders = (holders - 1).coerceAtLeast(0)
        if (!loaded) return
        TamaNative.inputClear()
        save(context)
        if (holders > 0) return
        stoppedAt = now()
        requestBackup(context)
    }

    /** What [reset] and [import] did */
    enum class Result { OK, NOT_A_SAVE, NOT_SAVED }

    /**
     * Reset: a new egg, keeping all-time game records and the sound setting; both slots written.
     * [Result.NOT_SAVED] when they couldn't be (the egg is still played, and saved again as usual).
     */
    fun reset(context: Context): Result {
        newPet(keepPlayer = loaded && blocked == null)
        return writeNewPet(context, null)
    }

    /** Import: [bytes] become the live pet (caught up to now) and are written to both slots */
    fun import(context: Context, bytes: ByteArray): Result {
        val stamp = TamaSaves.stamp(bytes) ?: return Result.NOT_A_SAVE
        if (TamaNative.load(bytes, now().toDouble(), keepExperiments = true) != TamaNative.LOAD_OK) return Result.NOT_A_SAVE
        return writeNewPet(context, stamp.sequence)
    }

    /**
     * Load a snapshot (Tools › Saves): [bytes] become the live pet exactly as they were (no time passes
     * between the snapshot and now) and are written to both slots
     */
    fun loadSnapshot(context: Context, bytes: ByteArray): Result {
        val stamp = TamaSaves.stamp(bytes) ?: return Result.NOT_A_SAVE
        if (TamaNative.load(bytes, stamp.timestampMs.toDouble(), keepExperiments = true) != TamaNative.LOAD_OK) return Result.NOT_A_SAVE
        return writeNewPet(context, stamp.sequence)
    }

    /**
     * The live pet replaced: written to both slots with a sequence above every save on disk (a slot left
     * from a blocked load included), so neither slot can bring back the pet before
     */
    private fun writeNewPet(context: Context, imported: Long?): Result {
        if (blocked == Block.UNREADABLE && !TamaCore.isMain) TamaSaves.keepUnreadable(TamaSaves.dir(context))
        blocked = null
        loaded = true
        stoppedAt = 0
        sinceSave = 0.0
        val next = TamaRules.nextSequence(sequence, TamaSaves.read(context).newest?.stamp?.sequence, imported)
        sequence = next
        val bytes = TamaNative.encode(now().toDouble(), next.toDouble())
        val written = bytes != null && TamaSaves.writeBoth(context, bytes)
        refresh()
        inspected = null
        requestBackup(context, force = true)
        return if (written) Result.OK else Result.NOT_SAVED
    }

    /**
     * Copy real pet (the experimental process): the main pet's newest save becomes the live pet (caught up to now, the
     * experiment switches kept by the core) and is written to both slots; [Result.NOT_A_SAVE] when there's none or this
     * core can't read it, leaving the live pet as it was
     */
    fun copyMainPet(context: Context): Result {
        val newest = TamaSaves.readMain(context).newest ?: return Result.NOT_A_SAVE
        return import(context, newest.bytes)
    }

    /** The live pet as a `.tama` file's bytes (null when blocked) */
    fun export(): ByteArray? = if (blocked != null) null else TamaNative.encode(now().toDouble(), (sequence + 1).toDouble())

    private fun refresh() {
        val info = DoubleArray(TamaNative.infoCount())
        val records = IntArray(TamaNative.recordCount())
        TamaNative.info(info, records)
        live = TamaSnapshot(info, records)
    }

    /** A backup of the newest pet soon, at most every 15 minutes unless [force]d (import, reset) */
    private fun requestBackup(context: Context, force: Boolean = false) {
        // The experimental pet is never backed up
        if (!TamaCore.isMain) return
        val now = now()
        if (!force && now - lastBackupRequest < BACKUP_GAP_MS) return
        lastBackupRequest = now
        app.olauncher.data.BackupManager.requestSync(context)
    }

    /**
     * The pet's hint, game unlocks and best scores, safe off the main thread: the live pet's, as of its last
     * save, or else the newest readable save's, caught up to now (the live pet is never touched); null when
     * there's no readable pet
     */
    fun snapshot(context: Context): TamaSnapshot? {
        // The live pet while Play is showing; once it has stopped, the save it left, caught up to now
        if (loaded && blocked != null) return null
        if (loaded && stoppedAt == 0L) return live
        // Read again when a slot changes or a minute has passed (the pet's needs move with time)
        val key = TamaSaves.version(context)
        inspected?.let { (k, at, snap) -> if (k == key && now() - at < INSPECT_MS) return snap }
        val snap = runCatching {
            val newest = TamaSaves.read(context).newest ?: return@runCatching null
            val info = DoubleArray(TamaNative.infoCount())
            val records = IntArray(TamaNative.recordCount())
            if (!TamaNative.inspect(newest.bytes, now().toDouble(), info, records)) return@runCatching null
            TamaSnapshot(info, records)
        }.getOrNull()
        inspected = Triple(key, now(), snap)
        return snap
    }

    private const val INSPECT_MS = 60_000L

    @Volatile
    private var inspected: Triple<String, Long, TamaSnapshot?>? = null

    // --- Drive backup (BackupManager) ---

    /** The newest readable save for JLauncher's backup, or null when there's none */
    fun backup(context: Context): JSONObject? = runCatching {
        val newest = TamaSaves.read(context).newest ?: return null
        JSONObject()
            .put("save", Base64.getEncoder().encodeToString(newest.bytes))
            .put("timestamp", newest.stamp.timestampMs)
            .put("sequence", newest.stamp.sequence)
    }.getOrNull()

    /** Restores the backup's pet when it's newer than the phone's (by timestamp, then sequence); true when it did */
    fun restore(context: Context, json: JSONObject): Boolean = runCatching {
        val bytes = Base64.getDecoder().decode(json.getString("save"))
        val theirs = TamaSaves.stamp(bytes) ?: return false
        val ours = TamaSaves.read(context).newest?.stamp
        if (TamaRules.newer(ours, theirs) != theirs || theirs == ours) return false
        if (!TamaSaves.writeBoth(context, bytes)) return false
        // The live pet (if any) is replaced by the restored one the next time Play shows
        loaded = false
        blocked = null
        stoppedAt = 0
        live = null
        inspected = null
        true
    }.getOrDefault(false)
}

/** What's read about the pet off the main thread: [info] (TamaNative's INFO_ fields) and the best score of each game by its bit (0: none) */
class TamaSnapshot(val info: DoubleArray, val records: IntArray) {
    /** The life stage's number (core/care.h's Stage) */
    val stage: Int get() = info[TamaNative.INFO_STAGE].toInt()

    val hint: TamaRules.Hint get() = TamaRules.hint(info)

    /** Whether the game with [bit] is drawn for this life (none once the life has ended) */
    fun unlocked(bit: Int): Boolean = (info[TamaNative.INFO_UNLOCKED].toLong() shr bit) and 1L == 1L

    /** The best score ever in the game with [bit] (0: none yet) */
    fun best(bit: Int): Int = records.getOrElse(bit) { 0 }
}
