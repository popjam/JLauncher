package app.olauncher.ui

object AppIcons {

    class Icon(val name: String, val grid: String, val color: String, val packages: List<String> = emptyList(), val labels: List<String> = listOf(name))

    private fun grid(vararg rows: String) = rows.joinToString("\n")

    private fun packages(vararg names: String) = names.toList()

    val ALL: List<Icon> = listOf(
        Icon("messages", grid("...........", ".XXXXXXXXX.", "XXXXXXXXXXX", "XX.......XX", "XX.X.X.X.XX", "XX.......XX", "XXXXXXXXXXX", ".XXXXXXXXX.", "..XX.......", ".XX........", "..........."),
            "#7FB2FF", packages("com.google.android.apps.messaging", "com.samsung.android.messaging", "com.android.messaging", "com.android.mms")),
        Icon("whatsapp", grid("...XXXXX...", ".XX.....XX.", ".X.XX....X.", "X..XX.....X", "X..X......X", "X..XX.....X", "X...XXXXX.X", "X....XXX..X", ".X.......X.", ".X.X....XX.", "XXX.XXXX..."),
            "#5FD068", packages("com.whatsapp", "com.whatsapp.w4b")),
        Icon("gmail", grid("...........", "XXXXXXXXXXX", "XX.......XX", "X.X.....X.X", "X..X...X..X", "X...X.X...X", "X....X....X", "X.........X", "X.........X", "XXXXXXXXXXX", "..........."),
            "#F0625A", packages("com.google.android.gm", "com.microsoft.office.outlook"), listOf("gmail", "email", "mail", "outlook")),
        Icon("notes", grid(".XXXXXXX...", ".X.....XX..", ".X.....XXX.", ".X.......X.", ".X.XXXXX.X.", ".X.......X.", ".X.XXXXX.X.", ".X.......X.", ".X.XXX...X.", ".X.......X.", ".XXXXXXXXX."),
            "#F2C14E", packages("com.google.android.keep", "com.samsung.android.app.notes", "com.microsoft.office.onenote", "org.fossify.notes", "notion.id", "md.obsidian"),
            listOf("notes", "keep", "keep notes", "google keep")),
        Icon("maps", grid("...XXXXX...", "..XXXXXXX..", ".XXX...XXX.", ".XX.....XX.", ".XX.....XX.", ".XXX...XXX.", "..XXXXXXX..", "...XXXXX...", "....XXX....", ".....X.....", "..........."),
            "#4DB6AC", packages("com.google.android.apps.maps", "com.waze"), listOf("maps", "google maps")),
        Icon("photos", grid("XXXXXXXXXXX", "X.........X", "X.......XXX", "X.......XXX", "X..X......X", "X.XXX.....X", "XXXXXX.X..X", "XXXXXXXXX.X", "XXXXXXXXXXX", "XXXXXXXXXXX", "..........."),
            "#C58AF9", packages("com.google.android.apps.photos", "com.sec.android.gallery3d", "com.android.gallery3d"), listOf("photos", "gallery")),
        Icon("bitwarden", grid(".XXXXXXXXX.", ".X...XXXXX.", ".X...XXXXX.", ".X...XXXXX.", ".X...XXXXX.", ".X...XXXXX.", ".XX..XXXX..", "..X..XXXX..", "...X.XXX...", "....XXX....", ".....X....."),
            "#6F9BFF", packages("com.x8bit.bitwarden", "com.bitwarden.authenticator")),
        Icon("wallet", grid("...........", ".XXXXXXXX..", "X.......X..", "XXXXXXXXXX.", "X.........X", "X......XXXX", "X......X.XX", "X......XXXX", "X.........X", "XXXXXXXXXX.", "..........."),
            "#FF9A6B", packages("com.google.android.apps.walletnfcrel", "com.samsung.android.spay"), listOf("wallet", "google wallet")),
        Icon("firefox", grid("..X..XX....", ".XX..XXX...", ".XXXXXXXX..", "XXXXXXXXXX.", "XXXX...XXX.", "XXX.....XXX", "XXX.....XXX", "XXXX...XXX.", ".XXXXXXXXX.", "..XXXXXXX..", "....XXX...."),
            "#FF8A3D", packages("org.mozilla.firefox", "org.mozilla.fenix", "org.mozilla.firefox_beta", "org.mozilla.focus")),
        Icon("chatgpt", grid("....XXX....", "..XX...XX..", ".X..X.X..X.", ".X.X...X.X.", "X.X..X..X.X", "X...XXX...X", "X.X..X..X.X", ".X.X...X.X.", ".X..X.X..X.", "..XX...XX..", "....XXX...."),
            "#5CC9A7", packages("com.openai.chatgpt")),
        Icon("t3 code", grid("...........", "XXXXX.XXXX.", "XXXXX.XXXXX", "..X......XX", "..X......XX", "..X....XXX.", "..X......XX", "..X......XX", "..X...XXXXX", "..X...XXXX.", "..........."),
            "#B39DFF", packages("com.t3tools.t3code"), listOf("t3 code", "t3")),
        Icon("messenger", grid("...XXXXX...", ".XXXXXXXXX.", "XXXXXXXXXXX", "XXXX.XXX.XX", "XXX...X..XX", "XX..X...XXX", "XX.XXX.XXXX", "XXXXXXXXXXX", ".XXXXXXXXX.", ".XXXXXXX...", ".XX........"),
            "#5E9BFF", packages("com.facebook.orca", "com.facebook.mlite")),
        Icon("cart", grid("...........", "XX.........", ".X.........", ".XXXXXXXXXX", ".X.X.X.X.X.", ".XXXXXXXXX.", ".X.X.X.X.X.", ".XXXXXXXX..", ".X.........", ".XXXXXXXX..", "..XX...XX.."),
            "#F0625A", packages("com.coles.android.shopmate", "com.woolworths"), listOf("coles", "woolworths", "aldi")),
        Icon("car", grid("...........", "...XXXXX...", "..X..X..X..", "..X..X..X..", ".XXXXXXXXX.", "XXXXXXXXXXX", "X.XXXXXXX.X", "XXXXXXXXXXX", "XXXXXXXXXXX", ".XX.....XX.", "..........."),
            "#FF9A4D", packages("com.didiglobal.passenger", "com.ubercab"), listOf("didi", "uber")),
        Icon("drive", grid("...........", "....XXX....", "...XXXXX...", "...XX.XX...", "..XX...XX..", "..XX...XX..", ".XX.....XX.", ".XXXXXXXXX.", "XXXXXXXXXXX", "XXXXXXXXXXX", "..........."),
            "#F2C14E", packages("com.google.android.apps.docs"), listOf("drive", "google drive")),
        Icon("life360", grid("..XXXXXXX..", ".X.......X.", "X...XXX...X", "X...XXX...X", "X....X....X", "X..XXXXX..X", "X.XXXXXXX.X", ".X.......X.", "..X.....X..", "...XX.XX...", ".....X....."),
            "#B07CFF", packages("com.life360.android.safetymapd")),
        Icon("spotify", grid("...XXXXX...", ".XXXXXXXXX.", ".XX.....XX.", "XX.XXXXX.XX", "XXXX...XXXX", "XXX.XXX.XXX", "XXXXXXXXXXX", "XXXX...XXXX", ".XX.XXX.XX.", ".XXXXXXXXX.", "...XXXXX..."),
            "#1ED760", packages("com.spotify.music")),
        Icon("commbank", grid(".....X.....", "....XXX....", "...XXXXX...", "..XXXXXXX..", ".XXXXXXX...", "XXXXXXX...X", ".XXXXX...X.", "..XXX...X..", "...X...X...", "....X.X....", ".....X....."),
            "#FFCC33", packages("com.commbank.netbank"), listOf("commbank", "netbank")),
        Icon("parcel", grid("...........", ".XXXXXXXXX.", "X...XXX...X", "X...XXX...X", "XXXXXXXXXXX", "X...XXX...X", "X....X....X", "X.........X", "X.........X", "XXXXXXXXXXX", "..........."),
            "#F0625A", packages("au.com.auspost.android"), listOf("auspost", "australia post")),
        Icon("instapaper", grid("...........", "..XXXXXXX..", "...XXXXX...", "....XXX....", "....XXX....", "....XXX....", "....XXX....", "....XXX....", "...XXXXX...", "..XXXXXXX..", "..........."),
            "#E6E6E6", packages("com.instapaper.android")),
        Icon("health", grid("...........", "..XX...XX..", ".XXXX.XXXX.", "XXXXX.XXXXX", "XXXXX.XXXXX", "XXX.....XXX", ".XXXX.XXXX.", "..XXX.XXX..", "...XXXXX...", "....XXX....", ".....X....."),
            "#F0719B", emptyList(), listOf("ahm", "health", "medibank")),
        Icon("bolt", grid("......XX...", ".....XX....", "....XXX....", "...XXX.....", "..XXXXXXX..", ".....XXX...", "....XXX....", "....XX.....", "...XX......", "...X.......", "..........."),
            "#4DD0E1", emptyList(), listOf("agl", "origin", "energyaustralia")),
        Icon("files", grid("...........", ".XXXX......", "XXXXXX.....", "XXXXXXXXXXX", "X.........X", "X.........X", "X.........X", "X.........X", "X.........X", "XXXXXXXXXXX", "..........."),
            "#64B5F6", packages("com.google.android.apps.nbu.files", "com.google.android.documentsui", "com.android.documentsui", "com.sec.android.app.myfiles"),
            listOf("files", "my files", "file manager")),
        Icon("goosepipe", grid("...XXX.....", "..XX.XX....", "XXXXXXX....", "....XXX....", "....XX.....", "....XX...X.", "...XXXXXXXX", "..XXXXXXXXX", "..XXXXXXXX.", "...XXXXXX..", ".....X.X..."),
            "#FFB74D"),
        Icon("phone", grid(".XXX.......", "XXXX.......", "XXXXX......", "XXXX.......", ".XXX.......", ".XXXX......", "..XXXX.X...", "...XXXXXXX.", "....XXXXXXX", ".....XXXXXX", "......XXXX."),
            "#5FD068", packages("com.google.android.dialer", "com.android.dialer", "com.samsung.android.dialer")),
        Icon("camera", grid("...........", "...XXXXX...", "XXXXXXXXXXX", "XXXX...XX.X", "XXX.....XXX", "XXX..X..XXX", "XXX.....XXX", "XXXX...XXXX", "XXXXXXXXXXX", "...........", "..........."),
            "#90A4AE", packages("com.android.camera", "com.android.camera2", "com.google.android.GoogleCamera", "com.sec.android.app.camera")),
        Icon("calendar", grid("..X.....X..", "..X.....X..", "XXXXXXXXXXX", "XXXXXXXXXXX", "X.........X", "X.X.X.X.X.X", "X.........X", "X.X.X.X.X.X", "X.........X", "XXXXXXXXXXX", "..........."),
            "#64B5F6", packages("com.google.android.calendar", "com.android.calendar", "com.samsung.android.calendar")),
        Icon("clock", grid("...XXXXX...", ".XX.....XX.", ".X...X...X.", "X....X....X", "X....X....X", "X....XXXX.X", "X.........X", "X.........X", ".X.......X.", ".XX.....XX.", "...XXXXX..."),
            "#7986CB", packages("com.google.android.deskclock", "com.android.deskclock", "com.sec.android.app.clockpackage")),
        Icon("settings", StatIcons.GEAR, "#90A4AE", packages("com.android.settings")),
        Icon("youtube", grid("...........", ".XXXXXXXXX.", "XXXXXXXXXXX", "XXXX.XXXXXX", "XXXX..XXXXX", "XXXX...XXXX", "XXXX..XXXXX", "XXXX.XXXXXX", "XXXXXXXXXXX", ".XXXXXXXXX.", "..........."),
            "#F0625A", packages("com.google.android.youtube")),
        Icon("globe", grid("...XXXXX...", ".XX..X..XX.", ".X..X.X..X.", "X...X.X...X", "XXXXXXXXXXX", "X...X.X...X", "XXXXXXXXXXX", "X...X.X...X", ".X..X.X..X.", ".XX..X..XX.", "...XXXXX..."),
            "#4FC3F7", packages("com.android.chrome", "com.brave.browser", "com.microsoft.emmx", "com.duckduckgo.mobile.android"), listOf("chrome", "browser")),
        Icon("star", grid(".....X.....", ".....X.....", "....XXX....", "....XXX....", "XXXXXXXXXXX", ".XXXXXXXXX.", "..XXXXXXX..", "...XXXXX...", "..XXX.XXX..", "..X.....X..", "..........."), "#FFD54F"),
        Icon("game", grid("...........", "...........", ".XXXXXXXXX.", "XXXXXXXXXXX", "XX.XXXXX.XX", "X...XXXXXXX", "XX.XXXX.XXX", "XXXXXXXXXXX", "XXXX...XXXX", ".XX.....XX.", "..........."), "#81C784"),
        Icon("music", StatIcons.MUSIC, "#4DD0E1"),
        Icon("heart", StatIcons.HEART, "#F06292"),
        Icon("book", StatIcons.BOOK, "#A1887F"),
        Icon("news", StatIcons.NEWSPAPER, "#90A4AE"),
        Icon("home", StatIcons.HOME, "#FFB74D"),
        Icon("tv", StatIcons.TV, "#7986CB"),
        Icon("laptop", StatIcons.LAPTOP, "#90A4AE"),
        Icon("dumbbell", StatIcons.DUMBBELL, "#4DB6AC"),
        Icon("coffee", StatIcons.COFFEE, "#A1887F"),
        Icon("bulb", StatIcons.BULB, "#FFD54F"),
        Icon("code", StatIcons.CODE, "#7986CB"),
        Icon("briefcase", StatIcons.BRIEFCASE, "#A1887F"),
        Icon("money", StatIcons.MONEY, "#81C784"),
    )

    private val byName = ALL.associateBy { it.name }
    private val byPackage = ALL.flatMap { icon -> icon.packages.map { it to icon } }.toMap()
    private val byLabel = ALL.flatMap { icon -> (icon.labels + icon.name).distinct().map { it to icon } }.toMap()

    fun named(name: String?): Icon? = name?.let { byName[it.trim().lowercase()] }

    fun builtIn(pkg: String, label: String): Icon? = byPackage[pkg] ?: byLabel[label.trim().lowercase()]

    private val LETTERS: Map<Char, String> = mapOf(
        'A' to ".XXX.|X...X|X...X|XXXXX|X...X|X...X|X...X", 'B' to "XXXX.|X...X|X...X|XXXX.|X...X|X...X|XXXX.",
        'C' to ".XXX.|X...X|X....|X....|X....|X...X|.XXX.", 'D' to "XXXX.|X...X|X...X|X...X|X...X|X...X|XXXX.",
        'E' to "XXXXX|X....|X....|XXXX.|X....|X....|XXXXX", 'F' to "XXXXX|X....|X....|XXXX.|X....|X....|X....",
        'G' to ".XXX.|X...X|X....|X.XXX|X...X|X...X|.XXX.", 'H' to "X...X|X...X|X...X|XXXXX|X...X|X...X|X...X",
        'I' to "XXXXX|..X..|..X..|..X..|..X..|..X..|XXXXX", 'J' to "..XXX|...X.|...X.|...X.|...X.|X..X.|.XX..",
        'K' to "X...X|X..X.|X.X..|XX...|X.X..|X..X.|X...X", 'L' to "X....|X....|X....|X....|X....|X....|XXXXX",
        'M' to "X...X|XX.XX|X.X.X|X.X.X|X...X|X...X|X...X", 'N' to "X...X|XX..X|X.X.X|X..XX|X...X|X...X|X...X",
        'O' to ".XXX.|X...X|X...X|X...X|X...X|X...X|.XXX.", 'P' to "XXXX.|X...X|X...X|XXXX.|X....|X....|X....",
        'Q' to ".XXX.|X...X|X...X|X...X|X.X.X|X..X.|.XX.X", 'R' to "XXXX.|X...X|X...X|XXXX.|X.X..|X..X.|X...X",
        'S' to ".XXXX|X....|X....|.XXX.|....X|....X|XXXX.", 'T' to "XXXXX|..X..|..X..|..X..|..X..|..X..|..X..",
        'U' to "X...X|X...X|X...X|X...X|X...X|X...X|.XXX.", 'V' to "X...X|X...X|X...X|X...X|X...X|.X.X.|..X..",
        'W' to "X...X|X...X|X...X|X.X.X|X.X.X|XX.XX|X...X", 'X' to "X...X|X...X|.X.X.|..X..|.X.X.|X...X|X...X",
        'Y' to "X...X|X...X|.X.X.|..X..|..X..|..X..|..X..", 'Z' to "XXXXX|....X|...X.|..X..|.X...|X....|XXXXX",
        '0' to ".XXX.|X...X|X..XX|X.X.X|XX..X|X...X|.XXX.", '1' to "..X..|.XX..|..X..|..X..|..X..|..X..|.XXX.",
        '2' to ".XXX.|X...X|....X|...X.|..X..|.X...|XXXXX", '3' to "XXXX.|....X|....X|.XXX.|....X|....X|XXXX.",
        '4' to "...X.|..XX.|.X.X.|X..X.|XXXXX|...X.|...X.", '5' to "XXXXX|X....|XXXX.|....X|....X|X...X|.XXX.",
        '6' to ".XXX.|X....|X....|XXXX.|X...X|X...X|.XXX.", '7' to "XXXXX|....X|...X.|..X..|..X..|..X..|..X..",
        '8' to ".XXX.|X...X|X...X|.XXX.|X...X|X...X|.XXX.", '9' to ".XXX.|X...X|X...X|.XXXX|....X|....X|.XXX.",
    )
    private const val DOT = ".....|.....|.XXX.|.XXX.|.XXX.|.....|....."

    fun letterFor(label: String): Char? = java.text.Normalizer.normalize(label, java.text.Normalizer.Form.NFD).uppercase().firstOrNull { it in LETTERS }

    private val framed = java.util.concurrent.ConcurrentHashMap<Char, String>()

    fun letter(label: String): String {
        val c = letterFor(label)
        return framed.getOrPut(c ?: ' ') {
            val rows = (c?.let { LETTERS[it] } ?: DOT).split('|')
            (0 until 11).joinToString("\n") { y ->
                when (y) {
                    0, 10 -> ".XXXXXXXXX."
                    1, 9 -> "X.........X"
                    else -> "X.." + rows[y - 2] + "..X"
                }
            }
        }
    }

    private const val FACE_TOP = "...XXXXX...\n.XX.....XX.\n.X.......X.\nX..X...X..X\nX..X...X..X\nX.........X"
    val MOODS: List<String> = listOf(
        "X.X.....X.X\nX..X...X..X\n.X..XXX..X.\n.XX.....XX.\n...XXXXX...",
        "X.........X\nX..X...X..X\n.X..XXX..X.\n.XX.....XX.\n...XXXXX...",
        "X.........X\nX..XXXXX..X\n.X.......X.\n.XX.....XX.\n...XXXXX...",
        "X.........X\nX...XXX...X\n.X.X...X.X.\n.XX.....XX.\n...XXXXX...",
        "X...XXX...X\nX..X...X..X\n.X.......X.\n.XX.....XX.\n...XXXXX...",
    ).map { FACE_TOP + "\n" + it }

    val SUN = grid(".....X.....", ".X...X...X.", "..X.....X..", "....XXX....", "...XXXXX...", "XX.XXXXX.XX", "...XXXXX...", "....XXX....", "..X.....X..", ".X...X...X.", ".....X.....")
    val MOON = grid("....XXX....", "..XXX......", ".XXX.......", ".XXX.......", "XXXX.......", "XXXXX......", "XXXXXX.....", ".XXXXXXX..X", ".XXXXXXXXXX", "..XXXXXXX..", "....XXX....")
    private val PARTLY = grid("......X....", "...X.....X.", ".....XXX...", "....XXXXX..", "..XXX.XXX.X", ".X...X.XX..", "X.....XXX..", "X........X.", "X.........X", ".XXXXXXXXX.", "...........")
    private val PARTLY_NIGHT = grid("......XX...", ".....XX....", ".....XX....", ".....XXX...", "..XXX.XXXXX", ".X...X.XXX.", "X.....XXX..", "X........X.", "X.........X", ".XXXXXXXXX.", "...........")
    private val CLOUD = grid("...........", "...XXX.....", "..XXXXX....", ".XXXXXXXX..", ".XXXXXXXXX.", "XXXXXXXXXXX", "XXXXXXXXXXX", "XXXXXXXXXXX", ".XXXXXXXXX.", "...........", "...........")
    private val FOG = grid("...........", "XXXXXXXX...", "...........", "..XXXXXXXXX", "...........", "XXXXXXXXX..", "...........", "...XXXXXXXX", "...........", "XXXXXXX....", "...........")
    private val RAIN = grid("...XXX.....", "..XXXXX....", ".XXXXXXXX..", "XXXXXXXXXXX", "XXXXXXXXXXX", ".XXXXXXXXX.", "...........", "..X..X..X..", ".X..X..X...", "..X..X..X..", ".X..X..X...")
    private val SNOW = grid("...XXX.....", "..XXXXX....", ".XXXXXXXX..", "XXXXXXXXXXX", "XXXXXXXXXXX", ".XXXXXXXXX.", "...........", ".X...X...X.", "...X...X...", ".X...X...X.", "...X...X...")
    private val STORM = grid("...XXX.....", "..XXXXX....", ".XXXXXXXX..", "XXXXXXXXXXX", "XXXXXXXXXXX", ".XXXXXXXXX.", ".....XX....", "....XX.....", "...XXXX....", ".....X.....", "....X......")

    fun weather(code: Int, day: Boolean = true): String = when (code) {
        0, 1 -> if (day) SUN else MOON
        2 -> if (day) PARTLY else PARTLY_NIGHT
        45, 48 -> FOG
        in 51..67, in 80..82 -> RAIN
        in 71..77, 85, 86 -> SNOW
        in 95..99 -> STORM
        else -> CLOUD
    }

    val DOLLAR = grid(".....X.....", "..XXXXXXX..", ".XX..X..XX.", ".XX..X.....", ".XX..X.....", "..XXXXXXX..", ".....X..XX.", ".....X..XX.", ".XX..X..XX.", "..XXXXXXX..", ".....X.....")

    fun allGrids(): List<String> = ALL.map { it.grid } + LETTERS.keys.map { letter(it.toString()) } + letter("") + MOODS +
        listOf(SUN, MOON, PARTLY, PARTLY_NIGHT, CLOUD, FOG, RAIN, SNOW, STORM, DOLLAR)
}
