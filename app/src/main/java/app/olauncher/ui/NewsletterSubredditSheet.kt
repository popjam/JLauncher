package app.olauncher.ui

import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import app.olauncher.R
import app.olauncher.helper.NewsletterCustom
import app.olauncher.helper.NewsletterSync
import app.olauncher.helper.dpToPx
import app.olauncher.helper.getColorFromAttr
import app.olauncher.helper.showToast
import org.json.JSONObject

/**
 * A subreddit's settings for a profile's future issues, held on its row in an issue's subreddit list or
 * the profile's: how its posts are sorted (and over what period), how many stories and comments, more
 * settings on its own page, and Remove. Each change goes to the PC as a settings request.
 */
object NewsletterSubredditSheet {

    fun profileName(context: Context, profile: String) = context.getString(when (profile) {
        NewsletterSync.WEEKLY -> R.string.newsletter_weekly
        NewsletterSync.SHARED -> R.string.newsletter_shared
        NewsletterSync.CUSTOM -> R.string.newsletter_custom
        else -> R.string.newsletter_daily
    })

    /**
     * Where a sheet's settings come from and go: a profile's on the PC ([NewsletterSync.settingsOf],
     * [NewsletterSync.change]), or the Custom run's on the phone ([NewsletterCustom])
     */
    private class Store(val get: () -> JSONObject?, val set: (JSONObject) -> Unit, val under: String)

    private fun store(context: Context, profile: String): Store =
        if (profile == NewsletterSync.CUSTOM) Store(
            get = { NewsletterCustom.current(context).settings },
            set = { next -> NewsletterCustom.save(context, NewsletterCustom.current(context).withSettings(next)) },
            under = context.getString(R.string.nl_custom_run_title),
        ) else Store(
            get = { NewsletterSync.settingsOf(context, profile) },
            set = { next -> NewsletterSync.change(context, profile, next) { context.showToast(R.string.newsletter_cant_reach) } },
            under = context.getString(R.string.nl_future, profileName(context, profile)),
        )

    /** Opens it for [name] in [profile]'s settings (or the Custom run's); [changed] after each change (to draw the list again) */
    fun show(from: Fragment, profile: String, name: String, changed: () -> Unit) {
        val context = from.requireContext()
        val store = store(context, profile)
        val settings = store.get()
        val subs = settings?.let { NewsletterSync.subreddits(it) }
        val index = subs?.indexOfFirst { it.name.equals(name, ignoreCase = true) } ?: -1
        val title = titleView(context, "r/${subs?.getOrNull(index)?.name ?: name}", store.under)
        if (settings == null || subs == null || index < 0) {
            Sheet(context).setMascot(Mascot.SETTINGS).setCustomTitle(title)
                .setMessage(if (settings == null) R.string.nl_no_settings else R.string.nl_not_in_profile)
                .setPositiveButton(R.string.okay, null).show()
            return
        }
        val body = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        lateinit var sheet: Sheet

        // The settings as they are now (changed here or not), the subreddit at [index]
        fun current(): Pair<JSONObject, List<NewsletterSync.Subreddit>>? {
            val s = store.get() ?: return null
            val list = NewsletterSync.subreddits(s)
            return if (index in list.indices && list[index].name.equals(name, ignoreCase = true)) s to list else null
        }

        fun set(key: String, value: Any?) {
            val (s, list) = current() ?: return
            val own = JSONObject(list[index].own.toString()).apply { if (value == null) remove(key) else put(key, value) }
            store.set(NewsletterSync.withSubreddits(s, list.mapIndexed { i, x -> if (i == index) NewsletterSync.Subreddit(x.name, own) else x }))
            changed()
        }

        fun fill() {
            body.removeAllViews()
            val (s, list) = current() ?: return
            val own = list[index].own
            val defaults = s.optJSONObject("reddit")?.optJSONObject("defaults") ?: JSONObject()
            fun label(key: String, value: Any?) = value?.toString()?.let { NewsletterSync.choiceLabel(context, key, it) }
            fun shown(key: String): String {
                val value = own.opt(key)
                return if (value == null) context.getString(R.string.newsletter_as_default, label(key, defaults.opt(key)) ?: "–") else label(key, value)!!
            }
            val sort = (own.opt("sort") ?: defaults.opt("sort"))?.toString()
            body.addView(row(context, context.getString(R.string.newsletter_set_sort), shown("sort")) {
                choose(context, context.getString(R.string.newsletter_set_sort), "sort", NewsletterSync.SORTS, own.optString("sort").ifEmpty { null }) { set("sort", it); fill() }
            })
            if (sort == "top" || sort == "controversial") body.addView(row(context, context.getString(R.string.nl_period), shown("timeframe")) {
                choose(context, context.getString(R.string.nl_period), "timeframe", NewsletterSync.TIMEFRAMES, own.optString("timeframe").ifEmpty { null }) { set("timeframe", it); fill() }
            })
            body.addView(row(context, context.getString(R.string.nl_stories), shown("postsPerSubreddit")) {
                number(context, context.getString(R.string.nl_stories), own.opt("postsPerSubreddit")) { set("postsPerSubreddit", it); fill() }
            })
            body.addView(row(context, context.getString(R.string.newsletter_set_comments), shown("commentsPerPost")) {
                number(context, context.getString(R.string.newsletter_set_comments), own.opt("commentsPerPost")) { set("commentsPerPost", it); fill() }
            })
            body.addView(row(context, context.getString(R.string.nl_more_settings), "›") {
                sheet.dismiss()
                Nav.open(from, R.id.newsletterSettingsFragment, bundleOf(NewsletterSettingsFragment.PROFILE to profile, NewsletterSettingsFragment.SUBREDDIT to index))
            })
        }
        fill()
        sheet = Sheet(context).setMascot(Mascot.SETTINGS).setCustomTitle(title).setView(body)
            .setNegativeButton(R.string.remove) { _, _ ->
                Sheet(context).setMascot(Mascot.WARNING).setTitle(context.getString(R.string.nl_remove_ask, "r/$name"))
                    .setMessage(store.under)
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.remove) { _, _ ->
                        val (s, list) = current() ?: return@setPositiveButton
                        if (list.size <= 1) return@setPositiveButton context.showToast(R.string.newsletter_keep_one)
                        store.set(NewsletterSync.withSubreddits(s, list.filterIndexed { i, _ -> i != index }))
                        changed()
                    }
                    .setDestructive()
                    .show()
            }
            .setPositiveButton(R.string.okay, null)
            .show()
    }

    fun remove(from: Fragment, profile: String, name: String, changed: () -> Unit) {
        val context = from.requireContext()
        val store = store(context, profile)
        val settings = store.get() ?: return context.showToast(R.string.nl_no_settings)
        val list = NewsletterSync.subreddits(settings)
        val index = list.indexOfFirst { it.name == name }
        if (index < 0) return
        if (list.size <= 1) return context.showToast(R.string.newsletter_keep_one)
        store.set(NewsletterSync.withSubreddits(settings, list.filterIndexed { i, _ -> i != index }))
        changed()
        from.undoBar(context.getString(R.string.same_removed, name)) {
            val now = store.get() ?: return@undoBar
            val left = NewsletterSync.subreddits(now)
            if (left.none { it.name == name }) store.set(NewsletterSync.withSubreddits(now, left.toMutableList().apply { add(index.coerceAtMost(size), list[index]) }))
            if (from.isAdded && from.view != null) changed()
        }
    }

    /** Asks for a subreddit to add to [profile]'s future issues, at the end */
    fun add(from: Fragment, profile: String, changed: () -> Unit) {
        val context = from.requireContext()
        val settings = NewsletterSync.settingsOf(context, profile)
            ?: return context.showToast(R.string.nl_no_settings)
        val field = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSingleLine = true
            hint = "r/"
        }
        Sheet(context).setMascot(Mascot.SETTINGS)
            .setCustomTitle(titleView(context, context.getString(R.string.newsletter_add_subreddit),
                context.getString(R.string.nl_future, profileName(context, profile))))
            .setView(field)
            .showKeyboard()
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.add) { _, _ ->
                val name = NewsletterSync.cleanName(field.text.toString())
                    ?: return@setPositiveButton context.showToast(R.string.newsletter_bad_name)
                val s = NewsletterSync.settingsOf(context, profile) ?: settings
                NewsletterSync.change(context, profile, NewsletterSync.withSubreddits(s, NewsletterSync.subreddits(s) +
                    NewsletterSync.Subreddit(name, JSONObject()))) { context.showToast(R.string.newsletter_cant_reach) }
                changed()
            }
            .show()
    }

    // --- Pieces ---

    private fun titleView(context: Context, title: String, under: String) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        addView(TextView(context, null, 0, R.style.TextSmall).apply {
            text = title
            textSize = Style.TEXT_TITLE
            setTextColor(ink)
            setTypeface(typeface, Typeface.BOLD)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        })
        addView(TextView(context, null, 0, R.style.TextSmall).apply {
            text = under
            textSize = Style.TEXT_SMALL
            setTextColor(ColorUtils.setAlphaComponent(ink, 170))
            setPadding(0, 4.dpToPx(), 0, 0)
        })
    }

    private fun row(context: Context, title: String, value: String, onTap: () -> Unit) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(2.dpToPx(), 12.dpToPx(), 2.dpToPx(), 12.dpToPx())
        setBackgroundResource(android.R.drawable.list_selector_background)
        val ink = context.getColorFromAttr(R.attr.primaryColor)
        addView(TextView(context, null, 0, R.style.TextSmall).apply {
            text = title
            textSize = Style.TEXT_BODY
            setTextColor(ink)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(TextView(context, null, 0, R.style.TextSmall).apply {
            text = value
            textSize = Style.TEXT_BODY
            setTextColor(ColorUtils.setAlphaComponent(ink, 160))
            isSingleLine = true
            setPadding(12.dpToPx(), 0, 0, 0)
        })
        setOnClickListener { onTap() }
    }

    /** A choice of [options] with Default first; [picked] gets the option, or null for the default */
    private fun choose(context: Context, title: String, key: String, options: List<String>, current: String?, picked: (String?) -> Unit) {
        val all = listOf(context.getString(R.string.newsletter_default)) + options.map { NewsletterSync.choiceLabel(context, key, it) }
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(title)
            .setSingleChoiceItems(all.toTypedArray(), if (current == null) 0 else options.indexOf(current) + 1) { d, i ->
                d.dismiss()
                picked(options.getOrNull(i - 1))
            }.show()
    }

    /** A number from 0 to 1000, or Default (null) */
    private fun number(context: Context, title: String, current: Any?, picked: (Int?) -> Unit) {
        val field = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            isSingleLine = true
            setText(current?.toString().orEmpty())
            setSelection(text.length)
        }
        Sheet(context).setMascot(Mascot.SETTINGS).setTitle(title).setView(field).showKeyboard()
            .setNeutralButton(R.string.newsletter_default) { _, _ -> picked(null) }
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                field.text.toString().trim().toIntOrNull()?.takeIf { it in 0..1000 }?.let(picked)
                    ?: context.showToast(R.string.newsletter_bad_number)
            }.show()
    }
}
