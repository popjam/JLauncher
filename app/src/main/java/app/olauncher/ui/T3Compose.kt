package app.olauncher.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.FilePicking
import app.olauncher.helper.showToast
import app.olauncher.t3.T3AddRefusal
import app.olauncher.t3.T3Added
import app.olauncher.t3.T3Api
import app.olauncher.t3.T3Draft
import app.olauncher.t3.T3DraftRules
import app.olauncher.t3.T3Drafts
import app.olauncher.t3.T3Failure
import app.olauncher.t3.T3Files
import app.olauncher.t3.T3LineWords
import app.olauncher.t3.T3Model
import app.olauncher.t3.T3ModelList
import app.olauncher.t3.T3Size
import app.olauncher.t3.T3Skill
import app.olauncher.t3.machineWords
import app.olauncher.t3.T3SkillList
import java.io.File
import kotlin.concurrent.thread

// What the New update page and the summary's reply share: their hold menu's icons and pickers, the agents and skills a
// machine has, and the Added list (images, files and skills of a draft).

/** The hold menus' pixel icons (11 by 11, as [StatIcons]) */
internal object T3PageIcons {
    private fun icon(vararg rows: String) = rows.joinToString("\n")

    val PAPERCLIP = icon(
        "....XXX....",
        "...X...X...",
        "...X.X.X...",
        "...X.X.X...",
        "...X.X.X...",
        "...X.X.X...",
        "...X.X.X...",
        "...X.X.X...",
        "...X...X...",
        "....XXX....",
        "...........",
    )
    val CAMERA = icon(
        "...........",
        "...XXX.....",
        ".XXXXXXXXX.",
        ".X.......X.",
        ".X..XXX..X.",
        ".X.X...X.X.",
        ".X.X...X.X.",
        ".X..XXX..X.",
        ".X.......X.",
        ".XXXXXXXXX.",
        "...........",
    )
    val IMAGE = icon(
        "...........",
        ".XXXXXXXXX.",
        ".X.......X.",
        ".X.XX....X.",
        ".X.XX....X.",
        ".X.......X.",
        ".X....X..X.",
        ".X...XXX.X.",
        ".X.XXXXXXX.",
        ".XXXXXXXXX.",
        "...........",
    )
    val FILE = icon(
        "..XXXXX....",
        "..X...XX...",
        "..X...X.X..",
        "..X...XXXX.",
        "..X......X.",
        "..X.XXXX.X.",
        "..X......X.",
        "..X.XXXX.X.",
        "..X......X.",
        "..XXXXXXXX.",
        "...........",
    )
    val SKILL = icon(
        ".....X.....",
        "...XXXXX...",
        "..XX.X.....",
        "..XX.X.....",
        "...XXXX....",
        ".....XXX...",
        ".....X.XX..",
        ".....X.XX..",
        "..XXXXXX...",
        ".....X.....",
        "...........",
    )
    val AGENT = icon(
        ".....X.....",
        ".....X.....",
        "..XXXXXXX..",
        ".X.......X.",
        ".X.XX.XX.X.",
        ".X.XX.XX.X.",
        ".X.......X.",
        ".X..XXX..X.",
        "..XXXXXXX..",
        "...........",
        "...........",
    )
    /** Three bars, small to large */
    val SIZE = icon(
        "...........",
        "...........",
        "........XX.",
        "........XX.",
        ".....XX.XX.",
        ".....XX.XX.",
        "..XX.XX.XX.",
        "..XX.XX.XX.",
        "..XX.XX.XX.",
        "...........",
        "...........",
    )
    /** Crop corners round a picture, for screenshots */
    val SCREENSHOT = icon(
        "XXX.....XXX",
        "X.........X",
        "X.........X",
        "...XXXXX...",
        "...X...X...",
        "...X...X...",
        "...XXXXX...",
        "X.........X",
        "X.........X",
        "XXX.....XXX",
        "...........",
    )
    val COPY = icon(
        "...........",
        "....XXXXXX.",
        "....X....X.",
        ".XXXXXX..X.",
        ".X....X..X.",
        ".X....X..X.",
        ".X....XXXX.",
        ".X....X....",
        ".XXXXXX....",
        "...........",
        "...........",
    )

    fun of(a: T3Added) = when (a.kind) {
        T3Added.Kind.IMAGE -> IMAGE
        T3Added.Kind.FILE -> FILE
        T3Added.Kind.SKILL -> SKILL
    }
}

/**
 * What a draft is for, as one list key: its [draftKey], the machine ([env]) and the project's id there ([projectId]) its
 * skills come from, whether it's a [reply], and [title] (the project's, or the thread's).
 */
internal data class T3Target(val draftKey: String, val env: String?, val projectId: String?, val reply: Boolean, val title: String) {
    val key: String get() = listOf(draftKey, env.orEmpty(), projectId.orEmpty(), if (reply) "r" else "u", title).joinToString("|") { Uri.encode(it) }

    companion object {
        fun of(key: String): T3Target {
            val p = key.split('|').map { Uri.decode(it) }
            return T3Target(p.getOrElse(0) { "" }, p.getOrNull(1)?.ifEmpty { null }, p.getOrNull(2)?.ifEmpty { null }, p.getOrNull(3) == "r", p.getOrElse(4) { "" })
        }
    }
}

/** An activity whose pickers (file, photo, image) add to drafts; JLauncher's main activity */
interface T3PickerHost {
    val t3Pickers: T3Pickers
}

/**
 * The system pickers for a draft, registered on the activity (so any page, the Added list too, can use them): what comes
 * back is copied (images shrunk) and added to the draft named when the picker opened, off the main thread.
 */
class T3Pickers(private val activity: ComponentActivity) {

    private val files = activity.registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> added(uris) }
    private val images = activity.registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(T3Draft.MAX_FILES)) { uris -> added(uris) }
    private val camera = activity.registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val app = activity.applicationContext
        val (key, path) = pending(app)
        val file = path?.let(::File) ?: return@registerForActivityResult
        if (!ok || key == null) {
            file.delete()
            return@registerForActivityResult
        }
        copyInto(app, key, "t3-photo") { listOf(T3Files.photo(app, file, T3Drafts.get(app, key))) }
    }

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("t3drafts", Context.MODE_PRIVATE)
    private fun pending(c: Context) = prefs(c).getString("pickKey", null) to prefs(c).getString("pickPhoto", null)
    private fun remember(key: String, photo: String? = null) = prefs(activity).edit().putString("pickKey", key).putString("pickPhoto", photo).apply()

    private fun leaving() {
        // The page that asked isn't closed while the picker is in front
        FilePicking.active = true
    }

    fun pickFiles(key: String) {
        remember(key)
        leaving()
        runCatching { files.launch(arrayOf("*/*")) }.onFailure { FilePicking.active = false; activity.showToast(activity.getString(R.string.t3p_cant_open)) }
    }

    fun pickImages(key: String) {
        remember(key)
        leaving()
        runCatching { images.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            .onFailure { FilePicking.active = false; activity.showToast(activity.getString(R.string.t3p_cant_open)) }
    }

    private var photoFor: String? = null
    private val cameraAllowed = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val key = photoFor
        photoFor = null
        if (ok && key != null) takePhoto(key) else if (!ok) activity.showToast(activity.getString(R.string.alarm_camera_needed))
    }

    fun takePhoto(key: String) {
        if (androidx.core.content.ContextCompat.checkSelfPermission(activity, android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            photoFor = key
            leaving()
            return cameraAllowed.launch(android.Manifest.permission.CAMERA)
        }
        val file = T3Files.newPhoto(activity)
        remember(key, file.absolutePath)
        leaving()
        runCatching { camera.launch(T3FileUris.of(activity, file)) }.onFailure { FilePicking.active = false; activity.showToast(activity.getString(R.string.t3p_cant_open)) }
    }

    private fun added(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val app = activity.applicationContext
        val key = pending(app).first ?: return
        copyInto(app, key, "t3-add") { uris.map { uri -> T3Files.copy(app, uri, T3Drafts.get(app, key)).also { add(app, key, it) } } }
    }

    companion object {
        private val main = Handler(Looper.getMainLooper())

        private val copying = HashMap<String, Int>()
        private val waiting = HashMap<String, MutableList<() -> Unit>>()

        fun copyInto(app: Context, key: String, name: String, work: () -> List<T3Files.Result>) {
            copying.merge(key, 1, Int::plus)
            thread(name = name) {
                val results = runCatching(work).getOrDefault(emptyList())
                val have = T3Drafts.get(app, key).added.map { it.id }
                results.filterNot { it is T3Files.Result.Added && it.item.id in have }.forEach { add(app, key, it) }
                report(app, results)
                main.post {
                    val left = (copying[key] ?: 1) - 1
                    if (left > 0) copying[key] = left
                    else {
                        copying.remove(key)
                        waiting.remove(key)?.forEach { it() }
                    }
                }
            }
        }

        fun whenAdded(key: String, action: () -> Unit) {
            if (key in copying) waiting.getOrPut(key) { mutableListOf() } += action else action()
        }

        fun add(app: Context, key: String, result: T3Files.Result) {
            if (result is T3Files.Result.Added) T3Drafts.update(app, key) { it.plus(result.item) }
        }

        /** Says what couldn't be added (one toast for the lot) */
        fun report(app: Context, results: List<T3Files.Result>) {
            val text = results.firstNotNullOfOrNull { r ->
                when (r) {
                    is T3Files.Result.Refused -> if (r.why == T3AddRefusal.TOO_MANY) app.getString(R.string.t3p_too_many, T3Draft.MAX_FILES) else app.getString(R.string.t3p_too_large)
                    is T3Files.Result.Failed -> app.getString(r.message)
                    else -> null
                }
            } ?: return
            main.post { app.showToast(text) }
        }

        fun of(f: Fragment): T3Pickers? = (f.activity as? T3PickerHost)?.t3Pickers
    }
}

/** Content links to the phone's copies (`files/t3/`), for the camera and for viewing */
internal object T3FileUris {
    fun authority(context: Context) = "${context.packageName}.t3files"
    fun of(context: Context, file: File): Uri = FileProvider.getUriForFile(context, authority(context), file)
}

/** The agents and skills machines have, kept a minute so lists and menus don't ask again and again */
internal object T3MachineInfo {
    private const val FRESH_MS = 60_000L
    private val models = HashMap<String, Pair<Long, T3ModelList>>()
    private val skills = HashMap<String, Pair<Long, T3SkillList>>()

    private fun k(env: String?, project: String?) = "${env.orEmpty()}|${project.orEmpty()}"

    fun cachedModels(env: String?, project: String?): T3ModelList? = synchronized(models) { models[k(env, project)]?.second }

    /** Blocks */
    fun models(context: Context, env: String?, project: String): T3ModelList {
        synchronized(models) { models[k(env, project)]?.let { (at, m) -> if (System.currentTimeMillis() - at < FRESH_MS) return m } }
        val api = T3Api.from(context) ?: throw T3Failure(401, "Not signed in")
        val m = api.models(env, project)
        synchronized(models) { models[k(env, project)] = System.currentTimeMillis() to m }
        return m
    }

    fun cachedSkills(env: String?, project: String?): T3SkillList? = synchronized(skills) { skills[k(env, project)]?.second }

    /** Blocks */
    fun skills(context: Context, env: String?, project: String?): T3SkillList {
        synchronized(skills) { skills[k(env, project)]?.let { (at, s) -> if (System.currentTimeMillis() - at < FRESH_MS) return s } }
        val api = T3Api.from(context) ?: throw T3Failure(401, "Not signed in")
        val s = api.skills(env, project.orEmpty())
        synchronized(skills) { skills[k(env, project)] = System.currentTimeMillis() to s }
        return s
    }
}

/** The amber line's words */
internal fun t3LineWords(context: Context) = T3LineWords(
    quiz = context.getString(R.string.t3p_quiz),
    size = { s -> sizeLabel(context, s) },
    added = { n -> context.getString(R.string.t3p_added, n) },
)

internal fun t3DraftLine(context: Context, d: T3Draft, machine: String?): String? =
    listOfNotNull(
        T3DraftRules.line(d.copy(added = d.files), machine, d.model?.name, t3LineWords(context)),
        d.skills.takeIf { it.isNotEmpty() }?.joinToString(" ") { "\$$it" },
    ).joinToString(" · ").ifBlank { null }

internal fun sizeLabel(context: Context, s: T3Size) = context.getString(when (s) {
    T3Size.AUTO -> R.string.t3_size_auto
    T3Size.SMALL -> R.string.t3_size_small
    T3Size.MODERATE -> R.string.t3_size_moderate
    T3Size.LARGE -> R.string.t3_size_large
    T3Size.LONG_RUNNING -> R.string.t3_size_long_running
})

/**
 * Picks an agent on [env] for [project]: a sheet of the machine's agents with [current] (null = the default) ticked.
 * [onPick] gets the one picked, null when it's the default.
 */
internal fun Fragment.pickAgent(env: String?, project: String, current: T3Model?, machine: String, base: T3Model? = null, onPick: (T3Model?) -> Unit) {
    val app = requireContext().applicationContext
    val main = Handler(Looper.getMainLooper())
    thread(name = "t3-models") {
        val result = runCatching { T3MachineInfo.models(app, env, project) }
        main.post {
            if (!isAdded) return@post
            val list = result.getOrElse { e ->
                val f = e as? T3Failure
                app.showToast(if (f?.ownerOffline == true) f.machineWords(app, machine) else getString(R.string.t3_cant_reach))
                return@post
            }
            if (list.models.isEmpty()) return@post
            // The default: what's used when nothing is picked (a reply's: the thread's own agent)
            val default = base ?: list.default
            val chosen = current ?: default
            val labels = list.models.map { it.name }.toTypedArray()
            Sheet(requireContext()).setMascot(Mascot.QUESTION).setTitle(R.string.t3p_agent)
                .setSingleChoiceItems(labels, list.models.indexOfFirst { it.sameAs(chosen) }) { d, i ->
                    d.dismiss()
                    val picked = list.models[i]
                    onPick(if (picked.sameAs(default)) null else picked)
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }
}

/** The pickers' sheet behind the Added list's "+ Add" (the same as the hold menu's, without the toggles) */
internal fun Fragment.addToDraft(target: T3Target) {
    val context = requireContext()
    val pickers = T3Pickers.of(this) ?: return
    val items = arrayOf(getString(R.string.t3p_attach_file), getString(R.string.t3p_take_photo), getString(R.string.t3p_attach_image), getString(R.string.t3p_skills))
    Sheet(context).setMascot(Mascot.QUESTION).setTitle(R.string.t3p_add).setItems(items) { _, i ->
        when (i) {
            0 -> pickers.pickFiles(target.draftKey)
            1 -> pickers.takePhoto(target.draftKey)
            2 -> pickers.pickImages(target.draftKey)
            else -> Nav.open(this, DataLists.route(context, T3Lists.SKILLS, target.key))
        }
    }.setNegativeButton(R.string.cancel, null).show()
}

/** Shows an added item: an image or file in an app that opens it, a skill's description in a sheet */
internal fun Fragment.viewAdded(a: T3Added, target: T3Target) {
    val context = requireContext()
    if (a.isSkill) {
        val about = T3MachineInfo.cachedSkills(target.env, target.projectId)?.skills?.firstOrNull { it.name == a.name }?.description
        Sheet(context).setMascot(Mascot.QUESTION).setTitle("\$${a.name}").setMessage(about).setPositiveButton(R.string.okay, null).show()
        return
    }
    openAddedFile(a)
}

/** Opens an added image or file in an app that shows it */
internal fun Fragment.openAddedFile(a: T3Added) {
    val context = requireContext()
    val file = File(a.path ?: return)
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(T3FileUris.of(context, file), a.mimeType.ifBlank { T3Files.guessMime(a.name) })
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    FilePicking.active = true
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        FilePicking.active = false
        context.showToast(getString(R.string.t3p_cant_open))
    }
}

/** Takes [a] out of [target]'s draft at once, with Undo putting it back where it was */
internal fun Fragment.removeAdded(a: T3Added, target: T3Target) {
    val app = requireContext().applicationContext
    var at = -1
    T3Drafts.update(app, target.draftKey) { d -> at = d.added.indexOfFirst { it.id == a.id }; d.minus(a.id) }
    undoBar(getString(R.string.t3p_removed, a.name)) {
        T3Drafts.update(app, target.draftKey) { d ->
            if (d.added.any { it.id == a.id }) d
            else d.copy(added = d.added.toMutableList().apply { add(at.coerceIn(0, size), a) })
        }
    }
}

/** The Added list and the skills list (data lists, [DataLists]) */
internal object T3DraftLists {

    fun addedSource() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.t3p_added_title) },
        icon = { _, _ -> T3PageIcons.PAPERCLIP },
        iconColor = { _, _ -> ProjectRegistry.T3_AMBER },
        parent = { f, key ->
            val t = T3Target.of(key)
            if (t.reply) f.context?.let { ProjectFolders.route(it, "t3/inbox") } else T3NewUpdateFragment.route(t.draftKey, t.title)
        },
        actions = { context, key -> listOf(ListAction(context.getString(R.string.t3p_add)) { f -> f.addToDraft(T3Target.of(key)) }) },
        searchable = { false },
        load = { context, key ->
            val target = T3Target.of(key)
            val x = context.getString(R.string.t3p_remove_x)
            T3Drafts.get(context, target.draftKey).added.map { a ->
                DataRow(a.id, if (a.isSkill) "\$${a.name}" else a.name, T3PageIcons.of(a), ProjectRegistry.T3_AMBER, value = x,
                    onTap = { f -> f.viewAdded(a, target) },
                    hintTap = { f -> f.removeAdded(a, target) },
                    actions = listOf(
                        DataAction(context.getString(R.string.t3p_view)) { f -> f.viewAdded(a, target); false },
                        DataAction(context.getString(R.string.t3p_remove)) { f -> f.removeAdded(a, target); false },
                    ))
            }
        },
    )

    /** A machine's skills, in the hand-set order (hold-drag); tapping one adds it to the draft or takes it out */
    fun skillsSource() = DataLists.Source(
        title = { context, _ -> context.getString(R.string.t3p_skills) },
        icon = { _, _ -> T3PageIcons.SKILL },
        iconColor = { _, _ -> ProjectRegistry.T3_AMBER },
        parent = { f, key -> f.context?.let { DataLists.route(it, T3Lists.ADDED, key) } },
        searchable = { true },
        reorder = { context, _, keys -> T3Drafts.setSkillOrder(context, T3DraftRules.reordered(T3Drafts.skillOrder(context), keys)) },
        load = { context, key ->
            val target = T3Target.of(key)
            val list = runCatching { T3MachineInfo.skills(context, target.env, target.projectId) }.getOrNull()
            if (list == null) listOf(DataRow("offline", context.getString(R.string.t3_offline), section = true, wrap = true))
            else {
                val inDraft = T3Drafts.get(context, target.draftKey).skills.toSet()
                val added = context.getString(R.string.t3p_skill_added)
                val rows = T3DraftRules.ordered(list.skills, T3Drafts.skillOrder(context)) { it.name }.map { s: T3Skill ->
                    DataRow(s.name, "\$${s.name}", T3PageIcons.SKILL, ProjectRegistry.T3_AMBER, value = added.takeIf { s.name in inDraft },
                        searchText = "${s.name} ${s.description.orEmpty()}",
                        onTap = { f ->
                            T3Drafts.update(f.requireContext(), target.draftKey) { d ->
                                val there = d.added.firstOrNull { it.isSkill && it.name == s.name }
                                if (there != null) d.minus(there.id) else d.plus(T3Added(java.util.UUID.randomUUID().toString(), T3Added.Kind.SKILL, s.name))
                            }
                        })
                }
                val head = if (list.offline) listOf(DataRow("offline", context.getString(R.string.t3p_skills_offline), section = true, wrap = true)) else emptyList()
                if (rows.isEmpty()) head + DataRow("none", context.getString(R.string.t3p_no_skills), section = true, wrap = true) else head + rows
            }
        },
    )
}
