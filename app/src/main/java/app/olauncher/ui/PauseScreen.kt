package app.olauncher.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import app.olauncher.R
import app.olauncher.databinding.FragmentPauseBinding
import app.olauncher.helper.appUsagePermissionGranted
import app.olauncher.helper.usageStats.EventLogWrapper
import java.util.Calendar
import kotlin.concurrent.thread
import kotlin.math.roundToInt

/**
 * The wellness screen in [binding]: a breathing pause of [pauseSeconds] (skipped when null), then,
 * if [askUseFor], how long to use the app for. Shared by [PauseFragment] in the launcher and the
 * overlay that covers apps opened elsewhere.
 *
 * [onOpen] gets the chosen minutes, or null when only the pause was shown.
 */
class PauseScreen(
    private val binding: FragmentPauseBinding,
    private val packageName: String,
    private val appLabel: String,
    private val pauseSeconds: Int?,
    private val askUseFor: Boolean,
    private val onOpen: (minutes: Int?) -> Unit,
    onCancel: () -> Unit,
) {
    private val context = binding.root.context
    private var breathing: ObjectAnimator? = null
    private var secondsLeft = 0

    private val tick = object : Runnable {
        override fun run() {
            if (secondsLeft == 0) {
                pauseDone()
                return
            }
            binding.pauseCountdown.text = secondsLeft.toString()
            binding.pauseOpen.text = context.getString(R.string.open_app_in, secondsLeft)
            secondsLeft--
            binding.root.postDelayed(this, 1000)
        }
    }

    init {
        binding.pauseFace.mood = app.olauncher.helper.BlockScreen.WARNING
        Faces.popup(context, Mascot.WARNING)?.let { drawn ->
            binding.pauseFace.drawing = drawn
            binding.pauseFace.updateLayoutParams {
                width = Faces.popupSize()
                height = Faces.popupSize()
            }
            (binding.pauseCard.background.mutate() as? GradientDrawable)
                ?.setStroke((Sheet.EDGE_DP * context.resources.displayMetrics.density).toInt().coerceAtLeast(1), Style.WARNING)
        }
        binding.pauseCancel.setOnClickListener { onCancel() }
        binding.pauseOpen.setOnClickListener { onOpen(null) }
        listOf(binding.useFor2, binding.useFor5, binding.useFor10, binding.useFor30)
            .zip(app.olauncher.helper.AppPause.useForLengths(context)).forEach { (box, minutes) ->
            box.text = context.getString(R.string.minutes_short, minutes)
            box.setOnClickListener { onOpen(minutes) }
        }
    }

    fun start() {
        if (pauseSeconds == null) {
            showUseFor()
            return
        }
        binding.pauseAppName.text = context.getString(R.string.really_use_app, appLabel)
        showShareOfToday()
        binding.pauseOpen.isEnabled = false
        binding.pauseOpen.alpha = 0.3f
        startBreathing()
        secondsLeft = pauseSeconds
        tick.run()
    }

    fun stop() {
        binding.root.removeCallbacks(tick)
        breathing?.cancel()
        breathing = null
    }

    private fun pauseDone() {
        if (askUseFor) {
            showUseFor()
            return
        }
        binding.pauseCountdown.text = ""
        binding.pauseOpen.text = context.getString(R.string.open_app)
        binding.pauseOpen.isEnabled = true
        binding.pauseOpen.alpha = 1f
    }

    /** Shows the app's share of the day so far (time since midnight). Reading the usage log is slow, so it runs off the main thread. */
    private fun showShareOfToday() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !context.appUsagePermissionGranted()) return
        thread {
            val percent = try {
                val startOfDay = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                val now = System.currentTimeMillis()
                val events = EventLogWrapper(context)
                val stats = events.aggregateForegroundStats(
                    events.getForegroundStatsByTimestamps(startOfDay, now)
                )
                val app = stats.filter { it.applicationId == packageName }.sumOf { it.timeUsed }
                val sinceMidnight = now - startOfDay
                if (sinceMidnight > 0) (app * 100f / sinceMidnight).roundToInt() else 0
            } catch (e: Exception) {
                e.printStackTrace()
                return@thread
            }
            binding.root.post {
                binding.pauseUsage.text = context.getString(R.string.spent_today_on_app, percent, appLabel)
                binding.pauseUsage.isVisible = true
            }
        }
    }

    /** Swaps the breathing pause for the time choice, on the same sheet. */
    private fun showUseFor() {
        breathing?.cancel()
        binding.pauseAppName.text = context.getString(R.string.use_for_question, appLabel)
        binding.pauseBreathing.isVisible = false
        binding.pauseOpen.isVisible = false
        binding.useForLayout.isVisible = true
    }

    /** The circle grows for a slow breath in and shrinks for the breath out. */
    private fun startBreathing() {
        var breathingIn = true
        binding.pauseMessage.text = context.getString(R.string.breathe_in)
        breathing = ObjectAnimator.ofPropertyValuesHolder(
            binding.breathCircle,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 0.5f, 1f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.5f, 1f),
        ).apply {
            duration = BREATH_MS
            interpolator = AccelerateDecelerateInterpolator()
            repeatCount = ObjectAnimator.INFINITE
            repeatMode = ObjectAnimator.REVERSE
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationRepeat(animation: Animator) {
                    breathingIn = !breathingIn
                    binding.pauseMessage.text =
                        context.getString(if (breathingIn) R.string.breathe_in else R.string.breathe_out)
                }
            })
            start()
        }
    }

    companion object {
        private const val BREATH_MS = 4_000L
    }
}
