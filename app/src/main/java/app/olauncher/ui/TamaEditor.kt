package app.olauncher.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.tama.TamaColors
import app.olauncher.tama.TamaEditData
import app.olauncher.tama.TamaEditorAudio
import app.olauncher.tama.TamaEdits
import app.olauncher.tama.TamaEdits.Kind
import app.olauncher.tama.TamaTheme
import org.json.JSONObject

/**
 * Tama › Editor (`tama/editor`, between Tools and the Encyclopedia): Sprites, Sounds and Edited, as list
 * pages of the [SOURCE] data lists. The Sprites browser follows the sprites' dotted names as folders (pet,
 * game, icon…) plus Animations; tapping a sprite, animation or sound opens its editor
 * ([TamaSpriteEditorFragment], [TamaSoundEditorFragment]). Edits live in [TamaEdits].
 *
 * List keys: `s:<prefix>` a sprite folder (`s:` the top), `a:` Animations, `sounds`, `edited`.
 */
internal object TamaEditor {

    const val SOURCE = "tama.editor"
    const val PATH = "tama/editor"
    private const val SPRITES = "s:"
    private const val ANIMATIONS = "a:"
    private const val SOUNDS = "sounds"
    private const val EDITED = "edited"
    /** New sprites start this size and grow or trim as they are drawn */
    private const val NEW_SIZE = 16

    init {
        TamaEdits.watch { DataLists.changed() }
        TamaTheme.watch { DataLists.changed() }
    }

    fun folder(): Folder = with(ProjectFolders) {
        folder("editor", R.string.tama_editor, TamaEditorIcons.EDITOR,
            hint = { c -> TamaEdits.count(c).takeIf { it > 0 }?.let { c.getString(R.string.tama_editor_hint, it) } },
            children = listOf(
                data("sprites", R.string.tama_ed_sprites, TamaEditorIcons.SPRITES, SOURCE, SPRITES,
                    hint = { c -> TamaEdits.spriteNames(c).size.toString() }),
                data("sounds", R.string.tama_ed_sounds, TamaEditorIcons.SOUNDS, SOURCE, SOUNDS,
                    hint = { c -> TamaEdits.soundNames(c).size.toString() }),
                data("edited", R.string.tama_ed_edited, TamaEditorIcons.EDITED, SOURCE, EDITED,
                    hint = { c -> TamaEdits.count(c).toString() }),
            ))
    }

    fun source() = DataLists.Source(
        title = { c, key -> title(c, key) },
        icon = { _, key -> icon(key) },
        iconColor = { _, _ -> TamaColors.OLIVE },
        siblings = { c, key -> siblings(c, key) },
        parent = { f, key -> f.context?.let { parent(it, key) } },
        actions = { c, key -> actions(c, key) },
        load = { c, key -> rows(c, key) },
    )

    private fun title(c: Context, key: String): String = when {
        key == SPRITES -> c.getString(R.string.tama_ed_sprites)
        key == ANIMATIONS -> c.getString(R.string.tama_ed_animations)
        key == SOUNDS -> c.getString(R.string.tama_ed_sounds)
        key == EDITED -> c.getString(R.string.tama_ed_edited)
        key.startsWith(SPRITES) -> key.removePrefix(SPRITES).substringAfterLast('.')
        else -> c.getString(R.string.tama_editor)
    }

    private fun icon(key: String): String = when {
        key == SPRITES -> TamaEditorIcons.SPRITES
        key == ANIMATIONS -> TamaEditorIcons.ANIMATIONS_FOLDER
        key == SOUNDS -> TamaEditorIcons.SOUNDS
        key == EDITED -> TamaEditorIcons.EDITED
        else -> TamaEditorIcons.SPRITE_FOLDER
    }

    private fun parent(c: Context, key: String): NavRoute = when {
        key == SPRITES || key == SOUNDS || key == EDITED -> ProjectFolders.route(c, PATH)
        key == ANIMATIONS -> ProjectFolders.route(c, "$PATH/sprites")
        else -> {
            val prefix = key.removePrefix(SPRITES)
            if ('.' in prefix) DataLists.route(c, SOURCE, SPRITES + prefix.substringBeforeLast('.')) else ProjectFolders.route(c, "$PATH/sprites")
        }
    }

    /** A folder's siblings: the other folders beside it */
    private fun siblings(c: Context, key: String): List<String> {
        if (!key.startsWith(SPRITES) || key == SPRITES) return listOf(key)
        val prefix = key.removePrefix(SPRITES)
        val up = if ('.' in prefix) prefix.substringBeforeLast('.') else ""
        val keys = nodes(TamaEdits.spriteNames(c), up).filter { it.folder }.map { SPRITES + it.path }
        return (if (up.isEmpty()) listOf(ANIMATIONS) else emptyList<String>()) + keys.ifEmpty { listOf(key) }
    }

    /** The tops of [prefix]'s tree: each next name part, whether it is a sprite itself and whether it has more under it */
    private class Node(val path: String, val part: String, var item: Boolean = false, var folder: Boolean = false, var count: Int = 0)

    private fun nodes(names: List<String>, prefix: String): List<Node> {
        val start = if (prefix.isEmpty()) "" else "$prefix."
        val out = LinkedHashMap<String, Node>()
        for (name in names) {
            if (!name.startsWith(start)) continue
            val tail = name.substring(start.length)
            if (tail.isEmpty()) continue
            val part = tail.substringBefore('.')
            val node = out.getOrPut(part) { Node(start + part, part) }
            if ('.' in tail) { node.folder = true; node.count++ } else node.item = true
        }
        return out.values.toList()
    }

    private fun actions(c: Context, key: String): List<ListAction> = when {
        key.startsWith(SPRITES) -> listOf(ListAction(c.getString(R.string.tama_ed_new_sprite), TamaEditorIcons.NEW) { f -> newSprite(f, key.removePrefix(SPRITES)) })
        key == SOUNDS -> listOf(ListAction(c.getString(R.string.tama_ed_new_sound), TamaEditorIcons.NEW) { f -> newSound(f) })
        else -> emptyList()
    }

    // ---------------------------------------------------------------- rows

    private fun rows(c: Context, key: String): List<DataRow> = when {
        key.startsWith(SPRITES) -> spriteRows(c, key.removePrefix(SPRITES))
        key == ANIMATIONS -> TamaEdits.clipNames(c).map { clipRow(c, it, it) }
        key == SOUNDS -> TamaEdits.soundNames(c).map { soundRow(c, it) }
        key == EDITED -> editedRows(c)
        else -> emptyList()
    }

    private fun spriteRows(c: Context, prefix: String): List<DataRow> {
        val out = ArrayList<DataRow>()
        val nodes = nodes(TamaEdits.spriteNames(c), prefix)
        if (prefix.isEmpty()) {
            val clips = TamaEdits.clipNames(c).size
            if (clips > 0) out += DataRow(ANIMATIONS, c.getString(R.string.tama_ed_animations), TamaEditorIcons.ANIMATIONS_FOLDER, value = clips.toString(),
                open = DataLists.route(c, SOURCE, ANIMATIONS))
        }
        for (n in nodes) {
            if (n.folder) out += DataRow("f:" + n.path, n.part, TamaEditorIcons.SPRITE_FOLDER, value = n.count.toString(),
                open = DataLists.route(c, SOURCE, SPRITES + n.path))
            if (n.item) out += spriteRow(c, n.path, n.part)
        }
        return out
    }

    private fun spriteRow(c: Context, name: String, label: String): DataRow {
        val sprite = TamaEdits.sprite(c, name)
        return DataRow(name, label, TamaEditorIcons.SPRITE_FOLDER,
            value = sprite?.let { c.getString(R.string.tama_ed_size, it.width, it.height) },
            open = TamaSpriteEditorFragment.route(Kind.SPRITE, name),
            searchText = name,
            iconDrawable = sprite?.let { s -> { ctx -> drawable(ctx, s) } },
            actions = holdActions(c, Kind.SPRITE, name))
    }

    private fun clipRow(c: Context, name: String, label: String): DataRow {
        val clip = TamaEdits.clip(c, name)
        val first = clip?.frames?.firstOrNull()?.let { TamaEdits.sprite(c, it.sprite) }
        return DataRow("clip:$name", label, TamaEditorIcons.ANIMATIONS_FOLDER,
            value = clip?.let { c.resources.getQuantityString(R.plurals.tama_ed_frames, it.frames.size, it.frames.size) },
            open = TamaSpriteEditorFragment.route(Kind.CLIP, name),
            iconDrawable = first?.let { s -> { ctx -> drawable(ctx, s) } },
            actions = holdActions(c, Kind.CLIP, name))
    }

    private fun soundRow(c: Context, name: String): DataRow {
        val sound = TamaEdits.sound(c, name)
        return DataRow(name, name, TamaEditorIcons.SOUND_PLAY,
            value = sound?.let { TamaEditData.lengthLabel(it.lengthMs()) },
            open = TamaSoundEditorFragment.route(name),
            iconTap = { f -> f.context?.let { ctx -> TamaEdits.sound(ctx, name)?.let { TamaEditorAudio.play(ctx, it) } } },
            actions = holdActions(c, Kind.SOUND, name))
    }

    private fun editedRows(c: Context): List<DataRow> = TamaEdits.editList(c).sortedByDescending { it.at }.map { e ->
        val kindLabel = c.getString(when {
            e.deleted -> R.string.tama_ed_kind_deleted
            e.created && e.kind == Kind.SPRITE -> R.string.tama_ed_kind_new_sprite
            e.created && e.kind == Kind.SOUND -> R.string.tama_ed_kind_new_sound
            e.kind == Kind.SPRITE -> R.string.tama_ed_kind_sprite
            e.kind == Kind.CLIP -> R.string.tama_ed_kind_animation
            else -> R.string.tama_ed_kind_sound
        })
        val sprite = when (e.kind) {
            Kind.SPRITE -> e.data?.let { TamaEditData.Sprite.fromJson(it) }
            Kind.CLIP -> e.data?.let { TamaEditData.Clip.fromJson(it).frames.firstOrNull()?.let { f -> TamaEdits.sprite(c, f.sprite) } }
            Kind.SOUND -> null
        }
        val label = c.getString(if (e.created) R.string.tama_ed_delete else R.string.tama_ed_revert)
        DataRow("${e.kind.key}:${e.name}", e.name, if (e.kind == Kind.SOUND) TamaEditorIcons.SOUND_PLAY else TamaEditorIcons.SPRITE_FOLDER,
            value = kindLabel,
            open = if (e.deleted) null else if (e.kind == Kind.SOUND) TamaSoundEditorFragment.route(e.name) else TamaSpriteEditorFragment.route(e.kind, e.name),
            iconDrawable = sprite?.let { s -> { ctx -> drawable(ctx, s) } },
            actions = listOf(DataAction(label) { f ->
                if (e.created) confirmDelete(f, e.kind, e.name) else confirmRevert(f, e.kind, e.name)
                false
            }))
    }

    // ---------------------------------------------------------------- hold menus

    private fun holdActions(c: Context, kind: Kind, name: String): List<DataAction> {
        val out = ArrayList<DataAction>()
        val edited = TamaEdits.edit(c, kind, name)?.let { !it.created } == true
        val played = kind == Kind.SOUND && TamaEdits.playedBy(c, name).isNotEmpty()
        if (kind == Kind.SOUND) {
            out += DataAction(c.getString(R.string.tama_ed_duplicate)) { f -> duplicate(f, kind, name); false }
            if (!played) out += DataAction(c.getString(R.string.tama_ed_rename)) { f -> rename(f, kind, name, move = false); false }
            if (edited) out += DataAction(c.getString(R.string.tama_ed_revert)) { f -> confirmRevert(f, kind, name); false }
            if (!played) out += DataAction(c.getString(R.string.tama_ed_delete)) { f -> confirmDelete(f, kind, name); false }
            return out
        }
        out += DataAction(c.getString(R.string.tama_ed_rename)) { f -> rename(f, kind, name, move = false); false }
        out += DataAction(c.getString(R.string.tama_ed_duplicate)) { f -> duplicate(f, kind, name); false }
        if (kind == Kind.SPRITE) out += DataAction(c.getString(R.string.tama_ed_move)) { f -> move(f, name); false }
        if (edited) out += DataAction(c.getString(R.string.tama_ed_revert)) { f -> confirmRevert(f, kind, name); false }
        out += DataAction(c.getString(R.string.tama_ed_delete)) { f -> confirmDelete(f, kind, name); false }
        return out
    }

    private fun reload(f: Fragment) {
        (f as? DataListPageFragment)?.reload()
        DataLists.changed()
    }

    private fun nameError(c: Context, kind: Kind, name: String, allow: String? = null): String? = when {
        kind == Kind.SOUND && !TamaEditData.validSoundName(name) -> c.getString(R.string.tama_ed_sound_name_invalid)
        kind != Kind.SOUND && !TamaEditData.validSpriteName(name) -> c.getString(R.string.tama_ed_name_invalid)
        name != allow && TamaEdits.exists(c, kind, name) -> c.getString(R.string.tama_ed_name_taken)
        else -> null
    }

    private fun newSprite(f: Fragment, folder: String) {
        val c = f.requireContext()
        TamaEditorSheets.askText(c, c.getString(R.string.tama_ed_new_sprite), if (folder.isEmpty()) "" else "$folder.",
            c.getString(R.string.tama_ed_name), c.getString(R.string.tama_ed_create), check = { nameError(c, Kind.SPRITE, it) }) { name ->
            TamaEdits.create(c, Kind.SPRITE, name, TamaEditData.Sprite.blank(NEW_SIZE, NEW_SIZE).toJson())
            reload(f)
            Nav.open(f, TamaSpriteEditorFragment.route(Kind.SPRITE, name))
        }
    }

    private fun newSound(f: Fragment) {
        val c = f.requireContext()
        TamaEditorSheets.askText(c, c.getString(R.string.tama_ed_new_sound), "", c.getString(R.string.tama_ed_name), c.getString(R.string.tama_ed_create),
            check = { nameError(c, Kind.SOUND, it) }) { name ->
            TamaEdits.create(c, Kind.SOUND, name, newSoundJson())
            reload(f)
            Nav.open(f, TamaSoundEditorFragment.route(name))
        }
    }

    /** A new sound: one note (sound_document.py's new) */
    fun newSoundJson(): JSONObject = TamaEditData.Sound(mutableListOf(TamaEditData.Note(TamaEditData.Pitch.named("P2"), 60))).toJson()

    private fun duplicate(f: Fragment, kind: Kind, name: String) {
        val c = f.requireContext()
        TamaEditorSheets.askText(c, c.getString(R.string.tama_ed_duplicate), unique(c, kind, name), c.getString(R.string.tama_ed_name),
            c.getString(R.string.tama_ed_duplicate), check = { nameError(c, kind, it) }) { to ->
            TamaEdits.duplicate(c, kind, name, to)
            reload(f)
        }
    }

    fun unique(c: Context, kind: Kind, base: String): String {
        val sep = if (kind == Kind.SOUND) "_" else "_"
        var i = 2
        var name = "$base${sep}$i"
        while (TamaEdits.exists(c, kind, name)) name = "$base${sep}${++i}"
        return name
    }

    private fun rename(f: Fragment, kind: Kind, name: String, move: Boolean) {
        val c = f.requireContext()
        TamaEditorSheets.askText(c, c.getString(R.string.tama_ed_rename), name, c.getString(R.string.tama_ed_name), c.getString(R.string.tama_ed_save),
            check = { nameError(c, kind, it, allow = name) }) { to ->
            TamaEdits.rename(c, kind, name, to)
            reload(f)
        }
    }

    private fun move(f: Fragment, name: String) {
        val c = f.requireContext()
        val here = name.substringBeforeLast('.', "")
        val folders = TamaEdits.spriteNames(c).filter { '.' in it }.map { it.substringBeforeLast('.') }.distinct().filter { it != here }.sorted()
        val choices = (if (here.isNotEmpty()) listOf(c.getString(R.string.tama_ed_root)) else emptyList()) + folders
        TamaEditorSheets.pickSearch(c, c.getString(R.string.tama_ed_move), choices, c.getString(R.string.tama_ed_move)) { picked ->
            val base = name.substringAfterLast('.')
            val to = if (picked == c.getString(R.string.tama_ed_root)) base else "$picked.$base"
            if (nameError(c, Kind.SPRITE, to) != null) return@pickSearch
            TamaEdits.rename(c, Kind.SPRITE, name, to)
            reload(f)
        }
    }

    fun confirmRevert(f: Fragment, kind: Kind, name: String, then: (() -> Unit)? = null) {
        val c = f.context ?: return
        val title = c.getString(when (kind) { Kind.SPRITE -> R.string.tama_ed_revert_sprite; Kind.CLIP -> R.string.tama_ed_revert_animation; Kind.SOUND -> R.string.tama_ed_revert_sound })
        TamaEditorSheets.confirm(c, title, c.getString(R.string.tama_ed_revert)) {
            TamaEdits.revert(c, kind, name)
            reload(f)
            then?.invoke()
        }
    }

    /** Delete: one the game uses asks what replaces it (a searchable list, same folder first) */
    fun confirmDelete(f: Fragment, kind: Kind, name: String, then: (() -> Unit)? = null) {
        val c = f.context ?: return
        val used = when (kind) {
            Kind.SPRITE -> TamaEdits.spriteUsed(c, name) || TamaEdits.clipsShowing(c, name).isNotEmpty()
            Kind.CLIP -> TamaEdits.clipUsed(c, name)
            Kind.SOUND -> TamaEdits.playedBy(c, name).isNotEmpty()
        }
        val done = { replacement: String? ->
            TamaEdits.delete(c, kind, name, replacement)
            reload(f)
            then?.invoke()
        }
        if (used && kind != Kind.SOUND) {
            val folder = name.substringBeforeLast('.', "")
            val all = (if (kind == Kind.SPRITE) TamaEdits.spriteNames(c) else TamaEdits.clipNames(c)).filter { it != name }
            val near = all.filter { it.substringBeforeLast('.', "") == folder }
            TamaEditorSheets.pickSearch(c, c.getString(R.string.tama_ed_replace_with), near + (all - near.toSet()), c.getString(R.string.tama_ed_delete),
                destructive = true) { done(it) }
            return
        }
        val title = c.getString(when (kind) { Kind.SPRITE -> R.string.tama_ed_delete_sprite; Kind.CLIP -> R.string.tama_ed_delete_animation; Kind.SOUND -> R.string.tama_ed_delete_sound })
        TamaEditorSheets.confirm(c, title, c.getString(R.string.tama_ed_delete)) { done(null) }
    }

    // ---------------------------------------------------------------- pictures

    /** A sprite as a bitmap: dark pixels black, light ones white, clear transparent (for [TamaTheme.filter]) */
    fun bitmap(sprite: TamaEditData.Sprite): Bitmap {
        val flat = sprite.flat()
        val pixels = IntArray(sprite.width * sprite.height) { i ->
            when (flat[i / sprite.width][i % sprite.width]) {
                TamaEditData.DARK -> Color.BLACK
                TamaEditData.LIGHT -> Color.WHITE
                else -> Color.TRANSPARENT
            }
        }
        return Bitmap.createBitmap(pixels, sprite.width, sprite.height, Bitmap.Config.ARGB_8888)
    }

    fun drawable(c: Context, sprite: TamaEditData.Sprite): Drawable = TamaPixelDrawable(bitmap(sprite), TamaTheme.current(c), tile = true, padFraction = 0.14f)
}

/** The Editor's popups, all [Sheet]s */
internal object TamaEditorSheets {

    /** A text popup: [check] gives an error to show (and keeps it open) or null */
    fun askText(c: Context, title: String, initial: String, placeholder: String, ok: String, check: (String) -> String? = { null },
                multiline: Boolean = false, onOk: (String) -> Unit) {
        val ink = c.getColorFromAttr(R.attr.primaryColor)
        val box = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val input = EditText(c).apply {
            setText(initial)
            setSelection(initial.length)
            hint = placeholder
            setTextColor(ink)
            isSingleLine = !multiline
            inputType = if (multiline) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val error = TextView(c, null, 0, R.style.TextSmall).apply { setTextColor(Style.WARNING); visibility = View.GONE }
        box.addView(input)
        box.addView(error)
        val sheet = Sheet(c).setTitle(title).setView(box).showKeyboard()
            .setNegativeButton(c.getString(R.string.tama_ed_cancel), null)
            .setPositiveButton(ok, null)
            .show()
        sheet.getButton(android.content.DialogInterface.BUTTON_POSITIVE)?.setOnClickListener {
            val text = input.text.toString().trim()
            val problem = check(text)
            if (problem != null) {
                error.text = problem
                error.visibility = View.VISIBLE
                return@setOnClickListener
            }
            sheet.dismiss()
            onOk(text)
        }
    }

    /** A number popup ([low]..[high]) */
    fun askNumber(c: Context, title: String, value: Int, low: Int, high: Int, id: String? = null, onOk: (Int) -> Unit) {
        val ink = c.getColorFromAttr(R.attr.primaryColor)
        val input = EditText(c).apply {
            setText(value.toString())
            setSelection(text.length)
            setTextColor(ink)
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val sheet = Sheet(c).setTitle(title).setView(input).keepsTextFor(id).showKeyboard()
            .setNegativeButton(c.getString(R.string.tama_ed_cancel), null)
            .setPositiveButton(c.getString(R.string.tama_ed_save), null)
            .show()
        sheet.getButton(android.content.DialogInterface.BUTTON_POSITIVE)?.setOnClickListener {
            val n = input.text.toString().toIntOrNull()
            if (n == null || n !in low..high) {
                input.error = "$low–$high"
                return@setOnClickListener
            }
            sheet.dismiss()
            onOk(n)
        }
    }

    /** The standard options popup */
    fun options(c: Context, title: String, items: List<String>, chosen: Int, onPick: (Int) -> Unit) {
        Sheet(c).setTitle(title).setMascot(Mascot.SETTINGS)
            .setSingleChoiceItems(items.toTypedArray(), chosen) { d, which -> d.dismiss(); onPick(which) }
            .show()
    }

    /** A plain list of choices */
    fun menu(c: Context, title: String, items: List<String>, onPick: (Int) -> Unit) {
        Sheet(c).setTitle(title).setItems(items.toTypedArray()) { d, which -> d.dismiss(); onPick(which) }.show()
    }

    fun confirm(c: Context, title: String, ok: String, destructive: Boolean = true, onOk: () -> Unit) {
        Sheet(c).setTitle(title).setMascot(Mascot.WARNING).setDestructive(destructive)
            .setNegativeButton(c.getString(R.string.tama_ed_cancel), null)
            .setPositiveButton(ok) { _, _ -> onOk() }
            .show()
    }

    /** A searchable list: typing narrows it; tap one, then [ok] */
    fun pickSearch(c: Context, title: String, items: List<String>, ok: String, destructive: Boolean = false, onPick: (String) -> Unit) {
        val ink = c.getColorFromAttr(R.attr.primaryColor)
        var picked: String? = null
        val list = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(c).apply { addView(list) }
        val search = EditText(c).apply {
            hint = c.getString(R.string.search_hint)
            setTextColor(ink)
            isSingleLine = true
        }
        fun draw(query: String) {
            list.removeAllViews()
            items.filter { it.contains(query, ignoreCase = true) }.take(200).forEach { name ->
                list.addView(TextView(c, null, 0, R.style.TextSmall).apply {
                    text = name
                    textSize = Style.TEXT_BODY
                    setTextColor(ink)
                    alpha = if (picked == null || picked == name) 1f else 0.5f
                    setTypeface(typeface, if (picked == name) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                    gravity = Gravity.CENTER_VERTICAL
                    minHeight = 44.dpToPx()
                    setOnClickListener { picked = name; draw(search.text.toString()) }
                })
            }
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = draw(s.toString())
        })
        draw("")
        val box = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            addView(search)
            addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (c.resources.displayMetrics.heightPixels * 0.35f).toInt()))
        }
        val sheet = Sheet(c).setTitle(title).setView(box).setDestructive(destructive)
            .setNegativeButton(c.getString(R.string.tama_ed_cancel), null)
            .setPositiveButton(ok, null)
            .show()
        sheet.getButton(android.content.DialogInterface.BUTTON_POSITIVE)?.setOnClickListener {
            val p = picked ?: return@setOnClickListener
            sheet.dismiss()
            onPick(p)
        }
    }
}
