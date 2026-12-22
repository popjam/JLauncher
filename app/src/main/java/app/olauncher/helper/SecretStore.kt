package app.olauncher.helper

class SecretStore(private val now: () -> Long) {

    private class Entry {
        val values = HashMap<String, CharArray>()
        val owners = ArrayList<Any>()
        var deadline: Long? = null
    }

    private val entries = HashMap<String, Entry>()

    @Synchronized
    fun arrive(key: String, owner: Any) {
        sweep()
        val e = entries.getOrPut(key) { Entry() }
        if (e.owners.none { it === owner }) e.owners += owner
        e.deadline = null
    }

    @Synchronized
    fun leave(key: String, owner: Any, limitMs: Long) {
        val e = entries[key] ?: return
        if (!e.owners.removeAll { it === owner } || e.owners.isNotEmpty()) return
        if (e.values.isEmpty()) entries.remove(key) else e.deadline = now() + limitMs
    }

    @Synchronized
    fun write(key: String, field: String, value: CharSequence) {
        val e = entries[key]?.takeIf { it.owners.isNotEmpty() } ?: return
        e.values.remove(field)?.fill(BLANK)
        if (value.isNotEmpty()) e.values[field] = CharArray(value.length) { value[it] }
    }

    @Synchronized
    fun read(key: String, field: String): String {
        sweep()
        return entries[key]?.values?.get(field)?.let { String(it) }.orEmpty()
    }

    @Synchronized
    fun has(key: String): Boolean {
        sweep()
        return key in entries
    }

    @Synchronized
    fun drop(key: String) {
        entries.remove(key)?.values?.values?.forEach { it.fill(BLANK) }
    }

    @Synchronized
    fun retain(prefix: String, keys: Set<String>) {
        entries.keys.filter { it.startsWith(prefix) && it !in keys }.forEach(::drop)
        sweep()
    }

    @Synchronized
    fun sweep(): Long? {
        val at = now()
        entries.filterValues { e -> e.deadline?.let { it <= at } == true }.keys.toList().forEach(::drop)
        return entries.values.mapNotNull { it.deadline }.minOrNull()?.minus(at)
    }

    @get:Synchronized
    val showing: Boolean get() = entries.values.any { it.owners.isNotEmpty() }

    @get:Synchronized
    val size: Int get() = entries.size

    private companion object {
        const val BLANK = '\u0000'
    }
}
