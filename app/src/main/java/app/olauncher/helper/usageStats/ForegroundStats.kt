package app.olauncher.helper.usageStats

import android.app.usage.UsageEvents
import kotlin.math.min

object ForegroundStats {

    private const val END_OF_DAY = 3
    private const val CONTINUE_PREVIOUS_DAY = 4

    fun counts(eventType: Int): Boolean = when (eventType) {
        UsageEvents.Event.ACTIVITY_RESUMED, UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED,
        END_OF_DAY, CONTINUE_PREVIOUS_DAY,
        UsageEvents.Event.DEVICE_SHUTDOWN, UsageEvents.Event.DEVICE_STARTUP -> true
        else -> false
    }

    fun from(
        events: List<UsageLogEvent>,
        start: Long,
        end: Long,
        foregroundProcesses: List<String>,
        ownPackage: String,
        wasOpen: (packageName: String, timeStamp: Long, queryStart: Long) -> Boolean,
        canLaunch: (String) -> Boolean,
        now: () -> Long,
        front: String? = null,
    ): List<ComponentForegroundStat> {
        var queryStart = start
        val opened = mutableMapOf<AppClass, Long?>()
        val stats = mutableListOf<ComponentForegroundStat>()

        for (event in events) {
            if (ownPackage == event.packageName) continue
            val appClass = AppClass(event.packageName, event.className)
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED, CONTINUE_PREVIOUS_DAY -> opened[appClass] = event.timeStamp

                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED, END_OF_DAY -> {
                    val begin: Long? = opened[appClass]?.also { opened[appClass] = null }
                        ?: if (opened.keys.none { it.packageName == event.packageName } &&
                            wasOpen(event.packageName, event.timeStamp, queryStart)) queryStart else null
                    if (begin != null) {
                        val until = opened.entries
                            .filter { (key, value) -> key.packageName == event.packageName && value != null }
                            .mapNotNull { it.value }
                            .minOrNull() ?: event.timeStamp
                        stats.add(ComponentForegroundStat(begin, until, event.packageName))
                    }
                }

                UsageEvents.Event.DEVICE_SHUTDOWN -> opened.forEach { (key, value) ->
                    if (value != null) {
                        stats.add(ComponentForegroundStat(value, event.timeStamp, key.packageName))
                        opened.keys.filter { it.packageName == key.packageName }.forEach { opened[it] = null }
                    }
                }

                UsageEvents.Event.DEVICE_STARTUP -> {
                    opened.clear()
                    queryStart = event.timeStamp
                }
            }
        }

        opened.forEach { (key, value) ->
            if (value != null && (key.packageName == front || foregroundProcesses.any { it.contains(key.packageName) }))
                stats.add(ComponentForegroundStat(value, min(now(), end), key.packageName))
        }
        if (opened.isEmpty()) foregroundProcesses.filter(canLaunch).forEach { stats.add(ComponentForegroundStat(queryStart, min(now(), end), it)) }
        return stats
    }

    fun openAtEnd(events: List<UsageLogEvent>, packageName: String, except: Long): Boolean {
        var open = false
        for (event in events) {
            if (event.eventType == UsageEvents.Event.DEVICE_STARTUP) open = false
            if (event.packageName != packageName) continue
            when (event.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED, CONTINUE_PREVIOUS_DAY -> open = true
                UsageEvents.Event.ACTIVITY_PAUSED, END_OF_DAY -> if (event.timeStamp != except) open = false
            }
        }
        return open
    }

    private data class AppClass(val packageName: String, val className: String?)
}
