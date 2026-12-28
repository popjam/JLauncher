package app.olauncher.ui

import android.content.Context
import android.text.format.DateFormat
import app.olauncher.R
import app.olauncher.helper.Weather
import app.olauncher.scene.SceneJob
import app.olauncher.scene.SceneTarget
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3Avatars
import app.olauncher.t3.T3Moods
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

internal object SceneWords {

    fun of(context: Context, target: SceneTarget, host: HomeScene.Host, weather: Int?): String = when (target) {
        SceneTarget.Clock -> context.getString(R.string.scene_time, DateFormat.getTimeFormat(context).format(Date()))
        SceneTarget.Date -> context.getString(R.string.scene_date, SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(Date()), host.battery().coerceAtLeast(0))
        SceneTarget.Money -> context.getString(R.string.scene_money).let { word ->
            host.moneyShare()?.let { context.getString(R.string.scene_percent_left, word, (it * 100).roundToInt()) } ?: word
        }
        SceneTarget.Screen -> context.getString(R.string.scene_screen)
        SceneTarget.Sky -> weather?.let { Weather.conditionName(context, it) } ?: context.getString(R.string.scene_weather)
        SceneTarget.Lock -> context.getString(if (host.locked()) R.string.scene_locked else R.string.scene_unlocked)
        SceneTarget.Bed -> context.getString(R.string.scene_asleep, T3AssistantStore.name(context))
        SceneTarget.Face -> T3AssistantStore.name(context)
        SceneTarget.Sign -> context.getString(R.string.drawing_unread, T3AssistantStore.name(context), T3AssistantStore.unread(context))
        SceneTarget.Alarm -> context.getString(R.string.scene_alarm)
        SceneTarget.Suitcase -> context.getString(R.string.scene_appointment)
        SceneTarget.Visitor -> context.getString(R.string.scene_visits)
        is SceneTarget.Job -> context.getString(R.string.scene_job, target.job.name, context.getString(when (target.job.state) {
            SceneJob.WAITING -> R.string.scene_waiting
            SceneJob.NEEDS_YOU -> R.string.scene_needs_you
            SceneJob.FAILED -> R.string.scene_failed
            SceneJob.DONE -> R.string.scene_done
            else -> R.string.scene_working
        }))
        SceneTarget.Empty -> ""
    }
}

internal object ScenePast {

    fun names(context: Context): List<String> {
        val now = AvatarNow.name(context)
        return T3AssistantStore.chat(context)?.avatars.orEmpty().map { it.name }.filter { it != now && it != app.olauncher.t3.Avatar.SIGNS }
    }

    fun body(context: Context, name: String): IntArray? = T3Avatars.get(context, name)?.moods?.get(T3Moods.NORMAL)?.let { it.pixels(it.rows) }
}
