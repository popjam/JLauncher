package app.olauncher.helper.usageStats

import kotlin.math.min

object OldForegroundStats {

    private data class AppClass(val packageName: String, val className: String?)

    fun read(
        start: Long, end: Long, now: Long, foregroundProcesses: List<String>, own: String,
        query: (Long, Long) -> List<UsageLogEvent>, launchable: (String) -> Boolean,
    ): List<ComponentForegroundStat> {
        var queryStart = start
        val moveToForegroundMap = mutableMapOf<AppClass, Long?>()
        val componentForegroundStats = mutableListOf<ComponentForegroundStat>()
        for (event in query(queryStart, end)) {
            if (own == event.packageName) continue
            val appClass = AppClass(event.packageName, event.className)
            when (event.eventType) {
                1, 4 -> moveToForegroundMap[appClass] = event.timeStamp
                2, 23, 3 -> {
                    val eventBeginTime: Long? = moveToForegroundMap[appClass]?.also {
                        moveToForegroundMap[appClass] = null
                    } ?: if (
                        moveToForegroundMap.keys.none { it.packageName == event.packageName } &&
                        guardian(event, queryStart, query)
                    ) {
                        queryStart
                    } else {
                        null
                    }
                    if (eventBeginTime != null) {
                        val endTime = moveToForegroundMap.entries
                            .filter { (key, value) -> key.packageName == event.packageName && value != null }
                            .mapNotNull { it.value }
                            .minOrNull() ?: event.timeStamp
                        componentForegroundStats.add(ComponentForegroundStat(eventBeginTime, endTime, event.packageName))
                    }
                }
                26 -> {
                    moveToForegroundMap.forEach { (key, value) ->
                        if (value != null) {
                            componentForegroundStats.add(ComponentForegroundStat(value, event.timeStamp, key.packageName))
                            moveToForegroundMap.keys
                                .filter { it.packageName == key.packageName }
                                .forEach { samePackageKey -> moveToForegroundMap[samePackageKey] = null }
                        }
                    }
                }
                27 -> {
                    moveToForegroundMap.clear()
                    queryStart = event.timeStamp
                }
            }
        }
        moveToForegroundMap.forEach { (key, value) ->
            if (value != null) {
                if (foregroundProcesses.any { it.contains(key.packageName) }) {
                    componentForegroundStats.add(ComponentForegroundStat(value, min(now, end), key.packageName))
                }
            }
        }
        if (moveToForegroundMap.isEmpty()) {
            foregroundProcesses.forEach { foregroundProcess ->
                if (launchable(foregroundProcess)) {
                    componentForegroundStats.add(ComponentForegroundStat(queryStart, min(now, end), foregroundProcess))
                }
            }
        }
        return componentForegroundStats
    }

    private fun guardian(event: UsageLogEvent, queryStart: Long, query: (Long, Long) -> List<UsageLogEvent>): Boolean {
        var open = false
        for (e in query(queryStart - 24 * 60 * 60_000L, queryStart)) {
            if (e.eventType == 27) open = false
            if (event.packageName == e.packageName) {
                when (e.eventType) {
                    1, 4 -> open = true
                    2, 3 -> if (e.timeStamp != event.timeStamp) open = false
                }
            }
        }
        return open
    }
}
