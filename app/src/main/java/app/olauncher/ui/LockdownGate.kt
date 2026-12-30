package app.olauncher.ui

import android.content.Context
import android.text.InputType
import android.text.format.DateFormat
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.content.DialogInterface
import androidx.fragment.app.Fragment
import app.olauncher.helper.DayRuns
import app.olauncher.helper.Formats
import app.olauncher.R
import app.olauncher.data.Prefs
import app.olauncher.helper.Breaks
import app.olauncher.helper.Challenge
import app.olauncher.helper.Limits
import app.olauncher.helper.Lockdown
import app.olauncher.helper.PasswordHelper
import app.olauncher.helper.Places
import app.olauncher.helper.Social
import app.olauncher.helper.dpToPx
import app.olauncher.helper.showToast
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Asking to loosen lockdown, from [fragment]: the password (and the ways to get it back), the wait,
 * or nothing, as chosen. Also how lockdown's times read.
 *
 * Made once the fragment is attached. Its dialogs keep working (on the activity) if the fragment's
 * page is closed under them, as it is when JLauncher goes to the background.
 */
class LockdownGate(fragment: Fragment, private val onChanged: () -> Unit = {}) {

    private val context: Context = fragment.requireContext()
    private val prefs get() = Prefs(context)

    /** Does [action] if lockdown allows loosening now, after asking for whatever it needs */
    fun loosen(action: () -> Unit) {
        val prefs = prefs
        if (Lockdown.isOpen(context, prefs)) return action()
        Lockdown.timedEnd(context, prefs)?.let { end ->
            return locked(context, context.getString(R.string.lockdown_locked_until, time(context, end)))
        }
        val challenge = Lockdown.challenge(prefs)
        when (challenge.type) {
            Challenge.Type.NONE -> action()
            Challenge.Type.NEVER -> locked(context, lockedMessage(context))
            Challenge.Type.PASSWORD -> requirePassword(action)
            Challenge.Type.WAIT -> askWait()
            else -> run(challenge, context.getString(R.string.lockdown_loosen_title)) {
                Lockdown.startGrace()
                action()
            }
        }
    }

    /**
     * Ends lockdown early on every device: switched on and timed lockdowns end; schedules, screen time
     * and places carry on. Needs what ending early is set to need.
     */
    fun endEarly() {
        val prefs = prefs
        val end = {
            app.olauncher.helper.EarlyEnds.record(context, prefs, app.olauncher.helper.EarlyEnds.PHONE)
            Lockdown.turnOff(prefs)
            Lockdown.endTimed(prefs)
            if (Lockdown.challenge(prefs).type == Challenge.Type.WAIT) Lockdown.cancelWait(prefs)
            app.olauncher.helper.LockdownSystem.sync(context)
            onChanged()
        }
        val challenge = Lockdown.challenge(prefs)
        when (challenge.type) {
            Challenge.Type.NONE -> confirmEnd(end)
            Challenge.Type.NEVER -> Sheet(context).setMascot(Mascot.RESTRICTIVE).setTitle(R.string.lockdown_cant_end).setPositiveButton(R.string.okay, null).show()
            Challenge.Type.PASSWORD -> if (prefs.isLockdownPasswordSet) requirePassword(end) else confirmEnd(end)
            Challenge.Type.WAIT -> if (Lockdown.waitState(context, prefs) is Lockdown.WaitState.Ready) end() else askWait()
            else -> run(challenge, context.getString(R.string.lockdown_end_title)) { end() }
        }
    }

    /**
     * Switches [device] (the Mac or the TV) on, or off through the unlock, since a switched-off device
     * gets no lockdown
     */
    fun setDeviceOn(device: Lockdown.Device, on: Boolean) {
        val change = {
            Lockdown.setDeviceOn(context, device, on)
            app.olauncher.helper.LockdownSystem.sync(context)
            onChanged()
        }
        if (on) change() else loosen(change)
    }

    fun setAssistantOn(on: Boolean) {
        val change = {
            app.olauncher.helper.LockdownSync.setAssistantOn(context, on)
            onChanged()
        }
        if (on) change() else loosen(change)
    }

    private fun confirmEnd(end: () -> Unit) {
        Sheet(context)
            .setTitle(R.string.lockdown_end_title)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.lockdown_end_now) { _, _ -> end() }
            .show()
    }

    // --- Breaks ---

    /** Takes a break on every device, after whatever taking one needs; says why not when it can't be taken */
    fun takeBreak(onStarted: () -> Unit = {}) {
        val prefs = prefs
        val config = Lockdown.breaks(prefs)
        when (val can = Lockdown.canBreak(context, prefs)) {
            Breaks.Can.Yes -> {}
            else -> return context.showToast(cantBreakText(context, can))
        }
        val start = {
            // Checked again, in case time passed while the challenge was done
            if (Lockdown.canBreak(context, prefs) == Breaks.Can.Yes) {
                Lockdown.startBreak(context, prefs)
                app.olauncher.helper.LockdownSystem.sync(context)
                context.showToast(context.getString(R.string.lockdown_break_until, time(context, Lockdown.breakUntil(prefs))))
                onChanged()
                onStarted()
            }
        }
        val challenge = config.challenge
        when (challenge.type) {
            Challenge.Type.NONE -> start()
            Challenge.Type.PASSWORD -> if (prefs.isLockdownPasswordSet) askPassword(context.getString(R.string.enter_password)) { password ->
                if (PasswordHelper.verifyPassword(password, prefs.lockdownPasswordHash)) start()
                else context.showToast(context.getString(R.string.password_incorrect))
            } else start()
            else -> run(challenge, context.getString(R.string.lockdown_break_title, poolText(Lockdown.pool(prefs).banked))) { start() }
        }
    }

    /** Ends the break now, so lockdown blocks again; what's left goes back in the pool */
    fun endBreak() {
        Lockdown.endBreak(context, prefs)
        app.olauncher.helper.LockdownSystem.sync(context)
        onChanged()
    }

    // --- Challenges done there and then ---

    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    /** Asks for [challenge] (one done on the spot: holding, tapping, typing) under [title], then does [onPass] */
    fun run(challenge: Challenge, title: String, onPass: () -> Unit) {
        when (challenge.type) {
            Challenge.Type.HOLD -> hold(challenge.amount, title, onPass)
            Challenge.Type.TAPS -> taps(challenge.amount, title, onPass)
            Challenge.Type.PHRASE -> type(title, List(challenge.amount.coerceAtLeast(1)) { prefs.lockdownPhrase }, ignoreSpaces = false, onPass)
            Challenge.Type.RANDOM -> type(title, listOf(Challenge.randomText(challenge.amount)), ignoreSpaces = true, onPass)
            Challenge.Type.PASSWORD -> requirePassword(onPass)
            Challenge.Type.NEVER -> locked(context, lockedMessage(context))
            else -> onPass()
        }
    }

    /** A countdown that has to stay open on screen; leaving it starts it again */
    private fun hold(seconds: Int, title: String, onPass: () -> Unit) {
        val text = TextView(context, null, 0, R.style.TextLarge).apply {
            textSize = Style.TEXT_FIGURE
            gravity = android.view.Gravity.CENTER
        }
        var left = seconds
        lateinit var tick: Runnable
        val dialog = Sheet(context)
            .setMascot(Mascot.RESTRICTIVE)
            .setTitle(title)
            .setMessage(R.string.lockdown_hold_message)
            .setView(text)
            .setCancelable(false)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.okay) { _, _ -> onPass() }
            .setOnDismissListener { main.removeCallbacks(tick) }
            .show()
        tick = object : Runnable {
            override fun run() {
                if (!dialog.isShowing) return
                text.text = clockText(left * 1000L)
                dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.apply {
                    isEnabled = left <= 0
                    alpha = if (left <= 0) 1f else 0.35f
                }
                if (left > 0) {
                    left--
                    main.postDelayed(this, 1000)
                }
            }
        }
        tick.run()
        // Leaving the screen starts it again
        dialog.window?.decorView?.viewTreeObserver?.addOnWindowFocusChangeListener { focused -> if (!focused && left > 0) left = seconds }
    }

    /** A button tapped [count] times */
    private fun taps(count: Int, title: String, onPass: () -> Unit) {
        var done = 0
        lateinit var dialog: Sheet
        val counter = TextView(context, null, 0, R.style.TextLarge).apply {
            textSize = Style.TEXT_TITLE
            gravity = android.view.Gravity.CENTER
            text = context.getString(R.string.lockdown_taps_left, count)
        }
        val button = TextView(context, null, 0, R.style.TextLarge).apply {
            text = context.getString(R.string.lockdown_tap)
            textSize = Style.TEXT_TITLE
            gravity = android.view.Gravity.CENTER
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setStroke(2.dpToPx(), androidx.core.graphics.ColorUtils.setAlphaComponent(currentTextColor, 160))
            }
            val guard = app.olauncher.helper.TapGuard()
            setOnTouchListener { _, e ->
                if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) guard.down(e.eventTime, e.device?.isVirtual == false)
                false
            }
            setOnClickListener {
                if (!guard.counts()) return@setOnClickListener
                done++
                counter.text = context.getString(R.string.lockdown_taps_left, count - done)
                if (done >= count) {
                    dialog.dismiss()
                    onPass()
                }
            }
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER_HORIZONTAL
            addView(counter)
            addView(button, LinearLayout.LayoutParams(140.dpToPx(), 140.dpToPx()).apply { topMargin = 16.dpToPx() })
        }
        dialog = Sheet(context).setMascot(Mascot.RESTRICTIVE).setTitle(title).setView(box).setCancelable(false).setNegativeButton(R.string.cancel, null).show()
    }

    /** Each of [texts] typed out in turn, exactly, with pasting turned off */
    private fun type(title: String, texts: List<String>, ignoreSpaces: Boolean, onPass: () -> Unit) {
        var index = 0
        val shown = TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_BODY
            setLineSpacing(0f, 1.2f)
            // Not selectable, so it can't be copied
            setTextIsSelectable(false)
        }
        val progress = TextView(context, null, 0, R.style.TextSmall).apply {
            textSize = Style.TEXT_SMALL
            alpha = 0.6f
            setPadding(0, 6.dpToPx(), 0, 0)
        }
        val input = EditText(context).apply {
            maxLines = 8
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isLongClickable = false
            customSelectionActionModeCallback = noPaste
            customInsertionActionModeCallback = noPaste
        }
        fun show() {
            shown.text = texts[index]
            progress.text = if (texts.size > 1) context.getString(R.string.n_of, index + 1, texts.size) else ""
            input.setText("")
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(shown)
            addView(progress)
            addView(input)
        }
        show()
        val dialog = Sheet(context)
            .setMascot(Mascot.RESTRICTIVE)
            .setTitle(title)
            .setView(box)
            .setCancelable(false)
            .forgetsText()
            .showKeyboard()
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.okay, null)
            .show()
        dialog.getButton(DialogInterface.BUTTON_POSITIVE)?.setOnClickListener {
            if (!Challenge.matches(input.text.toString(), texts[index], ignoreSpaces)) {
                context.showToast(context.getString(R.string.lockdown_not_matching))
                return@setOnClickListener
            }
            index++
            if (index >= texts.size) {
                dialog.dismiss()
                onPass()
            } else show()
        }
    }

    /** Takes paste out of the text box's menus */
    private val noPaste = object : android.view.ActionMode.Callback {
        override fun onCreateActionMode(mode: android.view.ActionMode?, menu: android.view.Menu?) = true.also { strip(menu) }
        override fun onPrepareActionMode(mode: android.view.ActionMode?, menu: android.view.Menu?) = true.also { strip(menu) }
        override fun onActionItemClicked(mode: android.view.ActionMode?, item: android.view.MenuItem?) = false
        override fun onDestroyActionMode(mode: android.view.ActionMode?) {}
        private fun strip(menu: android.view.Menu?) {
            menu?.removeItem(android.R.id.paste)
            menu?.removeItem(android.R.id.pasteAsPlainText)
            menu?.removeItem(android.R.id.autofill)
        }
    }

    // --- Waiting ---

    private fun askWait() {
        val prefs = prefs
        val waitMs = Lockdown.challenge(prefs).amount * 60_000L
        when (val state = Lockdown.waitState(context, prefs)) {
            is Lockdown.WaitState.Waiting -> Sheet(context)
                .setMascot(Mascot.RESTRICTIVE)
                .setTitle(context.getString(R.string.lockdown_unlocks_in, Formats.duration(state.msLeft)))
                .setPositiveButton(R.string.okay, null)
                .setNegativeButton(R.string.lockdown_stop_waiting) { _, _ ->
                    Lockdown.cancelWait(prefs)
                    onChanged()
                }
                .show()
            else -> Sheet(context)
                .setTitle(R.string.lockdown_wait_title)
                .setMessage(context.getString(R.string.lockdown_wait_message, Formats.duration(waitMs), Formats.duration(Lockdown.READY_MS)))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.lockdown_start_wait) { _, _ ->
                    Lockdown.startWait(context, prefs)
                    onChanged()
                }
                .show()
        }
    }

    // --- The password ---

    /** Does [action] once the password is given, or straight away when there isn't one */
    fun requirePassword(action: () -> Unit) {
        val prefs = prefs
        if (!prefs.isLockdownPasswordSet) return action()
        askPassword(context.getString(R.string.enter_password)) { password ->
            if (PasswordHelper.verifyPassword(password, prefs.lockdownPasswordHash)) {
                Lockdown.startGrace()
                action()
            } else context.showToast(context.getString(R.string.password_incorrect))
        }
    }

    /** Sets a new password, after warning what losing it means; [onSet] once it's saved */
    fun setNewPassword(warn: Boolean, onSet: () -> Unit) {
        if (warn) {
            Sheet(context)
                .setMascot(Mascot.WARNING)
                .setTitle(R.string.catastrophic_warning)
                .setMessage(R.string.lockdown_password_warning)
                .setPositiveButton(R.string.next) { _, _ -> setNewPassword(false, onSet) }
                .setNegativeButton(R.string.cancel, null)
                .show()
            return
        }
        askPassword(context.getString(R.string.set_lockdown_password), generate = onSet) { first ->
            if (first.length < 4) return@askPassword context.showToast(context.getString(R.string.password_too_short))
            askPassword(context.getString(R.string.confirm_password)) { second ->
                if (first != second) return@askPassword context.showToast(context.getString(R.string.passwords_do_not_match))
                savePassword(first, onSet)
            }
        }
    }

    private fun savePassword(password: String, onSet: () -> Unit) {
        val prefs = prefs
        prefs.lockdownPasswordHash = PasswordHelper.hashPassword(password)
        prefs.lockdownPasswordPlaintext = password
        context.showToast(context.getString(R.string.password_set_success))
        onSet()
    }

    fun clearPassword() {
        val prefs = prefs
        prefs.lockdownPasswordHash = ""
        prefs.lockdownPasswordPlaintext = ""
    }

    /** [generate], when given, offers a made-up password and is called once that's saved */
    private fun askPassword(title: String, generate: (() -> Unit)? = null, onEntered: (String) -> Unit) {
        val context = context
        val input = EditText(context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = context.getString(R.string.enter_password)
        }
        val show = android.widget.CheckBox(context).apply {
            text = context.getString(R.string.show)
            setOnCheckedChangeListener { _, checked ->
                input.inputType = InputType.TYPE_CLASS_TEXT or if (checked) InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else InputType.TYPE_TEXT_VARIATION_PASSWORD
                input.setSelection(input.text.length)
            }
        }
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(input)
            addView(show)
        }
        val builder = Sheet(context)
            .setMascot(if (generate != null) Mascot.SETTINGS else Mascot.RESTRICTIVE)
            .setTitle(title)
            .setView(box)
            .showKeyboard()
            .setPositiveButton(R.string.okay) { _, _ -> onEntered(input.text.toString()) }
            .setNegativeButton(R.string.cancel, null)
        if (generate == null) builder.forgetsText()
        if (generate != null) builder.setNeutralButton(R.string.generate_password) { _, _ -> generatePassword(generate) }
        else if (prefs.passwordRecoveryEnabled) builder.setNeutralButton(R.string.recover_password) { _, _ -> recoveryOptions() }
        builder.show()
    }

    private fun generatePassword(onSet: () -> Unit) {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789!@#\$%^&*"
        val random = java.security.SecureRandom()
        val password = (1..32).map { chars[random.nextInt(chars.length)] }.joinToString("")
        Sheet(context)
            .setMascot(Mascot.WARNING)
            .setTitle(R.string.catastrophic_warning)
            .setMessage(context.getString(R.string.generated_password_warning, password))
            .setPositiveButton(R.string.save) { _, _ -> savePassword(password, onSet) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // --- Getting the password back ---

    private fun recoveryOptions() {
        val context = context
        val prefs = prefs
        val ways = mutableListOf<Pair<String, () -> Unit>>()
        if (prefs.recoveryTap500) ways += context.getString(R.string.recovery_tap_500) to { context.showToast(context.getString(R.string.recovery_tap_500_info)) }
        if (prefs.recoveryClue) ways += context.getString(R.string.recovery_clue) to {
            Sheet(context).setMascot(Mascot.SETTINGS).setTitle(R.string.recovery_clue).setMessage(prefs.recoveryClueText).setPositiveButton(R.string.okay, null).show()
        }
        if (prefs.recoveryEssay) ways += context.getString(R.string.recovery_essay) to { essay() }
        if (ways.isEmpty()) return context.showToast(context.getString(R.string.no_recovery_methods))
        Sheet(context)
            .setMascot(Mascot.RESTRICTIVE)
            .setTitle(R.string.recover_password)
            .setItems(ways.map { it.first }.toTypedArray()) { _, which -> ways[which].second() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun essay() {
        val input = EditText(context).apply {
            hint = context.getString(R.string.essay_prompt)
            maxLines = 10
            // No pasting it in
            customSelectionActionModeCallback = object : android.view.ActionMode.Callback {
                override fun onCreateActionMode(mode: android.view.ActionMode?, menu: android.view.Menu?) = true.also { menu?.removeItem(android.R.id.paste) }
                override fun onPrepareActionMode(mode: android.view.ActionMode?, menu: android.view.Menu?) = true.also { menu?.removeItem(android.R.id.paste) }
                override fun onActionItemClicked(mode: android.view.ActionMode?, item: android.view.MenuItem?) = false
                override fun onDestroyActionMode(mode: android.view.ActionMode?) {}
            }
        }
        Sheet(context)
            .setMascot(Mascot.RESTRICTIVE)
            .setTitle(R.string.recovery_essay)
            .setView(input)
            .setCancelable(false)
            .forgetsText()
            .showKeyboard()
            .setPositiveButton(R.string.okay) { _, _ ->
                val text = input.text.toString()
                if (text.length >= 500) showPassword() else context.showToast(context.getString(R.string.essay_too_short, text.length))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun showPassword() {
        val password = prefs.lockdownPasswordPlaintext.ifEmpty { return }
        Sheet(context)
            .setMascot(Mascot.SETTINGS)
            .setTitle(R.string.your_password_is)
            .setView(TextView(context).apply {
                text = password
                textSize = Style.TEXT_TITLE
                setTextIsSelectable(true)
            })
            .setPositiveButton(R.string.okay, null)
            .show()
    }

    companion object {

        /** A time of day, with the day when it isn't today */
        fun time(context: Context, epochMs: Long): String {
            val at = Lockdown.localTime(epochMs)
            // Tonight's midnight is "midnight", not tomorrow's 00:00
            if (at.toLocalTime() == java.time.LocalTime.MIDNIGHT && at.toLocalDate() == LocalDate.now().plusDays(1)) return context.getString(R.string.lockdown_midnight)
            val clock = Formats.time(context, at.toLocalTime())
            return if (at.toLocalDate() == LocalDate.now()) clock else at.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault())) + " " + clock
        }


        /** Why something can't be done right now */
        fun heldMessage(context: Context): String {
            val now = app.olauncher.helper.AppLocks.now(context)
            val prefs = Prefs(context)
            if (Lockdown.isOn(context, prefs)) return lockedMessage(context)
            val until = listOfNotNull(app.olauncher.helper.AppLocks.active(context, prefs).maxOfOrNull { it.value }, app.olauncher.t3.T3Lock.current(context)?.until).maxOrNull()
            return until?.let { context.getString(R.string.lockdown_locked_until, time(context, it)) } ?: context.getString(R.string.lockdown_locked)
        }

        fun lockedMessage(context: Context): String {
            val prefs = Prefs(context)
            return Lockdown.activeUntil(context, prefs)?.let { context.getString(R.string.lockdown_locked_until, time(context, it)) }
                ?: context.getString(R.string.lockdown_locked)
        }

        /** The block screen's reason line */
        /** The block screen's headline: "Blocked until 22:00", "Blocked until midnight", "Daily limit reached" */
        fun reasonText(context: Context, block: Lockdown.Block): String = when (block.reason) {
            Lockdown.Reason.TIME_LIMIT, Lockdown.Reason.OPENS_LIMIT -> context.getString(R.string.lockdown_reason_limit)
            Lockdown.Reason.NOT_ALLOWED -> block.until?.let { context.getString(R.string.lockdown_reason_not_allowed_until, endName(context, it)) }
                ?: context.getString(R.string.lockdown_reason_not_allowed)
            Lockdown.Reason.BLOCKED -> block.until?.let { context.getString(R.string.lockdown_reason_blocked_until, endName(context, it)) }
                ?: context.getString(R.string.lockdown_reason_blocked)
        }

        /** "midnight", or the time */
        private fun endName(context: Context, until: Long) = time(context, until)

        /** The block screen's detail line: what was used, and when it ends */
        fun detailText(context: Context, block: Lockdown.Block, pkg: String?): String {
            val prefs = Prefs(context)
            // The end is in the headline, except for limits
            val ends = when (block.reason) {
                Lockdown.Reason.TIME_LIMIT, Lockdown.Reason.OPENS_LIMIT -> context.getString(R.string.lockdown_resets_midnight)
                else -> if (block.until == null) context.getString(R.string.lockdown_until_turned_off) else null
            }
            val today = LocalDate.now().dayOfWeek
            val used = when (block.reason) {
                Lockdown.Reason.TIME_LIMIT -> pkg?.let { context.getString(R.string.lockdown_used, Formats.duration(Limits.ruleFor(prefs, it).minutesOn(today) * 60_000L)) }
                Lockdown.Reason.OPENS_LIMIT -> pkg?.let { val n = Limits.ruleFor(prefs, it).opensOn(today)
                    context.resources.getQuantityString(R.plurals.lockdown_opens, n, n) }
                else -> null
            }
            return listOfNotNull(used, ends).joinToString(" · ")
        }

        /** Why lockdown is on, in a few words, for under the status */
        fun whyText(context: Context): String? {
            val prefs = Prefs(context)
            return when (Lockdown.why(context, prefs)) {
                Lockdown.Why.MANUAL -> context.getString(R.string.lockdown_why_manual)
                Lockdown.Why.TIMER -> context.getString(R.string.lockdown_why_timer)
                Lockdown.Why.SCHEDULE -> Lockdown.schedules(prefs).firstOrNull { it.covers(java.time.LocalDateTime.now()) }
                    ?.let { context.getString(R.string.lockdown_why_schedule, scheduleName(context, it)) }
                Lockdown.Why.PLACE -> placeName(context, Social.currentPlace(context))?.let { context.getString(R.string.lockdown_why_place, it) }
                Lockdown.Why.SCREEN_TIME -> context.getString(R.string.lockdown_why_screen_time)
                Lockdown.Why.DEFENSIVE -> context.getString(R.string.lockdown_why_defensive)
                null -> null
            }
        }


        /** "0:42" or "1:05:00", for a countdown */
        fun clockText(ms: Long): String {
            val s = ((ms + 999) / 1000).coerceAtLeast(0)
            return if (s >= 3600) String.format(Locale.getDefault(), "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
            else String.format(Locale.getDefault(), "%d:%02d", s / 60, s % 60)
        }

        /** Break time in the pool, in whole minutes rounded down: "15m", "1h 5m" */
        fun poolText(ms: Long): String = app.olauncher.helper.Formats.minutes((ms / 60_000L).toInt())

        /** Why a break can't be taken now */
        fun cantBreakText(context: Context, can: Breaks.Can): String = when (can) {
            Breaks.Can.Yes -> ""
            Breaks.Can.Off -> context.getString(R.string.lockdown_breaks_off)
            Breaks.Can.NotLocked -> context.getString(R.string.lockdown_break_not_locked)
            is Breaks.Can.OnBreak -> context.getString(R.string.lockdown_break_until, time(context, can.until))
            is Breaks.Can.OffNow -> context.getString(R.string.lockdown_break_not_now, time(context, can.until))
            is Breaks.Can.Empty -> context.getString(R.string.lockdown_break_empty) +
                (can.next?.let { " · " + context.getString(R.string.lockdown_break_more_at, time(context, it)) } ?: "")
        }

        /** A device's name, or the devices': "Phone", "Phone and TV", "All devices" */
        fun deviceName(context: Context, devices: Int): String {
            fun name(device: Lockdown.Device) = context.getString(when (device) {
                Lockdown.Device.PHONE -> R.string.lockdown_device_phone
                Lockdown.Device.MAC -> R.string.lockdown_device_mac
                Lockdown.Device.TV -> R.string.lockdown_device_tv
            })
            val chosen = Lockdown.Device.values().filter { Lockdown.covers(devices, it) }
            return when (chosen.size) {
                0, 1 -> name(chosen.firstOrNull() ?: Lockdown.Device.PHONE)
                2 -> context.getString(R.string.list_and, name(chosen[0]), name(chosen[1]))
                else -> context.getString(R.string.lockdown_device_all)
            }
        }

        /** One device's state in a few words: "On until 07:00", "Break until 22:05", "Off" */
        fun deviceStatus(context: Context, device: Lockdown.Device): String {
            val prefs = Prefs(context)
            if (!Lockdown.isOn(context, prefs, device)) return context.getString(R.string.off)
            if (Lockdown.onBreak(prefs)) return context.getString(R.string.lockdown_break_until, time(context, Lockdown.breakUntil(prefs)))
            return Lockdown.activeUntil(context, prefs, device)?.let { context.getString(R.string.lockdown_on_until, time(context, it)) }
                ?: context.getString(R.string.on)
        }

        /** The notification's title */
        fun notificationTitle(context: Context): String {
            val prefs = Prefs(context)
            if (Lockdown.onBreak(prefs))
                return context.getString(R.string.lockdown_break_until, time(context, Lockdown.breakUntil(prefs)))
            return Lockdown.activeUntil(context)?.let { context.getString(R.string.lockdown_on_until_title, time(context, it)) }
                ?: context.getString(R.string.lockdown_on_title)
        }

        /** A place's name from its id in [Social]: a home, work, or a named place */
        fun placeName(context: Context, id: Int): String? = when {
            Social.isPlace(id) -> Places.place(context, id)?.name
            else -> null
        }

        /** "Weekdays 18:00–22:00" */
        fun scheduleName(context: Context, schedule: Lockdown.Schedule, short: Boolean = false): String {
            fun name(day: java.time.DayOfWeek) = day.getDisplayName(java.time.format.TextStyle.SHORT, Locale.getDefault())
            val days = when (schedule.days) {
                Lockdown.EVERY_DAY -> context.getString(R.string.lockdown_every_day)
                Lockdown.WEEKDAYS -> context.getString(R.string.lockdown_weekdays)
                Lockdown.WEEKENDS -> context.getString(R.string.lockdown_weekends)
                else -> java.time.DayOfWeek.values().filter { schedule.on(it) }.let { on ->
                    if (short) DayRuns.of(on).joinToString(", ") { (from, to) -> if (from == to) name(from) else name(from) + "–" + name(to) }
                    else on.joinToString(", ") { name(it) }
                }
            }
            if (schedule.start == schedule.end) return days + " " + context.getString(R.string.lockdown_all_day).lowercase(Locale.getDefault())
            val times = Formats.timeRange(context, Formats.minutesOfDay(schedule.start), Formats.minutesOfDay(schedule.end))
            return days + " " + if (short) times.replace(' ', '\u00A0') else times
        }

        /** Says [message] in lockdown's sheet, or a toast when the accessibility service isn't on */
        fun locked(context: Context, message: String) {
            if (!app.olauncher.helper.MyAccessibilityService.showLocked(message)) context.showToast(message)
        }

        /** Says it's locked when [lock] is, and returns whether it is */
        fun stopIfLocked(context: Context, lock: Lockdown.Lock): Boolean {
            if (!Lockdown.isLocked(context, lock)) return false
            locked(context, lockedMessage(context))
            return true
        }

        /** Lockdown's state in a few words */
        fun status(context: Context): String {
            val prefs = Prefs(context)
            if (!Lockdown.isOn(context, prefs)) {
                return Lockdown.nextScheduled(prefs, app.olauncher.helper.DefensiveStore.windows(context))?.let { context.getString(R.string.lockdown_off_next, time(context, it)) }
                    ?: context.getString(R.string.off)
            }
            if (Lockdown.onBreak(prefs)) return deviceStatus(context, Lockdown.Device.PHONE)
            val on = Lockdown.activeUntil(context, prefs)?.let { context.getString(R.string.lockdown_on_until, time(context, it)) }
                ?: context.getString(R.string.on)
            if (Lockdown.timedActive(context, prefs) || Lockdown.challenge(prefs).type != Challenge.Type.WAIT) return on
            return when (val wait = Lockdown.waitState(context, prefs)) {
                is Lockdown.WaitState.Waiting -> on + " · " + context.getString(R.string.lockdown_unlocks_in, Formats.duration(wait.msLeft))
                is Lockdown.WaitState.Ready -> on + " · " + context.getString(R.string.lockdown_unlocked_for, Formats.duration(wait.msLeft))
                else -> on
            }
        }
    }
}
