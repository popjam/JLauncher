package app.olauncher.helper.usageStats

data class UsageLogEvent(val timeStamp: Long, val eventType: Int, val packageName: String, val className: String?)
