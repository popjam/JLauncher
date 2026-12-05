package app.olauncher.ui

/**
 * The newsletter's pictures: its project colour and icon (its header banner is ProjectArt's), and each
 * subreddit's pixel icon and colour in its issues' lists.
 */
object NewsletterArt {

    /** The Newsletter project's colour */
    const val COLOR = Style.Palette.CORAL

    /** The Newsletter project's icon: a folded newspaper */
    val ICON = StatIcons.NEWSPAPER

    // --- Subreddits ---

    /** A plus, for Add subreddit */
    val ADD = listOf(
        "...........",
        ".....X.....",
        ".....X.....",
        ".....X.....",
        ".....X.....",
        ".XXXXXXXXX.",
        ".....X.....",
        ".....X.....",
        ".....X.....",
        ".....X.....",
        "...........",
    ).joinToString("\n")

    /** Colours a subreddit can be, picked by its name so it's always the same */
    private val PALETTE = listOf(
        Style.Palette.TEAL, Style.Palette.SKY, Style.Palette.BLUE, Style.Palette.INDIGO, Style.Palette.LAVENDER,
        Style.Palette.PURPLE, Style.Palette.MAGENTA, Style.Palette.PINK, Style.Palette.CORAL, Style.Palette.ORANGE,
        Style.Palette.GOLD, Style.Palette.LIME, Style.Palette.GREEN, Style.Palette.MINT, Style.Palette.CYAN, Style.Palette.BROWN,
    )

    fun color(subreddit: String): Int = PALETTE[Math.floorMod(stableHash(subreddit.lowercase()), PALETTE.size)]

    /** A hash of [text] that's the same on every phone and version (String.hashCode is, but say so) */
    private fun stableHash(text: String): Int = text.fold(7) { h, c -> h * 31 + c.code }

    /** Themes by what a subreddit's name has in it, first match wins */
    private val THEMES: List<Pair<List<String>, String>> = listOf(
        listOf("news", "politic", "europe", "australia", "world") to StatIcons.NEWSPAPER,
        listOf("science", "space", "physics", "biology", "askscience", "chemistry", "nasa") to StatIcons.BULB,
        listOf("tech", "programm", "coding", "android", "apple", "linux", "python", "kotlin", "javascript", "dev", "gadget", "computer") to StatIcons.CODE,
        listOf("music", "listentothis", "song", "band", "hiphop", "jazz") to StatIcons.MUSIC,
        listOf("book", "read", "writing", "literature", "history") to StatIcons.BOOK,
        listOf("money", "finance", "invest", "stock", "econom", "frugal", "personalfinance") to StatIcons.MONEY,
        listOf("fitness", "gym", "running", "sport", "nba", "nfl", "soccer", "football", "climb", "cycling") to StatIcons.DUMBBELL,
        listOf("food", "cook", "recipe", "coffee", "baking", "eat") to StatIcons.COFFEE,
        listOf("game", "gaming", "nintendo", "playstation", "xbox", "steam", "boardgame") to StatIcons.DIAMOND,
        listOf("movie", "film", "television", "tv", "netflix", "series") to StatIcons.TV,
        listOf("health", "medic", "mental", "psych", "meditat", "sleep") to StatIcons.HEART,
        listOf("weather", "climate", "earth", "nature", "garden") to StatIcons.SUN,
        listOf("ask", "explain", "eli5", "todayilearned", "til", "outoftheloop", "nostupidquestions") to StatIcons.CHAT,
        listOf("home", "diy", "interior", "house") to StatIcons.HOME,
        listOf("phone", "mobile") to StatIcons.PHONE,
    )

    /** The subreddit's pixel icon: one from a small set by a word in its name, else its first letter */
    fun icon(subreddit: String): String {
        val name = subreddit.lowercase().removePrefix("r/")
        THEMES.firstOrNull { (words, _) -> words.any { name.contains(it) } }?.let { return it.second }
        return letter(name.firstOrNull { it.isLetterOrDigit() } ?: '?')
    }

    /** [c] as an 11x11 icon: a 5x7 letter in a rounded frame */
    fun letter(c: Char): String {
        val glyph = GLYPHS[c.uppercaseChar()] ?: GLYPHS.getValue('?')
        val rows = MutableList(11) { CharArray(11) { '.' } }
        // The frame: a rounded square
        for (i in 1..9) { rows[0][i] = 'X'; rows[10][i] = 'X'; rows[i][0] = 'X'; rows[i][10] = 'X' }
        glyph.forEachIndexed { y, line -> line.forEachIndexed { x, ch -> if (ch == 'X') rows[2 + y][3 + x] = 'X' } }
        return rows.joinToString("\n") { String(it) }
    }

    private val GLYPHS: Map<Char, List<String>> = mapOf(
        'A' to listOf(".XXX.", "X...X", "X...X", "XXXXX", "X...X", "X...X", "X...X"),
        'B' to listOf("XXXX.", "X...X", "X...X", "XXXX.", "X...X", "X...X", "XXXX."),
        'C' to listOf(".XXX.", "X...X", "X....", "X....", "X....", "X...X", ".XXX."),
        'D' to listOf("XXXX.", "X...X", "X...X", "X...X", "X...X", "X...X", "XXXX."),
        'E' to listOf("XXXXX", "X....", "X....", "XXXX.", "X....", "X....", "XXXXX"),
        'F' to listOf("XXXXX", "X....", "X....", "XXXX.", "X....", "X....", "X...."),
        'G' to listOf(".XXX.", "X...X", "X....", "X.XXX", "X...X", "X...X", ".XXXX"),
        'H' to listOf("X...X", "X...X", "X...X", "XXXXX", "X...X", "X...X", "X...X"),
        'I' to listOf(".XXX.", "..X..", "..X..", "..X..", "..X..", "..X..", ".XXX."),
        'J' to listOf("..XXX", "...X.", "...X.", "...X.", "...X.", "X..X.", ".XX.."),
        'K' to listOf("X...X", "X..X.", "X.X..", "XX...", "X.X..", "X..X.", "X...X"),
        'L' to listOf("X....", "X....", "X....", "X....", "X....", "X....", "XXXXX"),
        'M' to listOf("X...X", "XX.XX", "X.X.X", "X.X.X", "X...X", "X...X", "X...X"),
        'N' to listOf("X...X", "X...X", "XX..X", "X.X.X", "X..XX", "X...X", "X...X"),
        'O' to listOf(".XXX.", "X...X", "X...X", "X...X", "X...X", "X...X", ".XXX."),
        'P' to listOf("XXXX.", "X...X", "X...X", "XXXX.", "X....", "X....", "X...."),
        'Q' to listOf(".XXX.", "X...X", "X...X", "X...X", "X.X.X", "X..X.", ".XX.X"),
        'R' to listOf("XXXX.", "X...X", "X...X", "XXXX.", "X.X..", "X..X.", "X...X"),
        'S' to listOf(".XXXX", "X....", "X....", ".XXX.", "....X", "....X", "XXXX."),
        'T' to listOf("XXXXX", "..X..", "..X..", "..X..", "..X..", "..X..", "..X.."),
        'U' to listOf("X...X", "X...X", "X...X", "X...X", "X...X", "X...X", ".XXX."),
        'V' to listOf("X...X", "X...X", "X...X", "X...X", "X...X", ".X.X.", "..X.."),
        'W' to listOf("X...X", "X...X", "X...X", "X.X.X", "X.X.X", "X.X.X", ".X.X."),
        'X' to listOf("X...X", "X...X", ".X.X.", "..X..", ".X.X.", "X...X", "X...X"),
        'Y' to listOf("X...X", "X...X", ".X.X.", "..X..", "..X..", "..X..", "..X.."),
        'Z' to listOf("XXXXX", "....X", "...X.", "..X..", ".X...", "X....", "XXXXX"),
        '0' to listOf(".XXX.", "X...X", "X..XX", "X.X.X", "XX..X", "X...X", ".XXX."),
        '1' to listOf("..X..", ".XX..", "..X..", "..X..", "..X..", "..X..", ".XXX."),
        '2' to listOf(".XXX.", "X...X", "....X", "...X.", "..X..", ".X...", "XXXXX"),
        '3' to listOf("XXXX.", "....X", "....X", ".XXX.", "....X", "....X", "XXXX."),
        '4' to listOf("...X.", "..XX.", ".X.X.", "X..X.", "XXXXX", "...X.", "...X."),
        '5' to listOf("XXXXX", "X....", "XXXX.", "....X", "....X", "X...X", ".XXX."),
        '6' to listOf(".XXX.", "X....", "X....", "XXXX.", "X...X", "X...X", ".XXX."),
        '7' to listOf("XXXXX", "....X", "...X.", "..X..", ".X...", ".X...", ".X..."),
        '8' to listOf(".XXX.", "X...X", "X...X", ".XXX.", "X...X", "X...X", ".XXX."),
        '9' to listOf(".XXX.", "X...X", "X...X", ".XXXX", "....X", "....X", ".XXX."),
        '?' to listOf(".XXX.", "X...X", "....X", "...X.", "..X..", ".....", "..X.."),
    )
}
