package app.olauncher.t3

import java.io.File

class AssistantListsCache(private val file: File) {

    private var loaded = false
    private var held: AssistantListsData? = null

    @Synchronized
    fun kept(): AssistantListsData? {
        if (!loaded) {
            loaded = true
            held = (AssistantListsRules.parse(runCatching { file.readText() }.getOrNull()) as? AssistantListsAnswer.Full)?.data
        }
        return held
    }

    @Synchronized
    fun keep(body: String): AssistantListsData? {
        val data = (AssistantListsRules.parse(body) as? AssistantListsAnswer.Full)?.data ?: return null
        val changed = data != kept()
        held = data
        if (changed || !file.exists()) runCatching {
            val tmp = File(file.path + ".tmp")
            tmp.writeText(body)
            tmp.renameTo(file)
        }
        return data
    }

    @Synchronized
    fun outdated(stamp: String): Boolean {
        val data = kept() ?: return false
        if (data.stamp == stamp) return false
        file.delete()
        return true
    }

    @Synchronized
    fun drop() {
        loaded = true
        held = null
        file.delete()
    }
}
