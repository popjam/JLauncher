package app.olauncher.t3

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class T3RowDiffTest {

    private fun rows(vararg keys: String) = keys.map { T3RowId(it, "same") }

    @Test
    fun firstDrawBuildsEverything() = assertArrayEquals(intArrayOf(-1, -1), T3RowDiff.reuse(emptyList(), rows("a", "b")))

    @Test
    fun unchangedRowsAreAllKept() = assertArrayEquals(intArrayOf(0, 1, 2), T3RowDiff.reuse(rows("a", "b", "c"), rows("a", "b", "c")))

    @Test
    fun onlyANewRowIsBuilt() = assertArrayEquals(intArrayOf(0, -1, 1), T3RowDiff.reuse(rows("a", "working"), rows("a", "b", "working")))

    @Test
    fun theOldestLeavingKeepsTheRest() = assertArrayEquals(intArrayOf(1, 2), T3RowDiff.reuse(rows("a", "b", "c"), rows("b", "c")))

    @Test
    fun aChangedRowIsBuiltAgain() =
        assertArrayEquals(intArrayOf(0, -1), T3RowDiff.reuse(rows("a", "b"), listOf(T3RowId("a", "same"), T3RowId("b", "edited"))))

    @Test
    fun anOldRowIsUsedOnce() = assertArrayEquals(intArrayOf(0, -1), T3RowDiff.reuse(rows("a"), rows("a", "a")))

    @Test
    fun aRowWithNoIdIsNeverKept() = assertArrayEquals(intArrayOf(-1), T3RowDiff.reuse(listOf(null), rows("a")))
}
