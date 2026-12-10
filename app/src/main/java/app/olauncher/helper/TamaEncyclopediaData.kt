package app.olauncher.helper

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure data model, JSON parser, and search for Tama's native encyclopedia (`assets/tama_encyclopedia/encyclopedia.json`).
 * Kept free of Android views so it can be verified directly by unit tests.
 */
object TamaEncyclopediaData {

    data class Encyclopedia(
        val version: Int,
        val revision: String,
        val groups: List<Group>,
        val pages: List<Page>,
        val bySlug: Map<String, Page>,
    )

    data class Group(
        val id: String,
        val title: String,
        val kind: String,
        val slugs: List<String>,
    )

    data class Shot(val img: String, val caption: String)

    data class Table(val columns: List<String>, val rows: List<List<String>>)

    data class RichDetail(val label: String, val value: String, val link: String? = null)

    data class RichRow(
        val icon: String? = null,
        val thumb: String? = null,
        val name: String,
        val link: String? = null,
        val details: List<RichDetail> = emptyList(),
    )

    data class SubTable(
        val title: String,
        val link: String? = null,
        val text: String? = null,
        val columns: List<String> = emptyList(),
        val rows: List<List<String>> = emptyList(),
    )

    data class EvoLink(
        val slug: String,
        val name: String,
        val icon: String? = null,
        val condition: String = "",
    )

    data class EvoCharacter(
        val id: Int,
        val slug: String,
        val name: String,
        val icon: String? = null,
        val to: List<EvoLink> = emptyList(),
    )

    data class EvoStage(
        val stage: Int,
        val name: String,
        val duration: String,
        val characters: List<EvoCharacter>,
    )

    data class EvoOther(
        val id: Int,
        val slug: String,
        val name: String,
        val stageName: String,
        val icon: String? = null,
    )

    data class Evolution(
        val stages: List<EvoStage>,
        val others: List<EvoOther>,
    )

    data class Section(
        val title: String,
        val text: String? = null,
        val items: List<String> = emptyList(),
        val note: String? = null,
        val table: Table? = null,
        val richRows: List<RichRow> = emptyList(),
        val subtables: List<SubTable> = emptyList(),
        val evolution: Evolution? = null,
        val screens: List<Shot> = emptyList(),
    )

    data class AnimFrame(
        val img: String,
        val w: Int,
        val h: Int,
        val feetX: Int,
        val feetY: Int,
        val ms: Int,
    )

    data class Animation(
        val id: String,
        val label: String,
        val applicable: Boolean,
        val mode: String?,
        val caption: String,
        val frames: List<AnimFrame>,
    )

    data class Control(val button: String, val action: String)

    data class Page(
        val slug: String,
        val kind: String,
        val title: String,
        val group: String,
        val groupId: String,
        val intro: String,
        val icon: String? = null,
        val screens: List<Shot> = emptyList(),
        val related: List<String> = emptyList(),
        // Article
        val sections: List<Section> = emptyList(),
        // Character
        val id: Int = -1,
        val stage: Int = -1,
        val stageName: String = "",
        val profile: List<Pair<String, String>> = emptyList(),
        val evolvesFrom: List<EvoLink> = emptyList(),
        val evolvesTo: List<EvoLink> = emptyList(),
        val animations: List<Animation> = emptyList(),
        // Game
        val bit: Int = -1,
        val implemented: Boolean = false,
        val status: String = "",
        val unlock: String = "",
        val unlockFrom: String = "",
        val scoreLabel: String = "",
        val controls: List<Control> = emptyList(),
        val notes: String = "",
        val stakes: Boolean = false,
        val pointsTable: Table? = null,
    ) {
        val searchText: String get() = "$title $intro $group"
    }

    const val KIND_ARTICLE = "article"
    const val KIND_CHARACTER = "character"
    const val KIND_GAME = "game"

    /** Parses [json] produced by `encyclopedia/export_app.py`. */
    fun parse(json: String): Encyclopedia {
        val root = JSONObject(json)
        val version = root.optInt("version", 1)
        val revision = root.optString("revision", "")
        val groups = root.optJSONArray("groups").mapObjects { g ->
            Group(
                id = g.getString("id"),
                title = g.getString("title"),
                kind = g.getString("kind"),
                slugs = g.optJSONArray("slugs").toStringList(),
            )
        }
        val pages = root.optJSONArray("pages").mapObjects { parsePage(it) }
        return Encyclopedia(version, revision, groups, pages, pages.associateBy { it.slug })
    }

    /** Matches [query] across every page's title, intro and group using [ListSearch.filter] word rules. */
    fun search(encyclopedia: Encyclopedia, query: String): List<Page> {
        if (query.isBlank()) return emptyList()
        return ListSearch.filter(encyclopedia.pages, query, section = { false }) { it.searchText }
    }

    /** The sibling page slugs swiped through in `DetailPagerFragment` when [slug] is opened. */
    fun siblingSlugs(encyclopedia: Encyclopedia, slug: String): List<String> {
        val page = encyclopedia.bySlug[slug] ?: return listOf(slug)
        val group = encyclopedia.groups.firstOrNull { it.id == page.groupId }
        val slugs = group?.slugs?.filter { it in encyclopedia.bySlug }.orEmpty()
        return if (slug in slugs) slugs else listOf(slug)
    }

    /** Folder path (`tama/encyclopedia/<groupId>`) that swiping up from [page] returns to. */
    fun folderPath(page: Page): String = "tama/encyclopedia/${page.groupId}"

    private fun parsePage(o: JSONObject): Page = Page(
        slug = o.getString("slug"),
        kind = o.getString("kind"),
        title = o.getString("title"),
        group = o.getString("group"),
        groupId = o.getString("group_id"),
        intro = o.optString("intro", ""),
        icon = o.optNullableString("icon"),
        screens = parseShots(o.optJSONArray("screens")),
        related = o.optJSONArray("related").toStringList(),
        sections = o.optJSONArray("sections").mapObjects { parseSection(it) },
        id = o.optInt("id", -1),
        stage = o.optInt("stage", -1),
        stageName = o.optString("stage_name", ""),
        profile = o.optJSONArray("profile").mapArrays { pair ->
            pair.optString(0, "") to pair.optString(1, "")
        },
        evolvesFrom = o.optJSONArray("evolves_from").mapObjects { parseEvoLink(it) },
        evolvesTo = o.optJSONArray("evolves_to").mapObjects { parseEvoLink(it) },
        animations = o.optJSONArray("animations").mapObjects { parseAnimation(it) },
        bit = o.optInt("bit", -1),
        implemented = o.optBoolean("implemented", false),
        status = o.optString("status", ""),
        unlock = o.optString("unlock", ""),
        unlockFrom = o.optString("unlock_from", ""),
        scoreLabel = o.optString("score_label", ""),
        controls = o.optJSONArray("controls").mapObjects { c ->
            Control(c.getString("button"), c.getString("action"))
        },
        notes = o.optString("notes", ""),
        stakes = o.optBoolean("stakes", false),
        pointsTable = o.optJSONObject("points_table")?.let { parseTable(it) },
    )

    private fun parseSection(o: JSONObject): Section = Section(
        title = o.getString("title"),
        text = o.optNullableString("text"),
        items = o.optJSONArray("items").toStringList(),
        note = o.optNullableString("note"),
        table = o.optJSONObject("table")?.let { parseTable(it) },
        richRows = o.optJSONArray("rich_rows").mapObjects { parseRichRow(it) },
        subtables = o.optJSONArray("subtables").mapObjects { parseSubTable(it) },
        evolution = o.optJSONObject("evolution")?.let { parseEvolution(it) },
        screens = parseShots(o.optJSONArray("screens")),
    )

    private fun parseTable(o: JSONObject): Table = Table(
        columns = o.optJSONArray("columns").toStringList(),
        rows = o.optJSONArray("rows").mapArrays { it.toStringList() },
    )

    private fun parseRichRow(o: JSONObject): RichRow = RichRow(
        icon = o.optNullableString("icon"),
        thumb = o.optNullableString("thumb"),
        name = o.getString("name"),
        link = o.optNullableString("link"),
        details = o.optJSONArray("details").mapObjects { d ->
            RichDetail(
                label = d.optString("label", ""),
                value = d.optString("value", ""),
                link = d.optNullableString("link"),
            )
        },
    )

    private fun parseSubTable(o: JSONObject): SubTable = SubTable(
        title = o.getString("title"),
        link = o.optNullableString("link"),
        text = o.optNullableString("text"),
        columns = o.optJSONArray("columns").toStringList(),
        rows = o.optJSONArray("rows").mapArrays { it.toStringList() },
    )

    private fun parseEvolution(o: JSONObject): Evolution = Evolution(
        stages = o.optJSONArray("stages").mapObjects { s ->
            EvoStage(
                stage = s.getInt("stage"),
                name = s.getString("name"),
                duration = s.optString("duration", ""),
                characters = s.optJSONArray("characters").mapObjects { c ->
                    EvoCharacter(
                        id = c.getInt("id"),
                        slug = c.getString("slug"),
                        name = c.getString("name"),
                        icon = c.optNullableString("icon"),
                        to = c.optJSONArray("to").mapObjects { parseEvoLink(it) },
                    )
                },
            )
        },
        others = o.optJSONArray("others").mapObjects { c ->
            EvoOther(
                id = c.getInt("id"),
                slug = c.getString("slug"),
                name = c.getString("name"),
                stageName = c.optString("stage_name", ""),
                icon = c.optNullableString("icon"),
            )
        },
    )

    private fun parseEvoLink(o: JSONObject): EvoLink = EvoLink(
        slug = o.getString("slug"),
        name = o.getString("name"),
        icon = o.optNullableString("icon"),
        condition = o.optString("condition", ""),
    )

    private fun parseAnimation(o: JSONObject): Animation = Animation(
        id = o.getString("id"),
        label = o.getString("label"),
        applicable = o.optBoolean("applicable", true),
        mode = o.optNullableString("mode"),
        caption = o.optString("caption", ""),
        frames = o.optJSONArray("frames").mapObjects { f ->
            val feet = f.optJSONArray("feet")
            AnimFrame(
                img = f.getString("img"),
                w = f.getInt("w"),
                h = f.getInt("h"),
                feetX = feet?.optInt(0, 0) ?: 0,
                feetY = feet?.optInt(1, 0) ?: 0,
                ms = f.optInt("ms", 500),
            )
        },
    )

    private fun parseShots(arr: JSONArray?): List<Shot> =
        arr.mapObjects { Shot(it.getString("img"), it.optString("caption", "")) }

    private fun JSONObject.optNullableString(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return List(length()) { optString(it, "") }
    }

    private inline fun <T> JSONArray?.mapObjects(transform: (JSONObject) -> T): List<T> {
        if (this == null) return emptyList()
        return List(length()) { transform(getJSONObject(it)) }
    }

    private inline fun <T> JSONArray?.mapArrays(transform: (JSONArray) -> T): List<T> {
        if (this == null) return emptyList()
        return List(length()) { transform(getJSONArray(it)) }
    }
}
