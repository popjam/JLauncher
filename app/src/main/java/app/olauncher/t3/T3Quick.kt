package app.olauncher.t3

// The quick Personal Assistant sheet (T3 Mod spec t3-phone-revamp-quick-assistant.md): which project is Personal Assistant,
// what a press of the side key does, which reply the sheet opens on, the face's state, moving the draft between projects
// and the shared project order's keys. Pure rules, no Android (tested in T3QuickTest).

/** Personal Assistant: known by its icon, else by its title */
object T3Pa {
    const val ICON_ID = "personal-assistant"
    const val TITLE = "personal assistant"

    fun isPa(iconId: String?, title: String?): Boolean =
        iconId == ICON_ID || title?.trim()?.lowercase() == TITLE

    fun isPa(p: T3Project) = isPa(p.iconId, p.title)
    fun isPa(i: T3Item) = isPa(i.iconId, i.projectTitle)

    /** The 11x11 happy face (the icon set's, drawn by the phone when the server's set lacks it) */
    val GRID = listOf(
        "...XXXXX...",
        "..X.....X..",
        ".X.......X.",
        "X..X...X..X",
        "X.........X",
        "X.........X",
        "X..X...X..X",
        "X...XXX...X",
        ".X.......X.",
        "..X.....X..",
        "...XXXXX...",
    ).joinToString("\n")

    /** The icon the phone falls back to */
    val ICON = T3Icon(ICON_ID, "Personal Assistant", listOf("Personal Assistant", "Assistant"), 0xFFFFFFFF.toInt(), GRID)
}

/** What Personal Assistant is doing, for its face: happy, plain, wondering, worried */
enum class T3PaState { IDLE, WORKING, WAITING, FAILED }

object T3PaStates {
    /**
     * [waiting]: a quiz or approval of Personal Assistant's waits; [working]: one of its threads runs (or a message from the
     * sheet is on its way); [failed]: its newest unread finished item stopped.
     */
    fun of(waiting: Boolean, working: Boolean, failed: Boolean): T3PaState = when {
        waiting -> T3PaState.WAITING
        working -> T3PaState.WORKING
        failed -> T3PaState.FAILED
        else -> T3PaState.IDLE
    }

    /** From the kept inbox ([items], unread), the running Personal Assistant threads ([running]) and a send on its way */
    fun of(items: List<T3Item>, running: Int, sending: Boolean): T3PaState {
        val pa = items.filter { T3Pa.isPa(it) }
        val waiting = pa.any { it.kind == T3Kind.QUIZ || it.kind == T3Kind.WAITING || T3Requests.isRequest(it) }
        val newest = T3Inbox.newestFirst(pa.filter { it.kind == T3Kind.DONE || it.kind == T3Kind.STOPPED }).firstOrNull()
        return of(waiting, running > 0 || sending, newest?.kind == T3Kind.STOPPED)
    }
}

/** What the sheet shows: a new message, a reply (the last exchange of a thread) or a waiting quiz */
enum class T3QuickMode { NEW, REPLY, QUIZ }

/** Settings › Projects › T3 › Personal Assistant: which replies a press opens on */
enum class T3QuickReplies(val wire: String) {
    /** Any unread Personal Assistant reply, started anywhere */
    ALL("all"),
    /** Any project's reply to a message sent from the sheet */
    SENT_HERE("sentHere"),
    /** Personal Assistant's replies to messages sent from the sheet */
    PA_SENT_HERE("paSentHere");

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: ALL
    }
}

/** With several unread replies: only the newest, then nothing (default); newest then the next; oldest first */
enum class T3QuickSeveral(val wire: String) {
    NEWEST_ONLY("newestOnly"), NEWEST_FIRST("newestFirst"), OLDEST_FIRST("oldestFirst");

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: NEWEST_ONLY
    }
}

enum class T3SideButton(val wire: String) {
    GLASS("glass"), OVERLAY("overlay"), CHAT("chat"), CARD("card"), VOICE("voiceNote");

    val isChat get() = this == GLASS || this == CHAT

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: OVERLAY
    }
}

enum class T3ChatPill(val id: String, val action: String) {
    SCREEN("screen", "addScreen"),
    FILE("file", "attachFile"),
    PHOTO("photo", "takePhoto"),
    IMAGE("image", "attachImage"),
    SCREENSHOTS("screenshots", "screenshots"),
    COPY("copy", "copyAll"),
}

enum class T3PillStyle(val wire: String) {
    COLOUR("colour"), OUTLINE("outline");

    companion object {
        fun of(wire: String?) = entries.firstOrNull { it.wire == wire } ?: COLOUR
    }
}

enum class T3KeyAction { NOTHING, CLOSE_OVERLAY, START_MIC, STOP_AND_SEND, NEW_CHAT }

enum class T3ToChat { STAY, CANCEL, DROP_WRITING, GO }

/**
 * The sheet as a press finds it: [overlay] the hold menu or project list is open, [listening] the mic records, [transcribing]
 * its words are being written out, [mode] what the sheet shows.
 */
data class T3KeyState(val overlay: Boolean = false, val listening: Boolean = false, val transcribing: Boolean = false, val mode: T3QuickMode = T3QuickMode.NEW)

object T3QuickRules {

    /** The sheet's own draft (apart from New update's per project) */
    const val DRAFT_KEY = "quick"

    fun turnsGlass(stored: String?): Boolean = stored == null || stored == T3SideButton.CHAT.wire

    fun refuses(rowLocked: Boolean, opens: T3SideButton, requestWaits: Boolean): Boolean = rowLocked && when (opens) {
        T3SideButton.VOICE -> false
        T3SideButton.CHAT, T3SideButton.GLASS -> !requestWaits
        T3SideButton.CARD, T3SideButton.OVERLAY -> true
    }

    fun asked(choice: T3SideButton, held: Boolean, bubble: Boolean): T3SideButton = when {
        held -> T3SideButton.GLASS
        bubble -> T3SideButton.CHAT
        else -> choice
    }

    fun chatPress(recording: Boolean, writingOut: Boolean, sending: Boolean, covered: Boolean): T3KeyAction =
        press(T3KeyState(overlay = covered, listening = recording, transcribing = writingOut || sending && !recording))

    fun toChat(recording: Boolean, writingOut: Boolean, sendAsked: Boolean): T3ToChat = when {
        recording -> T3ToChat.CANCEL
        writingOut && sendAsked -> T3ToChat.STAY
        writingOut -> T3ToChat.DROP_WRITING
        else -> T3ToChat.GO
    }

    fun pills(on: Boolean, off: Set<String>, overApp: Boolean): List<T3ChatPill> =
        if (!on) emptyList() else T3ChatPill.entries.filter { it.id !in off && (overApp || it != T3ChatPill.SCREEN) }

    fun cardPills(on: Boolean, off: Set<String>): List<T3ChatPill> = pills(on, off, overApp = true) - T3ChatPill.COPY

    fun opens(choice: T3SideButton, cardAsked: Boolean, chatUsable: Boolean, chatHidden: Boolean): T3SideButton = when {
        cardAsked -> T3SideButton.CARD
        choice.isChat && (!chatUsable || chatHidden) -> T3SideButton.CARD
        choice == T3SideButton.OVERLAY && !chatUsable -> T3SideButton.CARD
        else -> choice
    }

    /**
     * A press of the side key with the sheet open: listening = stop and send; writing out = nothing; a menu or the list open =
     * close it; a reply or quiz showing = a new chat; a new message (empty or not) = the mic (it adds to what's typed).
     */
    fun press(s: T3KeyState): T3KeyAction = when {
        s.transcribing -> T3KeyAction.NOTHING
        s.listening -> T3KeyAction.STOP_AND_SEND
        s.overlay -> T3KeyAction.CLOSE_OVERLAY
        s.mode != T3QuickMode.NEW -> T3KeyAction.NEW_CHAT
        else -> T3KeyAction.START_MIC
    }

    /**
     * The finished item a press opens on, from the unread [items] (the kept inbox, read ones already gone): done or stopped,
     * matching [replies] ([sentHere]: threads started or replied to from the sheet), by [several]. Newest only shows the
     * newest only when it's newer than the last one the sheet showed ([lastShownAt], ms), so a second press after reading it
     * opens a new message.
     */
    fun unread(items: List<T3Item>, replies: T3QuickReplies, several: T3QuickSeveral, sentHere: Set<String>, lastShownAt: Long): T3Item? {
        val matching = T3Inbox.newestFirst(items.filter { i ->
            (i.kind == T3Kind.DONE || i.kind == T3Kind.STOPPED) && when (replies) {
                T3QuickReplies.ALL -> T3Pa.isPa(i)
                T3QuickReplies.SENT_HERE -> i.threadId in sentHere
                T3QuickReplies.PA_SENT_HERE -> T3Pa.isPa(i) && i.threadId in sentHere
            }
        })
        return when (several) {
            T3QuickSeveral.NEWEST_ONLY -> matching.firstOrNull()?.takeIf { (T3Inbox.millis(it.at) ?: Long.MAX_VALUE) > lastShownAt }
            T3QuickSeveral.NEWEST_FIRST -> matching.firstOrNull()
            T3QuickSeveral.OLDEST_FIRST -> matching.lastOrNull()
        }
    }

    /** A quiz Personal Assistant is waiting on (not snoozed), the newest */
    fun waitingQuiz(items: List<T3Item>, now: Long = System.currentTimeMillis()): T3Item? =
        T3Inbox.newestFirst(items.filter { it.kind == T3Kind.QUIZ && T3Pa.isPa(it) && !T3Inbox.snoozed(it, now) }).firstOrNull()

    /**
     * What the sheet opens on: a draft being written comes back as it was; else an unread reply ([unread]); else a waiting
     * quiz ([quiz]); else a new message
     */
    fun opening(draftEmpty: Boolean, unread: T3Item?, quiz: T3Item?): T3QuickMode = when {
        !draftEmpty -> T3QuickMode.NEW
        unread != null -> T3QuickMode.REPLY
        quiz != null -> T3QuickMode.QUIZ
        else -> T3QuickMode.NEW
    }

    /** How far the computer's clock may be behind the phone's for Stay open's answer to still count as new */
    const val CLOCK_SLACK_MS = 2 * 60_000L

    /**
     * Stay open: the answer to a message sent to [threadId] at [since] (phone ms): a reply (done or stopped) or a quiz in that
     * thread that wasn't there before the send ([oldKeys]: the thread's items then) and isn't from well before it. Newest first.
     */
    fun stayOpenAnswer(items: List<T3Item>, threadId: String, since: Long, oldKeys: Set<String>): T3Item? =
        T3Inbox.newestFirst(items.filter { i ->
            i.threadId == threadId && (i.kind == T3Kind.DONE || i.kind == T3Kind.STOPPED || i.kind == T3Kind.QUIZ) &&
                i.key !in oldKeys && (T3Inbox.millis(i.at)?.let { it >= since - CLOCK_SLACK_MS } ?: true)
        }).firstOrNull()

    /** The draft moved to another project: text, files, skills, size and quiz go with it; machine and agent go back to the default */
    fun moved(d: T3Draft): T3Draft = d.copy(environmentId = null, model = null)

    /** The project after [current] (a project key) in [projects], wrapping round; the first when [current] isn't there */
    fun next(projects: List<T3Project>, current: String?): T3Project? {
        if (projects.isEmpty()) return null
        val at = projects.indexOfFirst { T3ProjectOrder.key(it) == current }
        return projects[(at + 1) % projects.size]
    }

    /** Personal Assistant in [projects], else the first */
    fun home(projects: List<T3Project>): T3Project? = projects.firstOrNull { T3Pa.isPa(it) } ?: projects.firstOrNull()


    /** The hold menu's items for [mode] (resolution 12): New message only away from an empty new message; Machine and Size only for a new message */
    fun menu(mode: T3QuickMode, empty: Boolean, assistantOnly: Boolean = false): Set<T3QuickItem> {
        val all = T3QuickItem.entries.toMutableSet()
        if (assistantOnly) all -= setOf(T3QuickItem.MACHINE, T3QuickItem.AGENT, T3QuickItem.SIZE, T3QuickItem.SKILLS, T3QuickItem.QUIZ_FIRST)
        if (mode == T3QuickMode.NEW && empty) all -= T3QuickItem.NEW_MESSAGE
        if (mode == T3QuickMode.REPLY) {
            all -= T3QuickItem.MACHINE
            all -= T3QuickItem.SIZE
        }
        return all
    }
}

/** The sheet's hold-menu items, top to bottom */
enum class T3QuickItem { MACHINE, AGENT, SIZE, SKILLS, ATTACH_FILE, TAKE_PHOTO, ATTACH_IMAGE, SCREENSHOTS, ADD_SCREEN, QUIZ_FIRST, NEW_MESSAGE }

/**
 * One hand-set project order on every device (resolution 2): a project's key is `icon:<iconId>` unless its icon is the folder
 * fallback (or missing), else `title:<title trimmed, lower case>` — the same as T3 Mod's `projectOrderKey`.
 */
object T3ProjectOrder {
    fun key(p: T3Project): String = key(p.iconId, p.title)

    fun key(iconId: String?, title: String): String =
        iconId?.trim()?.takeIf { it.isNotEmpty() && it != T3Inbox.FALLBACK_ICON }?.let { "icon:$it" } ?: "title:${title.trim().lowercase()}"

    /** An older build's key (the bare icon id or title) in today's form for [projects]; kept as it is when none match */
    fun upgraded(order: List<String>, projects: List<T3Project>): List<String> = order.map { k ->
        if (k.startsWith("icon:") || k.startsWith("title:")) k
        else projects.firstOrNull { it.iconId == k || it.title.trim().lowercase() == k }?.let(::key) ?: k
    }.distinct()

    /** [projects] in [order] (keys, older ones too); projects not in it follow in the server's order */
    fun apply(projects: List<T3Project>, order: List<String>): List<T3Project> =
        T3DraftRules.ordered(projects, upgraded(order, projects), ::key)

    /** The whole order after a drag of [moved] (keys in their new order) over [projects] shown in [order] */
    fun dragged(order: List<String>, projects: List<T3Project>, moved: List<String>): List<String> {
        val now = apply(projects, order).map(::key)
        val rest = upgraded(order, projects).filter { it !in moved && it !in now }
        return moved + now.filter { it !in moved } + rest
    }
}
