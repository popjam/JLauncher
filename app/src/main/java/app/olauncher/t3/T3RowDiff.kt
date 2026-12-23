package app.olauncher.t3

data class T3RowId(val key: String, val signature: Any?)

object T3RowDiff {
    fun reuse(old: List<T3RowId?>, new: List<T3RowId>): IntArray {
        val spare = HashMap<T3RowId, ArrayDeque<Int>>()
        old.forEachIndexed { i, id -> if (id != null) spare.getOrPut(id) { ArrayDeque() }.addLast(i) }
        return IntArray(new.size) { i -> spare[new[i]]?.removeFirstOrNull() ?: -1 }
    }
}
