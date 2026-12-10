package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TamaEncyclopediaDataTest {

    private val sampleJson = """
        {
          "version": 1,
          "revision": "abc123",
          "groups": [
            {"id": "games", "title": "Games", "kind": "games", "slugs": ["games", "games/17", "games/58"]},
            {"id": "characters", "title": "Characters", "kind": "characters", "slugs": ["characters/5", "characters/6"]},
            {"id": "daily-care", "title": "Daily care", "kind": "articles", "slugs": ["food", "stats"]}
          ],
          "pages": [
            {
              "slug": "games",
              "kind": "article",
              "title": "The games room",
              "group": "Games",
              "group_id": "games",
              "intro": "Every game, how it unlocks and how it scores.",
              "icon": "img/act.png",
              "screens": [{"img": "img/s1.png", "caption": "Games"}],
              "sections": [
                {
                  "title": "How games unlock",
                  "text": "Each stage has its own pool.",
                  "table": {"columns": ["Stage", "New games", "Pool"], "rows": [["Child", "2", "Jumping Rope"]]},
                  "note": "A new generation starts with no games."
                }
              ],
              "related": ["points"]
            },
            {
              "slug": "games/17",
              "kind": "game",
              "id": 17,
              "bit": 0,
              "title": "Jumping Rope",
              "group": "Games",
              "group_id": "games",
              "intro": "Time your jumps.",
              "icon": "img/act.png",
              "implemented": true,
              "status": "Playable",
              "unlock": "Child stage.",
              "unlock_from": "child",
              "score_label": "Jumps",
              "screens": [{"img": "img/g1.png", "caption": "Jump"}],
              "controls": [
                {"button": "A", "action": "Jump."},
                {"button": "B", "action": "Jump."},
                {"button": "C", "action": "Jump."},
                {"button": "D", "action": "Stop."}
              ],
              "notes": "Crosses at 75%.",
              "stakes": false,
              "points_table": {"columns": ["Jumps", "Points earned"], "rows": [["1–4", "10 points"]]},
              "related": ["games"]
            },
            {
              "slug": "games/58",
              "kind": "game",
              "id": 58,
              "bit": 5,
              "title": "Blackjack",
              "group": "Games",
              "group_id": "games",
              "intro": "Played for your points.",
              "icon": "img/act.png",
              "implemented": true,
              "status": "Playable",
              "unlock": "Adult stage.",
              "unlock_from": "adult",
              "score_label": "Hands",
              "screens": [{"img": "img/g2.png", "caption": "Bet"}],
              "controls": [
                {"button": "A", "action": "Smaller."},
                {"button": "B", "action": "Bigger."},
                {"button": "C", "action": "Deal."},
                {"button": "D", "action": "Cancel."}
              ],
              "notes": "",
              "stakes": true,
              "points_table": null,
              "related": ["games"]
            },
            {
              "slug": "characters/5",
              "kind": "character",
              "id": 5,
              "title": "Tamatchi",
              "group": "Characters",
              "group_id": "characters",
              "intro": "A teen form.",
              "stage": 3,
              "stage_name": "Teen",
              "icon": "img/c5.png",
              "screens": [{"img": "img/cs5.png", "caption": "Tamatchi"}],
              "profile": [["Life stage", "Teen"], ["Initial weight", "15 g"]],
              "evolves_from": [],
              "evolves_to": [{"id": 6, "slug": "characters/6", "name": "Mametchi", "icon": "img/c6.png", "condition": "Good care"}],
              "animations": [
                {"id": "idle", "label": "Idle", "applicable": true, "mode": "loop", "caption": "2 frames · loop",
                 "frames": [{"img": "img/f1.png", "w": 16, "h": 16, "feet": [8, 15], "ms": 400}]}
              ],
              "related": ["characters"]
            },
            {
              "slug": "characters/6",
              "kind": "character",
              "id": 6,
              "title": "Mametchi",
              "group": "Characters",
              "group_id": "characters",
              "intro": "An adult form.",
              "stage": 4,
              "stage_name": "Adult",
              "icon": "img/c6.png",
              "screens": [{"img": "img/cs6.png", "caption": "Mametchi"}],
              "profile": [["Life stage", "Adult"]],
              "evolves_from": [{"id": 5, "slug": "characters/5", "name": "Tamatchi", "icon": "img/c5.png", "condition": "Good care"}],
              "evolves_to": [],
              "animations": [],
              "related": ["characters"]
            },
            {
              "slug": "food",
              "kind": "article",
              "title": "Meals & snacks",
              "group": "Daily care",
              "group_id": "daily-care",
              "intro": "Feed meals for hunger and snacks for happiness.",
              "icon": "img/food.png",
              "screens": [{"img": "img/f0.png", "caption": "Choosing a meal"}],
              "sections": [
                {
                  "title": "Every food",
                  "rich_rows": [
                    {
                      "icon": "img/bread.png",
                      "name": "Bread",
                      "details": [
                        {"label": "Menu", "value": "Meal"},
                        {"label": "Where", "value": "Corner Shop, 50 points", "link": "corner-shop"}
                      ]
                    }
                  ]
                }
              ],
              "related": ["stats"]
            },
            {
              "slug": "stats",
              "kind": "article",
              "title": "Health & stats",
              "group": "Daily care",
              "group_id": "daily-care",
              "intro": "Check needs, energy and lives.",
              "icon": "img/stats.png",
              "screens": [{"img": "img/st0.png", "caption": "Hungry and happy"}],
              "sections": [
                {
                  "title": "Family tree",
                  "evolution": {
                    "stages": [
                      {"stage": 3, "name": "Teen", "duration": "2 days", "characters": [
                        {"id": 5, "slug": "characters/5", "name": "Tamatchi", "icon": "img/c5.png",
                         "to": [{"slug": "characters/6", "name": "Mametchi", "condition": "Good care"}]}
                      ]}
                    ],
                    "others": [
                      {"id": 1, "slug": "characters/1", "name": "Kutchipatchi", "stage_name": "Adult", "icon": "img/c1.png"}
                    ]
                  }
                }
              ],
              "related": ["food"]
            }
          ]
        }
    """.trimIndent()

    @Test
    fun parsesAllKindsGroupsAndStructuredSections() {
        val enc = TamaEncyclopediaData.parse(sampleJson)
        assertEquals(1, enc.version)
        assertEquals("abc123", enc.revision)
        assertEquals(3, enc.groups.size)
        assertEquals(7, enc.pages.size)

        val rope = enc.bySlug["games/17"]
        assertNotNull(rope)
        assertEquals(0, rope!!.bit)
        assertTrue(rope.implemented)
        assertFalse(rope.stakes)
        assertEquals(4, rope.controls.size)
        assertEquals("10 points", rope.pointsTable?.rows?.first()?.get(1))

        val bj = enc.bySlug["games/58"]!!
        assertTrue(bj.stakes)
        assertEquals(null, bj.pointsTable)

        val tamatchi = enc.bySlug["characters/5"]!!
        assertEquals("Teen", tamatchi.stageName)
        assertEquals(1, tamatchi.evolvesTo.size)
        assertEquals("Good care", tamatchi.evolvesTo.first().condition)
        assertEquals(1, tamatchi.animations.first().frames.size)
        assertEquals(8, tamatchi.animations.first().frames.first().feetX)

        val food = enc.bySlug["food"]!!
        assertEquals("corner-shop", food.sections.first().richRows.first().details[1].link)

        val stats = enc.bySlug["stats"]!!
        val evo = stats.sections.first().evolution!!
        assertEquals("2 days", evo.stages.first().duration)
        assertEquals("Kutchipatchi", evo.others.first().name)
    }

    @Test
    fun searchMatchesTitleIntroAndGroupAcrossTree() {
        val enc = TamaEncyclopediaData.parse(sampleJson)
        assertTrue(TamaEncyclopediaData.search(enc, "   ").isEmpty())
        assertEquals(listOf("games/17"), TamaEncyclopediaData.search(enc, "jumping").map { it.slug })
        assertEquals(listOf("food"), TamaEncyclopediaData.search(enc, "happiness").map { it.slug })
        assertEquals(listOf("food", "stats"), TamaEncyclopediaData.search(enc, "daily care").map { it.slug })
        assertEquals(listOf("characters/5"), TamaEncyclopediaData.search(enc, "characters teen").map { it.slug })
        assertTrue(TamaEncyclopediaData.search(enc, "nonexistent").isEmpty())
    }

    @Test
    fun siblingSlugsAndFolderPathMatchGroup() {
        val enc = TamaEncyclopediaData.parse(sampleJson)
        assertEquals(listOf("games", "games/17", "games/58"), TamaEncyclopediaData.siblingSlugs(enc, "games"))
        assertEquals(listOf("games", "games/17", "games/58"), TamaEncyclopediaData.siblingSlugs(enc, "games/17"))
        assertEquals(listOf("characters/5", "characters/6"), TamaEncyclopediaData.siblingSlugs(enc, "characters/6"))
        assertEquals(listOf("food", "stats"), TamaEncyclopediaData.siblingSlugs(enc, "stats"))
        assertEquals("tama/encyclopedia/daily-care", TamaEncyclopediaData.folderPath(enc.bySlug["stats"]!!))
        assertEquals("tama/encyclopedia/games", TamaEncyclopediaData.folderPath(enc.bySlug["games/17"]!!))
    }
}
