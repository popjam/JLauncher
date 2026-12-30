package app.olauncher.t3

object BubbleFont {

    const val LINE = 11
    const val CAPS = 7
    const val DEEP = 9
    const val SPACE = 3

    private val drawn = mapOf(
        '!' to "X X X X X . X",
        '"' to "X.X X.X ... ... ... ... ...",
        '%' to "XX..X XX..X ...X. ..X.. .X... X..XX X..XX",
        '&' to ".XX.. X..X. X.X.. .X... X.X.X X..X. .XX.X",
        '\'' to "X X . . . . .",
        '(' to ".X X. X. X. X. X. .X",
        ')' to "X. .X .X .X .X .X X.",
        '*' to "... X.X .X. X.X ... ... ...",
        '+' to "..... ..... ..X.. ..X.. XXXXX ..X.. ..X..",
        ',' to ".. .. .. .. .. .X .X X.",
        '-' to ".... .... .... XXXX .... .... ....",
        '.' to ". . . . . . X",
        '/' to "...X ...X ..X. ..X. .X.. .X.. X...",
        '0' to ".XXX. X...X X..XX X.X.X XX..X X...X .XXX.",
        '1' to ".X. XX. .X. .X. .X. .X. XXX",
        '2' to ".XXX. X...X ....X ..XX. .X... X.... XXXXX",
        '3' to "XXXX. ....X ....X .XXX. ....X ....X XXXX.",
        '4' to "...X. ..XX. .X.X. X..X. XXXXX ...X. ...X.",
        '5' to "XXXXX X.... XXXX. ....X ....X X...X .XXX.",
        '6' to ".XXX. X.... X.... XXXX. X...X X...X .XXX.",
        '7' to "XXXXX ....X ...X. ...X. ..X.. ..X.. ..X..",
        '8' to ".XXX. X...X X...X .XXX. X...X X...X .XXX.",
        '9' to ".XXX. X...X X...X .XXXX ....X ....X .XXX.",
        ':' to ". . X . . . X",
        ';' to ".. .. .X .. .. .X .X X.",
        '=' to ".... .... XXXX .... XXXX .... ....",
        '?' to ".XXX. X...X ....X ..XX. ..X.. ..... ..X..",
        'A' to ".XXX. X...X X...X XXXXX X...X X...X X...X",
        'B' to "XXXX. X...X X...X XXXX. X...X X...X XXXX.",
        'C' to ".XXX. X...X X.... X.... X.... X...X .XXX.",
        'D' to "XXXX. X...X X...X X...X X...X X...X XXXX.",
        'E' to "XXXX X... X... XXX. X... X... XXXX",
        'F' to "XXXX X... X... XXX. X... X... X...",
        'G' to ".XXX. X...X X.... X.XXX X...X X...X .XXX.",
        'H' to "X...X X...X X...X XXXXX X...X X...X X...X",
        'I' to "XXX .X. .X. .X. .X. .X. XXX",
        'J' to "..XX ...X ...X ...X ...X X..X .XX.",
        'K' to "X...X X..X. X.X.. XX... X.X.. X..X. X...X",
        'L' to "X... X... X... X... X... X... XXXX",
        'M' to "X...X XX.XX X.X.X X.X.X X...X X...X X...X",
        'N' to "X...X XX..X XX..X X.X.X X..XX X..XX X...X",
        'O' to ".XXX. X...X X...X X...X X...X X...X .XXX.",
        'P' to "XXXX. X...X X...X XXXX. X.... X.... X....",
        'Q' to ".XXX. X...X X...X X...X X.X.X X..X. .XX.X",
        'R' to "XXXX. X...X X...X XXXX. X.X.. X..X. X...X",
        'S' to ".XXXX X.... X.... .XXX. ....X ....X XXXX.",
        'T' to "XXXXX ..X.. ..X.. ..X.. ..X.. ..X.. ..X..",
        'U' to "X...X X...X X...X X...X X...X X...X .XXX.",
        'V' to "X...X X...X X...X X...X .X.X. .X.X. ..X..",
        'W' to "X...X X...X X...X X.X.X X.X.X XX.XX X...X",
        'X' to "X...X X...X .X.X. ..X.. .X.X. X...X X...X",
        'Y' to "X...X X...X .X.X. ..X.. ..X.. ..X.. ..X..",
        'Z' to "XXXXX ....X ...X. ..X.. .X... X.... XXXXX",
        'a' to "..... ..... .XXX. ....X .XXXX X...X .XXXX",
        'b' to "X.... X.... XXXX. X...X X...X X...X XXXX.",
        'c' to ".... .... .XXX X... X... X... .XXX",
        'd' to "....X ....X .XXXX X...X X...X X...X .XXXX",
        'e' to "..... ..... .XXX. X...X XXXXX X.... .XXX.",
        'f' to "..X .X. XXX .X. .X. .X. .X.",
        'g' to "..... ..... .XXXX X...X X...X X...X .XXXX ....X .XXX.",
        'h' to "X.... X.... XXXX. X...X X...X X...X X...X",
        'i' to "X . X X X X X",
        'j' to "..X ... ..X ..X ..X ..X ..X X.X .X.",
        'k' to "X... X... X..X X.X. XX.. X.X. X..X",
        'l' to "X. X. X. X. X. X. .X",
        'm' to "..... ..... XX.X. X.X.X X.X.X X.X.X X.X.X",
        'n' to "..... ..... XXXX. X...X X...X X...X X...X",
        'o' to "..... ..... .XXX. X...X X...X X...X .XXX.",
        'p' to "..... ..... XXXX. X...X X...X X...X XXXX. X.... X....",
        'q' to "..... ..... .XXXX X...X X...X X...X .XXXX ....X ....X",
        'r' to ".... .... X.XX XX.. X... X... X...",
        's' to ".... .... .XXX X... .XX. ...X XXX.",
        't' to ".X. .X. XXX .X. .X. .X. ..X",
        'u' to "..... ..... X...X X...X X...X X...X .XXXX",
        'v' to "..... ..... X...X X...X X...X .X.X. ..X..",
        'w' to "..... ..... X...X X...X X.X.X X.X.X .X.X.",
        'x' to "..... ..... X...X .X.X. ..X.. .X.X. X...X",
        'y' to "..... ..... X...X X...X X...X X...X .XXXX ....X .XXX.",
        'z' to ".... .... XXXX ...X .XX. X... XXXX",
        '~' to "..... ..... ..... .XX.X X..X. ..... .....",
        '#' to ".X.X. .X.X. XXXXX .X.X. XXXXX .X.X. .X.X.",
        '$' to "..X.. .XXXX X.X.. .XXX. ..X.X XXXX. ..X..",
        '<' to "...X ..X. .X.. X... .X.. ..X. ...X",
        '>' to "X... .X.. ..X. ...X ..X. .X.. X...",
        '@' to ".XXX. X...X X.XXX X.X.X X.XXX X.... .XXX.",
        '[' to "XX X. X. X. X. X. XX",
        '\\' to "X... X... .X.. .X.. ..X. ..X. ...X",
        ']' to "XX .X .X .X .X .X XX",
        '^' to "..X.. .X.X. X...X ..... ..... ..... .....",
        '_' to "..... ..... ..... ..... ..... ..... XXXXX",
        '{' to "..X .X. .X. X.. .X. .X. ..X",
        '|' to "X X X X X X X",
        '}' to "X.. .X. .X. ..X .X. .X. X..",
        '£' to "..XX. .X..X .X... XXX.. .X... .X... XXXXX",
        '°' to ".X. X.X .X. ... ... ... ...",
        '€' to "..XXX .X... XXXX. .X... XXXX. .X... ..XXX",
    )

    private val glyphs: Map<Char, List<String>> = drawn.mapValues { (_, rows) -> rows.split(' ') }

    fun glyph(c: Char): List<String>? = glyphs[c]

    private fun step(c: Char): Int = if (c == ' ') SPACE else (glyphs[c] ?: glyphs.getValue('?'))[0].length + 1

    fun width(text: String): Int = if (text.isEmpty()) 0 else text.sumOf { step(it) } - 1

    fun draw(text: String, x: Int, y: Int, dot: (Int, Int) -> Unit) {
        var at = x
        text.forEach { c ->
            if (c != ' ') (glyphs[c] ?: glyphs.getValue('?')).forEachIndexed { j, row -> row.forEachIndexed { i, on -> if (on == 'X') dot(at + i, y + j) } }
            at += step(c)
        }
    }

    private fun words(text: String) = text.split(' ').filter { it.isNotEmpty() }

    fun splits(text: String, room: Int): Boolean = words(text).any { width(it) > room }

    private fun pieces(word: String, room: Int): List<String> {
        val out = ArrayList<String>()
        var rest = word
        while (width(rest) > room) {
            fun piece(count: Int) = rest.take(count).let { if (it.last().isLetterOrDigit()) "$it-" else it }
            val count = (rest.length - 2 downTo 2).firstOrNull { width(piece(it)) <= room } ?: break
            out += piece(count)
            rest = rest.drop(count)
        }
        return out + rest
    }

    private fun greedy(text: String, room: Int): List<String> {
        val lines = ArrayList<String>()
        words(text).flatMap { pieces(it, room) }.forEach { word ->
            val longer = lines.lastOrNull()?.let { "$it $word" }
            if (longer != null && width(longer) <= room) lines[lines.lastIndex] = longer else lines.add(word)
        }
        return lines
    }

    fun wrap(text: String, room: Int): List<String> {
        var lines = greedy(text, room)
        val count = lines.size
        for (narrower in room - 1 downTo 20) {
            val next = greedy(text, narrower)
            if (splits(text, narrower) != splits(text, room) || next.size != count || next.any { width(it) > narrower }) break
            lines = next
        }
        return lines
    }
}
