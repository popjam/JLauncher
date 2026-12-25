package app.olauncher.ui

import android.annotation.SuppressLint
import android.content.Context
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import app.olauncher.R
import app.olauncher.data.Prefs
import app.olauncher.helper.Arrangement
import app.olauncher.helper.HomeLook.Part
import app.olauncher.helper.HomeLooks
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.t3.AssistantFace
import app.olauncher.t3.BubbleSize
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3Moods
import app.olauncher.ui.t3ui.AssistantDrawingView
import java.util.WeakHashMap

internal object AvatarSettings {

    const val GROUP = "avatar"
    private const val TYPING = "assistant.bubbleTyping"
    private const val PREVIEW_DP = 96
    private const val PREVIEW_ROOM_DP = 120
    private val SIZES = listOf("small", "medium", "large", "xlarge")
    private val BADGES = listOf("dot", "number", "both", "off")
    private val previews = WeakHashMap<LifecycleOwner, AssistantDrawingView>()

    fun route(from: Fragment): NavRoute = Routes.itemSettings(from, SettingsFragment.HOME, HomeSettingsPage.AVATAR)

    fun rows(page: SettingsFragment, face: () -> SettingsBaseFragment.Rows): SettingsBaseFragment.Rows {
        val context = page.requireContext()
        val prefs = Prefs(context)
        val classic = HomeLooks.classic(context)
        val on = prefs.assistantDrawing
        val top = if (HomeDrawing.available(context)) listOf(SettingView(preview(page), "avatarPreview")) else emptyList()
        return SettingsBaseFragment.Rows(top + SettingLabel(context.getString(R.string.avatar_on_home))) + SettingsBaseFragment.Rows(
            page.switch("drawing", context.getString(R.string.avatar_show), R.string.info_drawing, on) {
                prefs.assistantDrawing = it
                page.render()
            },
        ) + (if (classic) classicRows(page, prefs, on) else face()) + SettingsBaseFragment.Rows(
            page.cycle("drawingBadge", context.getString(R.string.unread_badge), R.string.info_drawing_badge,
                listOf(R.string.badge_dot, R.string.badge_number, R.string.badge_both, R.string.off).map { context.getString(it) },
                BADGES.indexOf(prefs.assistantDrawingBadge), level = 1, enabled = on) {
                prefs.assistantDrawingBadge = BADGES[it]
                page.render()
            },
            page.segment("faces", context.getString(R.string.faces), R.string.info_faces, listOf(R.string.faces_assistant, R.string.faces_plain).map { context.getString(it) },
                if (prefs.faces == Faces.PLAIN) 1 else 0) {
                prefs.faces = if (it == 1) Faces.PLAIN else Faces.ASSISTANT
                page.render()
            },
        ) + T3SettingsPage.groupRows(page, GROUP, mapOf(TYPING to bubbleSize(page, prefs)))
    }

    private fun bubbleSize(page: SettingsFragment, prefs: Prefs): SettingItem? {
        val context = page.requireContext()
        return page.cycle("bubbleSize", context.getString(R.string.bubble_size), R.string.info_bubble_size,
            listOf(R.string.size_small, R.string.size_medium, R.string.size_large).map { context.getString(it) }, BubbleSize.ALL.indexOf(prefs.bubbleSize)) {
            prefs.bubbleSize = BubbleSize.ALL[it]
            page.render()
        }
    }

    private fun classicRows(page: SettingsFragment, prefs: Prefs, on: Boolean): SettingsBaseFragment.Rows {
        val context = page.requireContext()
        return SettingsBaseFragment.Rows(
            page.cycle("drawingSize", context.getString(R.string.size), R.string.info_drawing_size,
                listOf(R.string.size_small, R.string.size_medium, R.string.size_large, R.string.size_extra_large).map { context.getString(it) },
                SIZES.indexOf(prefs.assistantDrawingSize), level = 1, enabled = on) {
                prefs.assistantDrawingSize = SIZES[it]
                page.render()
            },
            page.row("drawingReset", context.getString(R.string.reset_position), R.string.info_drawing_reset,
                value = if (Arrangement.drawingAt(context) != null) context.getString(R.string.widgets_moved) else null, level = 1, enabled = on) {
                Arrangement.setDrawingAt(context, null)
                page.render()
            },
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun preview(page: SettingsFragment): FrameLayout {
        val context = page.requireContext()
        val owner = page.viewLifecycleOwner
        val view = previews.getOrPut(owner) {
            AssistantDrawingView(context, context.getColorFromAttr(R.attr.primaryColor)).also { made ->
                made.importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                made.setOnTouchListener { _, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> made.moving.press()
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> made.moving.release()
                    }
                    true
                }
                owner.lifecycle.addObserver(LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME || event == Lifecycle.Event.ON_PAUSE) run(made, event == Lifecycle.Event.ON_RESUME)
                })
                run(made, owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
            }
        }
        draw(context, view)
        (view.parent as? ViewGroup)?.removeView(view)
        return FrameLayout(context).apply {
            minimumHeight = PREVIEW_ROOM_DP.dpToPx()
            addView(view, FrameLayout.LayoutParams(PREVIEW_DP.dpToPx(), PREVIEW_DP.dpToPx(), Gravity.CENTER))
        }
    }

    private fun run(view: AssistantDrawingView, on: Boolean) {
        view.motion.running = on
        view.moving.running = on
        view.moving.refresh()
    }

    private fun draw(context: Context, view: AssistantDrawingView) {
        val chat = T3AssistantStore.chat(context)
        val kept = T3SettingsLists.kept(context)
        view.show(T3AssistantStore.face(context) ?: AssistantFace.DEFAULT, 1, Prefs(context).assistantDrawingBadge, T3AssistantStore.look(context), AvatarNow.portrait(context))
        view.moving.setMoves(kept?.get("assistant.avatarMoves")?.value as? String ?: chat?.avatarMoves ?: T3Moods.MOVES_OFF,
            (kept?.get("assistant.avatarEverySeconds")?.value as? Number)?.toInt() ?: chat?.avatarEverySeconds ?: 20,
            kept?.get("assistant.avatarBatterySaver")?.value as? Boolean ?: chat?.avatarBatterySaver ?: true)
    }

    fun isFace(item: String?) = item == HomeSettingsPage.AVATAR || item == HomeSettingsPage.PART + Part.FACE.id
}
