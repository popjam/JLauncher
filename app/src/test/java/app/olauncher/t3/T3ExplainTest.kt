package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Test

class T3ExplainTest {
    private fun marked(text: String, ex: List<T3Explanation>) =
        T3Explain.split(text, ex).joinToString("") { if (it is T3Explain.Part.Term) "[${it.text}]" else it.text }

    @Test
    fun marksWholeWordsAnyCaseLongestFirst() {
        val ex = listOf(T3Explanation("card", "A card."), T3Explanation("Progress card", "The top card."))
        assertEquals("The [progress card] and [Card], not cards.", marked("The progress card and Card, not cards.", ex))
    }

    @Test
    fun termKeepsItsExplanation() {
        val e = T3Explanation("T3", "The app.")
        val parts = T3Explain.split("Open T3_x and T3.", listOf(e))
        assertEquals("Open T3_x and [T3].", marked("Open T3_x and T3.", listOf(e)))
        assertEquals(e, (parts[1] as T3Explain.Part.Term).explanation)
    }

    @Test
    fun noExplanationsIsPlain() {
        assertEquals(listOf(T3Explain.Part.Plain("Hello")), T3Explain.split("Hello", emptyList()))
    }
}
