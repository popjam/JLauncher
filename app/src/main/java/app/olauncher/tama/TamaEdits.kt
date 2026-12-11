package app.olauncher.tama

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import app.olauncher.data.BackupManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * The Editor's edits to Tama's sprites, animation clips and sounds, kept on the phone and shown on the live
 * pet ([TamaOverrides]).
 *
 * - The built-in resources come with the app (`tama_editor/editor.json`, made from the tama checkout by
 *   Gradle's exportTamaEditor task, with what the game uses).
 * - Each edit is the whole changed thing (`files/tama_edits/edits.json`): an edited or new sprite, clip or
 *   sound, or a deleted/renamed one with what replaces it for the game. Reverting drops the edit.
 * - [apply] pushes every edit into the core; it reads only the edits file, so it is cheap when the
 *   process starts.
 * - A few minutes after editing stops, the edits are written out as `sprites.json`, `animations.json` and
 *   `sounds.json` entries ([export]): to `tama-edits/` in JLauncher's backup folder (the Drive folder picked
 *   for backups), or to the app's own files folder when none is picked. An agent merges them into
 *   `~/tama/resources` only when asked.
 */
object TamaEdits {

    enum class Kind(val key: String) { SPRITE("sprite"), CLIP("clip"), SOUND("sound") }

    /** One edit: [data] is the whole thing as its JSON file keeps it (null when deleted) */
    class Edit(
        val kind: Kind,
        val name: String,
        var data: JSONObject?,
        /** Not one of the built-in ones (made in the Editor, or a renamed copy) */
        val created: Boolean,
        /** Deleted (or renamed away); [replacement] is what the game shows instead */
        var deleted: Boolean = false,
        var replacement: String? = null,
        var replacementData: JSONObject? = null,
        /** A renamed copy's old name */
        var from: String? = null,
        /** Sounds: the id the core plays it by (1 + its place in sounds.json); 0 for new ones */
        var soundId: Int = 0,
        /** Sprites: the runtime aliases that show this sprite (sprites.json runtime_aliases) */
        var aliases: List<String> = emptyList(),
        var at: Long = System.currentTimeMillis(),
    ) {
        fun toJson(): JSONObject = JSONObject().apply {
            put("kind", kind.key); put("name", name); put("created", created); put("deleted", deleted); put("at", at)
            data?.let { put("data", it) }
            replacement?.let { put("replacement", it) }
            replacementData?.let { put("replacementData", it) }
            from?.let { put("from", it) }
            if (soundId > 0) put("soundId", soundId)
            if (aliases.isNotEmpty()) put("aliases", JSONArray(aliases))
        }

        companion object {
            fun fromJson(j: JSONObject): Edit? {
                val kind = Kind.entries.firstOrNull { it.key == j.optString("kind") } ?: return null
                return Edit(kind, j.optString("name"), j.optJSONObject("data"), j.optBoolean("created"), j.optBoolean("deleted"),
                    j.optString("replacement").takeIf { it.isNotEmpty() }, j.optJSONObject("replacementData"),
                    j.optString("from").takeIf { it.isNotEmpty() }, j.optInt("soundId"),
                    j.optJSONArray("aliases")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList(), j.optLong("at"))
            }
        }
    }

    /** The resources as the app was built with them */
    class Builtin(
        val sprites: Map<String, JSONObject>, val spriteOrder: List<String>, val aliases: Map<String, String>,
        val clips: Map<String, JSONObject>, val clipOrder: List<String>,
        val sounds: Map<String, JSONObject>, val soundOrder: List<String>,
        val pitches: Map<String, Int>, val usedSprites: Set<String>, val playedBy: Map<String, List<String>>,
    ) {
        fun soundId(name: String) = soundOrder.indexOf(name).let { if (it < 0) 0 else it + 1 }

        companion object {
            val EMPTY = Builtin(emptyMap(), emptyList(), emptyMap(), emptyMap(), emptyList(), emptyMap(), emptyList(), TamaEditData.PITCHES,
                emptySet(), emptyMap())

            fun parse(text: String): Builtin {
                val j = JSONObject(text)
                fun objects(key: String): Map<String, JSONObject> {
                    val o = j.optJSONObject(key) ?: return emptyMap()
                    return o.keys().asSequence().associateWith { o.getJSONObject(it) }
                }
                fun list(key: String) = j.optJSONArray(key)?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList()
                val sprites = objects("sprites")
                val clips = objects("clips")
                val sounds = objects("sounds")
                val aliases = j.optJSONObject("aliases")?.let { a -> a.keys().asSequence().associateWith { a.getString(it) } } ?: emptyMap()
                val pitches = j.optJSONObject("pitches")?.let { p -> p.keys().asSequence().associateWith { p.getInt(it) } } ?: TamaEditData.PITCHES
                val played = j.optJSONObject("played_by")?.let { p ->
                    p.keys().asSequence().associateWith { k -> p.getJSONArray(k).let { a -> List(a.length()) { a.getString(it) } } }
                } ?: emptyMap()
                return Builtin(sprites, list("sprite_order").ifEmpty { sprites.keys.toList() }, aliases, clips,
                    list("clip_order").ifEmpty { clips.keys.toList() }, sounds, list("sound_order").ifEmpty { sounds.keys.toList() },
                    pitches, list("used_sprites").toSet(), played)
            }
        }
    }

    private const val ASSET = "tama_editor/editor.json"
    private const val DIR = "tama_edits"
    private const val FILE = "edits.json"
    const val EXPORT_FOLDER = "tama-edits"
    /** Edits are written out this long after the last one */
    private const val EXPORT_DELAY_MS = 3 * 60 * 1000L

    @Volatile private var builtin: Builtin? = null
    private var edits: LinkedHashMap<String, Edit>? = null
    private val io = Executors.newSingleThreadScheduledExecutor()
    private var pendingExport: ScheduledFuture<*>? = null
    @Volatile private var applied = false

    /** Listeners told after any change (the browsers reload) */
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()
    fun watch(listener: () -> Unit) { listeners += listener }

    private fun key(kind: Kind, name: String) = kind.key + ":" + name

    /** The built-in resources (read once; ~0.3 MB, so off the main thread when possible) */
    fun builtin(context: Context): Builtin {
        builtin?.let { return it }
        synchronized(this) {
            builtin?.let { return it }
            val text = runCatching { context.applicationContext.assets.open(ASSET).bufferedReader().use { it.readText() } }.getOrNull()
            return (text?.let { runCatching { Builtin.parse(it) }.getOrNull() } ?: Builtin.EMPTY).also { builtin = it }
        }
    }

    private fun file(context: Context) = File(File(context.applicationContext.filesDir, DIR), FILE)

    @Synchronized
    private fun all(context: Context): LinkedHashMap<String, Edit> {
        edits?.let { return it }
        val out = LinkedHashMap<String, Edit>()
        runCatching {
            val f = file(context)
            if (f.isFile) {
                val a = JSONObject(f.readText()).optJSONArray("edits") ?: JSONArray()
                for (i in 0 until a.length()) Edit.fromJson(a.getJSONObject(i))?.let { out[key(it.kind, it.name)] = it }
            }
        }
        edits = out
        return out
    }

    @Synchronized
    private fun write(context: Context) {
        val list = edits ?: return
        val text = JSONObject().put("version", 1).put("edits", JSONArray(list.values.map { it.toJson() })).toString()
        val f = file(context)
        io.execute {
            runCatching {
                f.parentFile?.mkdirs()
                val tmp = File(f.parentFile, "$FILE.tmp")
                tmp.writeText(text)
                if (!tmp.renameTo(f)) { f.delete(); tmp.renameTo(f) }
            }
        }
        scheduleExport(context)
        listeners.forEach { runCatching { it() } }
    }

    // ---------------------------------------------------------------- reading

    @Synchronized fun edit(context: Context, kind: Kind, name: String): Edit? = all(context)[key(kind, name)]
    @Synchronized fun editList(context: Context): List<Edit> = all(context).values.toList()
    @Synchronized fun count(context: Context): Int = all(context).size
    fun isEdited(context: Context, kind: Kind, name: String) = edit(context, kind, name) != null

    @Synchronized
    fun spriteNames(context: Context): List<String> {
        val b = builtin(context)
        val e = all(context)
        return b.spriteOrder.filter { e[key(Kind.SPRITE, it)]?.deleted != true } +
            e.values.filter { it.kind == Kind.SPRITE && it.created && !it.deleted }.map { it.name }
    }

    @Synchronized
    fun clipNames(context: Context): List<String> {
        val b = builtin(context)
        val e = all(context)
        return b.clipOrder.filter { e[key(Kind.CLIP, it)]?.deleted != true } +
            e.values.filter { it.kind == Kind.CLIP && it.created && !it.deleted }.map { it.name }
    }

    @Synchronized
    fun soundNames(context: Context): List<String> {
        val b = builtin(context)
        val e = all(context)
        return b.soundOrder.filter { e[key(Kind.SOUND, it)]?.deleted != true } +
            e.values.filter { it.kind == Kind.SOUND && it.created && !it.deleted }.map { it.name }
    }

    @Synchronized
    private fun data(context: Context, kind: Kind, name: String): JSONObject? {
        val e = all(context)[key(kind, name)]
        if (e != null) return if (e.deleted) null else e.data
        val b = builtin(context)
        return when (kind) { Kind.SPRITE -> b.sprites[name]; Kind.CLIP -> b.clips[name]; Kind.SOUND -> b.sounds[name] }
    }

    fun sprite(context: Context, name: String): TamaEditData.Sprite? = data(context, Kind.SPRITE, name)?.let { TamaEditData.Sprite.fromJson(it) }
    fun clip(context: Context, name: String): TamaEditData.Clip? = data(context, Kind.CLIP, name)?.let { TamaEditData.Clip.fromJson(it) }
    fun sound(context: Context, name: String): TamaEditData.Sound? =
        data(context, Kind.SOUND, name)?.let { TamaEditData.Sound.fromJson(it, builtin(context).pitches) }

    fun exists(context: Context, kind: Kind, name: String) = data(context, kind, name) != null

    /** Whether the game draws this sprite (or a clip it plays shows it) */
    fun spriteUsed(context: Context, name: String) = name in builtin(context).usedSprites
    fun clipUsed(context: Context, name: String) = builtin(context).clips.containsKey(name)
    /** The core files that play this sound (empty: unused) */
    fun playedBy(context: Context, name: String): List<String> = builtin(context).playedBy[name].orEmpty()
    fun isBuiltin(context: Context, kind: Kind, name: String): Boolean {
        val b = builtin(context)
        return when (kind) { Kind.SPRITE -> name in b.sprites; Kind.CLIP -> name in b.clips; Kind.SOUND -> name in b.sounds }
    }

    /** The clips that show [sprite] in a frame */
    fun clipsShowing(context: Context, sprite: String): List<String> =
        clipNames(context).filter { c -> clip(context, c)?.frames?.any { it.sprite == sprite } == true }

    // ---------------------------------------------------------------- changing

    @Synchronized
    private fun put(context: Context, kind: Kind, name: String, data: JSONObject): Edit {
        val e = all(context)
        val k = key(kind, name)
        val b = builtin(context)
        val edit = e[k]?.also { it.data = data; it.deleted = false; it.replacement = null; it.replacementData = null; it.at = System.currentTimeMillis() }
            ?: Edit(kind, name, data, created = !isBuiltin(context, kind, name)).also { e[k] = it }
        if (kind == Kind.SOUND) edit.soundId = b.soundId(name)
        if (kind == Kind.SPRITE) edit.aliases = b.aliases.filterValues { it == name }.keys.toList()
        return edit
    }

    fun saveSprite(context: Context, name: String, sprite: TamaEditData.Sprite) {
        put(context, Kind.SPRITE, name, sprite.toJson())
        pushSprite(name, sprite)
        edit(context, Kind.SPRITE, name)?.aliases?.forEach { pushSprite(it, sprite) }
        // Sprites deleted or renamed in favour of this one show it too
        replacedBy(context, Kind.SPRITE, name).forEach { pushSprite(it, sprite) }
        write(context)
    }

    fun saveClip(context: Context, name: String, clip: TamaEditData.Clip) {
        put(context, Kind.CLIP, name, clip.toJson())
        pushClip(name, clip)
        replacedBy(context, Kind.CLIP, name).forEach { pushClip(it, clip) }
        write(context)
    }

    fun saveSound(context: Context, name: String, sound: TamaEditData.Sound) {
        val edit = put(context, Kind.SOUND, name, sound.toJson())
        pushSound(edit.soundId, sound, builtin(context).pitches)
        write(context)
    }

    @Synchronized
    private fun replacedBy(context: Context, kind: Kind, name: String): List<String> =
        all(context).values.filter { it.kind == kind && it.deleted && it.replacement == name }.map { it.name }

    /** Copies [from] as [to] (a new one) */
    fun duplicate(context: Context, kind: Kind, from: String, to: String): Boolean {
        val d = data(context, kind, from) ?: return false
        if (exists(context, kind, to)) return false
        val copy = JSONObject(d.toString()).apply { remove("uid") }
        put(context, kind, to, copy)
        afterNew(context, kind, to)
        return true
    }

    /** A new blank sprite, sound or clip named [name] */
    fun create(context: Context, kind: Kind, name: String, data: JSONObject): Boolean {
        if (exists(context, kind, name)) return false
        put(context, kind, name, data)
        afterNew(context, kind, name)
        return true
    }

    private fun afterNew(context: Context, kind: Kind, name: String) {
        when (kind) {
            Kind.SPRITE -> sprite(context, name)?.let { pushSprite(name, it) }
            Kind.CLIP -> clip(context, name)?.let { pushClip(name, it) }
            Kind.SOUND -> Unit // only built-in sounds have an id the game plays
        }
        write(context)
    }

    /**
     * Renames [from] to [to] (Rename, Move to folder). A built-in one the game uses keeps working: the old
     * name shows the renamed one's art (it is kept as deleted with the new name as its replacement).
     */
    fun rename(context: Context, kind: Kind, from: String, to: String): Boolean {
        if (from == to) return true
        val d = data(context, kind, from) ?: return false
        if (exists(context, kind, to)) return false
        synchronized(this) {
            val e = all(context)
            val old = e[key(kind, from)]
            put(context, kind, to, JSONObject(d.toString())).from = old?.from ?: from
            if (old != null && old.created) e.remove(key(kind, from))
            else {
                val gone = old ?: Edit(kind, from, null, created = false).also { e[key(kind, from)] = it }
                gone.deleted = true; gone.data = null; gone.replacement = to; gone.replacementData = JSONObject(d.toString())
                if (kind == Kind.SOUND) gone.soundId = builtin(context).soundId(from)
            }
            // Anything shown in place of the old name follows it
            e.values.filter { it.kind == kind && it.deleted && it.replacement == from }.forEach { it.replacement = to }
        }
        when (kind) {
            Kind.SPRITE -> sprite(context, to)?.let { s -> pushSprite(to, s); pushSprite(from, s) }
            Kind.CLIP -> clip(context, to)?.let { c -> pushClip(to, c); pushClip(from, c) }
            Kind.SOUND -> Unit
        }
        write(context)
        return true
    }

    /**
     * Deletes [name]. A built-in one is kept as deleted, shown as [replacement] by the game (when it uses
     * it); a new one simply goes.
     */
    fun delete(context: Context, kind: Kind, name: String, replacement: String?) {
        synchronized(this) {
            val e = all(context)
            val k = key(kind, name)
            val old = e[k]
            if (old != null && old.created) {
                e.remove(k)
                e.values.filter { it.kind == kind && it.deleted && it.replacement == name }.forEach { it.replacement = replacement }
            } else {
                val gone = old ?: Edit(kind, name, null, created = false).also { e[k] = it }
                gone.deleted = true; gone.data = null; gone.at = System.currentTimeMillis()
                gone.replacement = replacement
                gone.replacementData = replacement?.let { data(context, kind, it)?.let { d -> JSONObject(d.toString()) } }
                if (kind == Kind.SOUND) gone.soundId = builtin(context).soundId(name)
                if (kind == Kind.SPRITE) gone.aliases = builtin(context).aliases.filterValues { it == name }.keys.toList()
            }
        }
        val rep = replacement?.let { r ->
            when (kind) {
                Kind.SPRITE -> sprite(context, r)?.let { s -> pushSprite(name, s) }
                Kind.CLIP -> clip(context, r)?.let { c -> pushClip(name, c) }
                Kind.SOUND -> null
            }
        }
        if (rep == null) when (kind) {
            Kind.SPRITE -> if (isBuiltin(context, kind, name)) unpush(Kind.SPRITE, name) else unpush(Kind.SPRITE, name)
            Kind.CLIP -> unpush(Kind.CLIP, name)
            Kind.SOUND -> Unit
        }
        write(context)
    }

    /** Back to the built-in version (an edited or deleted built-in one; a new one is deleted instead) */
    fun revert(context: Context, kind: Kind, name: String) {
        val edit = synchronized(this) { all(context).remove(key(kind, name)) } ?: return
        when (kind) {
            Kind.SPRITE -> {
                unpush(Kind.SPRITE, name)
                edit.aliases.forEach { unpush(Kind.SPRITE, it) }
                // Ones shown as this sprite go back to showing the built-in art
                replacedBy(context, kind, name).forEach { r -> sprite(context, name)?.let { pushSprite(r, it) } }
            }
            Kind.CLIP -> unpush(Kind.CLIP, name)
            Kind.SOUND -> if (edit.soundId > 0) { TamaOverrides.removeSound(edit.soundId); TamaBuzzer.forget(edit.soundId) }
        }
        write(context)
    }

    // ---------------------------------------------------------------- the live pet

    private fun pushSprite(name: String, s: TamaEditData.Sprite) {
        val (ink, mask) = s.packed()
        runCatching { TamaOverrides.sprite(name, s.width, s.height, ink, mask, s.anchorValues()) }
    }

    private fun pushClip(name: String, c: TamaEditData.Clip) {
        if (c.frames.isEmpty()) return
        runCatching { TamaOverrides.clip(name, c.playback, c.frames.map { it.sprite }.toTypedArray(), c.frames.map { it.ms }.toIntArray()) }
    }

    private fun pushSound(id: Int, s: TamaEditData.Sound, pitches: Map<String, Int>) {
        if (id <= 0 || s.notes.isEmpty()) return
        runCatching { TamaOverrides.sound(id, s.coreValues(pitches)) }
        TamaBuzzer.forget(id)
    }

    private fun unpush(kind: Kind, name: String) {
        runCatching { TamaOverrides.remove(if (kind == Kind.CLIP) TamaOverrides.KIND_CLIP else TamaOverrides.KIND_SPRITE, name) }
    }

    /**
     * Pushes every edit into the core, once per process (the first Tama page to run the pet calls it).
     * Reads only the edits file: nothing at all when there are none.
     */
    fun apply(context: Context) {
        if (applied) return
        applied = true
        if (!file(context).isFile) return
        val list = synchronized(this) { all(context).values.toList() }
        val byName = list.associateBy { key(it.kind, it.name) }
        fun current(kind: Kind, name: String?, fallback: JSONObject?): JSONObject? =
            name?.let { byName[key(kind, it)]?.takeIf { e -> !e.deleted }?.data } ?: fallback
        for (e in list) when (e.kind) {
            Kind.SPRITE -> {
                val d = if (e.deleted) current(Kind.SPRITE, e.replacement, e.replacementData) else e.data
                d?.let { val s = TamaEditData.Sprite.fromJson(it); pushSprite(e.name, s); e.aliases.forEach { a -> pushSprite(a, s) } }
            }
            Kind.CLIP -> {
                val d = if (e.deleted) current(Kind.CLIP, e.replacement, e.replacementData) else e.data
                d?.let { pushClip(e.name, TamaEditData.Clip.fromJson(it)) }
            }
            Kind.SOUND -> if (!e.deleted) e.data?.let { pushSound(e.soundId, TamaEditData.Sound.fromJson(it), TamaEditData.PITCHES) }
        }
    }

    // ---------------------------------------------------------------- export

    /** Where the last export went (a folder name for the Edited page), or null before any */
    @Volatile var lastExport: String? = null
        private set

    @Synchronized
    private fun scheduleExport(context: Context) {
        val app = context.applicationContext
        pendingExport?.cancel(false)
        pendingExport = io.schedule({ runCatching { export(app) } }, EXPORT_DELAY_MS, TimeUnit.MILLISECONDS)
    }

    /** Writes out any edits waiting now (the Editor's page closing on its own does not wait) */
    fun exportSoon(context: Context) {
        val app = context.applicationContext
        synchronized(this) {
            if (pendingExport?.isDone != false) return
            pendingExport?.cancel(false)
            pendingExport = io.schedule({ runCatching { export(app) } }, 0, TimeUnit.MILLISECONDS)
        }
    }

    /** The three files, as their resources keep them (sprites flattened) */
    fun exportFiles(context: Context): Map<String, String> {
        val list = editList(context)
        fun section(kind: Kind, field: String, flatten: Boolean): String {
            val items = JSONObject()
            val deleted = JSONObject()
            val renamed = JSONObject()
            for (e in list.filter { it.kind == kind }) {
                if (e.deleted) deleted.put(e.name, e.replacement ?: JSONObject.NULL)
                else e.data?.let { d ->
                    items.put(e.name, if (flatten) TamaEditData.Sprite.fromJson(d).toJson(keepLayers = false) else d)
                    e.from?.let { renamed.put(it, e.name) }
                }
            }
            return JSONObject().put("version", 1).put("exported", System.currentTimeMillis())
                .put(field, items).put("deleted", deleted).put("renamed", renamed).toString(1)
        }
        return mapOf(
            "sprites.json" to section(Kind.SPRITE, "sprites", flatten = true),
            "animations.json" to section(Kind.CLIP, "clips", flatten = false),
            "sounds.json" to section(Kind.SOUND, "sounds", flatten = false),
        )
    }

    /** Writes the edits out (see the class notes); off the main thread */
    fun export(context: Context): Boolean {
        val files = exportFiles(context)
        val folder = BackupManager.backupFolder(context)
        if (folder.isNotEmpty() && runCatching { exportToTree(context, Uri.parse(folder), files) }.getOrDefault(false)) {
            lastExport = "Drive"
            return true
        }
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, EXPORT_FOLDER)
        return runCatching {
            dir.mkdirs()
            files.forEach { (name, text) -> File(dir, name).writeText(text) }
            lastExport = dir.absolutePath
            true
        }.getOrDefault(false)
    }

    private fun exportToTree(context: Context, tree: Uri, files: Map<String, String>): Boolean {
        val resolver = context.contentResolver
        val root = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val dir = child(context, tree, DocumentsContract.getTreeDocumentId(tree), EXPORT_FOLDER)
            ?: DocumentsContract.createDocument(resolver, root, DocumentsContract.Document.MIME_TYPE_DIR, EXPORT_FOLDER)
            ?: return false
        val dirId = DocumentsContract.getDocumentId(dir)
        for ((name, text) in files) {
            val doc = child(context, tree, dirId, name)
                ?: DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, dirId), "application/json", name)
                ?: return false
            resolver.openOutputStream(doc, "wt")?.use { it.write(text.toByteArray()) } ?: return false
        }
        return true
    }

    /** A child of folder [parentId] by display name */
    private fun child(context: Context, tree: Uri, parentId: String, name: String): Uri? {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentId)
        context.contentResolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null)?.use { c ->
            while (c.moveToNext()) if (c.getString(1) == name) return DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0))
        }
        return null
    }
}
