package app.olauncher.ui

import app.olauncher.alarm.AlarmIcons

internal object RowIcons {

    private fun icon(vararg rows: String) = rows.joinToString("\n")

    val PLUS = icon("...........", "....XXX....", "....XXX....", "....XXX....", ".XXXXXXXXX.", ".XXXXXXXXX.", ".XXXXXXXXX.", "....XXX....", "....XXX....", "....XXX....", "...........")
    val LETTER = icon("...........", "....XXX....", "....XXX....", "...XX.XX...", "...XX.XX...", "..XX...XX..", "..XXXXXXX..", ".XXXXXXXXX.", ".XX.....XX.", ".XX.....XX.", "...........")
    val EYE = icon("...........", "...........", "...XXXXX...", ".XXX...XXX.", "XX..XXX..XX", "X..XXXXX..X", "XX..XXX..XX", ".XXX...XXX.", "...XXXXX...", "...........", "...........")
    val TRASH = icon("....XXX....", ".XXXXXXXXX.", "...........", "..XXXXXXX..", "..X.X.X.X..", "..X.X.X.X..", "..X.X.X.X..", "..X.X.X.X..", "..X.X.X.X..", "..XXXXXXX..", "...........")
    val BELL = icon(".....X.....", "...XXXXX...", "..XXXXXXX..", "..XXXXXXX..", "..XXXXXXX..", "..XXXXXXX..", ".XXXXXXXXX.", "XXXXXXXXXXX", "...........", "....XXX....", "...........")
    val LEFT = icon("...........", "....X......", "...XX......", "..XXX......", ".XXXXXXXXXX", "XXXXXXXXXXX", ".XXXXXXXXXX", "..XXX......", "...XX......", "....X......", "...........")
    val RIGHT = icon("...........", "......X....", "......XX...", "......XXX..", "XXXXXXXXXX.", "XXXXXXXXXXX", "XXXXXXXXXX.", "......XXX..", "......XX...", "......X....", "...........")
    val DOWN = icon("....XXX....", "....XXX....", "....XXX....", "....XXX....", "....XXX....", ".XXXXXXXXX.", "..XXXXXXX..", "...XXXXX...", "....XXX....", ".....X.....", "...........")
    val KEYS = icon("...........", "...........", "XXXXXXXXXXX", "X.X.X.X.X.X", "XXXXXXXXXXX", "X.X.X.X.X.X", "XXXXXXXXXXX", "XX.......XX", "XXXXXXXXXXX", "...........", "...........")
    val JOIN = icon("...........", "XX.........", ".XX........", "..XX.......", "...XXXXXXX.", "....XXXXXXX", "...XXXXXXX.", "..XX.......", ".XX........", "XX.........", "...........")
    val SPLIT = icon("...........", ".........XX", "........XX.", ".......XX..", ".XXXXXXX...", "XXXXXXX....", ".XXXXXXX...", ".......XX..", "........XX.", ".........XX", "...........")
    val WIFI = icon("...........", "..XXXXXXX..", ".XX.....XX.", "XX..XXX..XX", "...XX.XX...", "..XX...XX..", ".....X.....", "....XXX....", ".....X.....", "...........", "...........")
    val HALF = icon("...XXXXX...", ".XX..XXXXX.", ".X...XXXXX.", "X....XXXXXX", "X....XXXXXX", "X....XXXXXX", "X....XXXXXX", "X....XXXXXX", ".X...XXXXX.", ".XX..XXXXX.", "...XXXXX...")
    val FROST = icon("...........", ".....X.....", "..X..X..X..", "...X.X.X...", "....XXX....", ".XXXXXXXXX.", "....XXX....", "...X.X.X...", "..X..X..X..", ".....X.....", "...........")
    val WIND = icon("...........", "......XX...", ".....X..X..", "........X..", ".XXXXXXX...", "...........", ".XXXXXXXX..", ".........X.", "......X..X.", ".......XX..", "...........")
    val GLASS = icon("...XXXXX...", ".XX.....XX.", ".X..XX...X.", "X..X......X", "X.X.......X", "X.........X", "X.......X.X", "X......X..X", ".X...XX..X.", ".XX.....XX.", "...XXXXX...")

    private val CLOCK get() = FolderIcons.CLOCK
    private val COLOUR get() = TamaToolIcons.PALETTE
    private val SIZE get() = T3PageIcons.SIZE
    private val IMAGE get() = T3PageIcons.IMAGE

    internal val known: Map<String, String> by lazy {
        mapOf(
            "layout" to SettingsIcons.CARDS, "homeParts" to FolderIcons.CARDS, "homeAppList" to SettingsIcons.APPS, "appsOnHome" to SettingsIcons.APPS,
            "homePages" to FolderIcons.BUBBLES, "clock" to CLOCK, "alignment" to FolderIcons.LIST, "bottom" to DOWN, "moveWidgets" to SettingsIcons.GESTURES,
            "homeAvatar" to StatIcons.MOOD, "drawing" to EYE, "drawingSize" to SIZE, "bubbleSize" to SIZE, "drawingBadge" to BELL, "drawingReset" to StatIcons.LOOP, "faces" to StatIcons.MOOD,
            "drawingSky" to StatIcons.SUN, "skyHot" to T3Icons.THERMOMETER, "skyFrosty" to FROST, "skyWindy" to WIND, "drawingGlass" to GLASS,
            "scene" to StatIcons.MOOD, "sceneWeather" to StatIcons.SUN, "sceneLight" to HALF, "sceneCreatures" to StatIcons.CHECK, "sceneVisits" to StatIcons.HOME,
            "sceneVisitDays" to FolderIcons.CALENDAR, "sceneMoney" to StatIcons.MONEY, "sceneScreen" to StatIcons.SCREEN, "sceneLock" to StatIcons.LOCK,
            "sceneAppointment" to FolderIcons.CALENDAR, "sceneAppointmentMinutes" to CLOCK, "sceneSigns" to ListIcons.PIN, "sceneWalk" to StatIcons.STEPS, "sceneAlarm" to BELL,
            "scenePhone" to StatIcons.BATTERY, "sceneSleepMinutes" to CLOCK,
            "textSize" to LETTER, "home.t3TextSize" to LETTER, "home.assistantTextSize" to LETTER, "t3.textSize" to LETTER, "theme" to HALF, "statusBar" to StatIcons.BATTERY,
            "screenTime" to StatIcons.SCREEN, "weather" to StatIcons.SUN, "temperature" to T3Icons.THERMOMETER, "hidden" to EYE,
            "part.show." to EYE, "part.place." to ListIcons.PIN, "part.size." to SIZE, "part.color." to COLOUR, "part.opens." to SettingsIcons.APPS, "part." to FolderIcons.CARDS,
            "widgetDetails" to FolderIcons.LIST, "lookReset" to StatIcons.LOOP, "partReset" to StatIcons.LOOP, "icons" to SettingsIcons.APPS, "iconSize" to SIZE,
            "iconColors" to COLOUR, "iconColor" to COLOUR, "appTextSize" to LETTER, "appTextColor" to COLOUR, "rowTap" to SettingsIcons.GESTURES, "counts" to BELL,
            "swipeLeft" to LEFT, "swipeRight" to RIGHT, "swipeDown" to DOWN, "doubleTap" to StatIcons.LOCK, "homeOnHome" to StatIcons.HOME, "recentsCard" to FolderIcons.CARDS,
            "hiddenApps" to EYE, "listStyle" to FolderIcons.LIST, "autoDraw" to SettingsIcons.NOTES, "keyboard" to KEYS, "singleMatch" to FolderIcons.SEARCH, "app:" to SettingsIcons.APPS,
            "checkIn" to SettingsIcons.CHECK_IN, "time" to CLOCK, "asks" to T3Icons.QUESTION, "missed" to FolderIcons.CALENDAR, "until" to CLOCK,
            "limit" to StatIcons.MONEY, "carryOver" to FolderIcons.WEEKLY, "onHome" to StatIcons.HOME, "essentials" to ListIcons.BAG,
            "find" to ListIcons.PIN, "today" to FolderIcons.DAILY, "routes" to StatIcons.STEPS, "dayPlaces" to FolderIcons.CALENDAR, "delete" to TRASH, "homes" to StatIcons.HOME,
            "item." to StatIcons.CHECK, "calls" to StatIcons.PHONE, "weekStarts" to FolderIcons.CALENDAR, "newOnHome" to PLUS, "report" to FolderIcons.CHART,
            "claudeKey" to FolderIcons.KEY, "summarise" to SettingsIcons.NOTES, "dictationLanguage" to FolderIcons.GLOBE, "voiceToText" to StatIcons.MIC, "liveWords" to StatIcons.CHAT,
            "list." to FolderIcons.LIST, "autoSearch" to FolderIcons.SEARCH, "readAhead" to StatIcons.LOOP, "readAheadMinutes" to CLOCK, "projectsSeconds" to CLOCK, "holdOrder" to StatIcons.LOOP, "hidden." to EYE, "stat." to StatIcons.MOOD, "newStat" to PLUS,
            "fewerScreenChanges" to StatIcons.SCREEN, "screenOffChecks" to StatIcons.PHONE_SMALL, "musicBackup" to StatIcons.MUSIC, "newsEvery" to StatIcons.LAPTOP,
            "folder" to StatIcons.FOLDER, "export" to TamaToolIcons.EXPORT, "import" to TamaToolIcons.IMPORT,
            "launcher" to StatIcons.HOME, "tutorial" to StatIcons.BOOK, "appInfo" to SettingsIcons.ABOUT, "version" to ListIcons.TAG, "lastError" to StatIcons.WARNING, "update" to DOWN,
            "pageStyle" to FolderIcons.LIST, "cardTitle" to SettingsIcons.CARDS, "cardTitleSize" to SIZE, "cardTitleSide" to LEFT, "cardControls" to FolderIcons.SLIDERS,
            "cardTags" to ListIcons.TAG, "cardTagSize" to SIZE, "none" to FolderIcons.LIST,
            "showInList" to EYE, "inList" to EYE, "name" to SettingsIcons.NOTES, "icon" to IMAGE, "colour" to COLOUR, "bubbleSize" to SIZE, "map" to ListIcons.PIN,
            "wifi." to WIFI, "addWifi" to PLUS, "kind" to StatIcons.HOME, "remove" to TRASH, "name." to ListIcons.TAG, "merge" to JOIN, "split" to SPLIT, "combine" to JOIN,
            "daily" to SettingsIcons.CHECK_IN, "medicine" to StatIcons.CAPSULE, "nextDay" to FolderIcons.CALENDAR, "invert" to StatIcons.LOOP, "scale" to FolderIcons.SLIDERS,
            "labels" to ListIcons.TAG, "phrases" to StatIcons.CHAT, "labelsDefault" to StatIcons.LOOP, "labelsClear" to TRASH, "phrasesClear" to TRASH, "card:" to SettingsIcons.CARDS,
            "alarm." to BELL, "alarm.on" to StatIcons.CHECK, "alarm.time" to CLOCK, "alarm.days" to FolderIcons.CALENDAR, "alarm.tasks" to FolderIcons.LIST, "alarm.steps" to StatIcons.STEPS,
            "alarm.shakes" to StatIcons.PHONE_SMALL, "alarm.sums" to AlarmIcons.SUMS, "alarm.hard" to FolderIcons.SLIDERS, "alarm.code" to AlarmIcons.CODE, "alarm.photo" to AlarmIcons.CAMERA,
            "alarm.tag" to WIFI, "alarm.snoozes" to StatIcons.SLEEP, "alarm.snoozeMinutes" to CLOCK, "alarm.check" to EYE, "alarm.checkBy" to FolderIcons.SLIDERS, "alarm.sound" to StatIcons.MUSIC, "alarm.volume" to FolderIcons.SLIDERS,
            "alarm.louder" to FolderIcons.CHART, "alarm.vibrate" to StatIcons.PHONE_SMALL, "alarm.look" to StatIcons.SUN, "alarm.name" to SettingsIcons.NOTES, "alarm.delete" to TRASH,
            "alarms." to CLOCK, "alarms.onHome" to StatIcons.HOME, "alarms.clockOpens" to BELL, "alarms.checkSteps" to StatIcons.STEPS, "alarms.stillMinutes" to StatIcons.SLEEP,
            "alarms.louderSeconds" to FolderIcons.CHART,
            "workout." to StatIcons.DUMBBELL, "workout.name" to SettingsIcons.NOTES, "workout.muscles" to StatIcons.DUMBBELL, "workout.measure" to FolderIcons.SLIDERS,
            "workout.sets" to FolderIcons.LIST, "workout.reps" to StatIcons.LOOP, "workout.seconds" to CLOCK, "workout.weight" to StatIcons.DUMBBELL,
            "workout.smallStep" to SIZE, "workout.largeStep" to SIZE, "workout.fillExercise" to StatIcons.CHECK,
            "almanac.columns" to FolderIcons.CARDS, "almanac.order" to FolderIcons.LIST, "almanac.moment" to BELL, "almanac.download" to DOWN, "almanac.space" to StatIcons.PHONE,
            "stepGoal" to StatIcons.STEPS, "pornFromMac" to StatIcons.LAPTOP, "folder:" to StatIcons.FOLDER, "project." to StatIcons.FOLDER, "search." to FolderIcons.SEARCH,
            "stats" to StatIcons.MOOD, "lists" to SettingsIcons.LISTS,

            "status" to StatIcons.LOCK, "device." to StatIcons.SCREEN, "device.1" to StatIcons.PHONE, "device.2" to StatIcons.LAPTOP, "device.4" to StatIcons.TV,
            "start" to StatIcons.LOCK, "addTime" to PLUS, "endBreak" to StatIcons.LOCK, "takeBreak" to StatIcons.COFFEE, "keepOn" to StatIcons.LOCK, "endEarly" to StatIcons.UNLOCK,
            "section.schedules" to FolderIcons.CALENDAR, "section.places" to ListIcons.PIN, "section.screenTime" to StatIcons.SCREEN, "section.defensive" to StatIcons.WARNING,
            "section.blocks" to StatIcons.GEAR, "section.unlock" to StatIcons.UNLOCK, "section.breaks" to StatIcons.COFFEE, "section.secret" to FolderIcons.KEY,
            "section.onScreen" to EYE, "section.devices" to StatIcons.LAPTOP,
            "blockNew" to SettingsIcons.APPS, "appsAndSites" to SettingsIcons.APPS, "limits" to CLOCK, "setup" to FolderIcons.PLAY,
            "keepHome" to StatIcons.HOME, "accessibility" to StatIcons.GEAR, "lock.APP_LIST" to SettingsIcons.APPS, "lock.APP_CHANGES" to ListIcons.BAG, "lock.HIDDEN_APPS" to EYE,
            "lock.LAUNCHER" to StatIcons.HOME, "lock.PROTECT" to StatIcons.LOCK, "lock.SYSTEM_SETTINGS" to StatIcons.GEAR, "lock." to StatIcons.LOCK,
            "appLock." to StatIcons.LOCK, "appLock.phoneSites" to StatIcons.PHONE, "appLock.mac" to StatIcons.LAPTOP, "appLock.tv" to StatIcons.TV,
            "t3Lock." to ProjectArt.T3, "t3Lock.notifications" to BELL, "t3Lock.byType." to BELL, "t3Lock.browser" to FolderIcons.GLOBE,
            "schedule." to FolderIcons.CALENDAR, "schedules" to FolderIcons.CALENDAR, "addSchedule" to PLUS, "place." to ListIcons.PIN, "places" to ListIcons.PIN, "addPlace" to PLUS,
            "trigger." to StatIcons.SCREEN, "running." to StatIcons.LOCK, "lockAfter" to CLOCK, "addTrigger" to PLUS,
            "defensive.on" to StatIcons.WARNING, "defensive.shop" to ListIcons.BAG, "defensive.screen" to StatIcons.SCREEN, "defensive.late" to StatIcons.SLEEP,
            "defensive.morning" to StatIcons.SUNRISE, "defensive.app" to SettingsIcons.APPS, "defensive.spend" to StatIcons.MONEY, "defensive." to StatIcons.WARNING,
            "pauseLength" to StatIcons.PAUSE, "pauseGrows" to FolderIcons.CHART, "useFor" to CLOCK,
            "pool" to FolderIcons.COINS, "off." to FolderIcons.CANCELLED, "earn" to StatIcons.COFFEE, "every" to StatIcons.LOOP, "cap" to FolderIcons.PROGRESS, "reset" to FolderIcons.DAILY,
            "needs" to StatIcons.UNLOCK, "makeUp" to PLUS, "screenOff" to StatIcons.PHONE_SMALL, "bubble" to FolderIcons.BUBBLES, "noBreaks" to FolderIcons.CANCELLED, "addOff" to PLUS,
            "auto" to StatIcons.PAUSE, "phrase" to StatIcons.CHAT, "changePassword" to FolderIcons.KEY, "setPassword" to FolderIcons.KEY, "recovery" to StatIcons.LOOP,
            "tap500" to SettingsIcons.GESTURES, "clue" to StatIcons.BULB, "essay" to SettingsIcons.NOTES,
            "widget" to StatIcons.HOME, "greyscale" to HALF, "notification" to BELL, "phone" to StatIcons.PHONE, "mac" to StatIcons.LAPTOP, "tv" to StatIcons.TV, "assistant" to StatIcons.MOOD,
            "screenPictures" to IMAGE, "messages" to StatIcons.CHAT, "notifications.on" to BELL, "notifications.leaveOut" to SettingsIcons.APPS, "notifications.days" to FolderIcons.CALENDAR,
            "modifySettings" to StatIcons.GEAR, "dndAccess" to StatIcons.SLEEP,
            "addSite" to PLUS, "noBlocked" to FolderIcons.LIST, "usageAccess" to StatIcons.SCREEN, "noApps" to FolderIcons.LIST, "add:" to PLUS, "limit:" to CLOCK,
            "limitTime" to CLOCK, "limitOpens" to FolderIcons.PLAY, "limitMode" to StatIcons.LOCK, "limitPause" to StatIcons.PAUSE, "limitUseFor" to CLOCK, "limitLockdown" to StatIcons.LOCK,
            "usage" to StatIcons.SCREEN, "blocks" to SettingsIcons.APPS, "turnsOn" to FolderIcons.CALENDAR, "unlock" to StatIcons.UNLOCK, "permissions" to FolderIcons.KEY,

            "own." to StatIcons.NEWSPAPER, "subs" to StatIcons.NEWSPAPER, "nl." to StatIcons.NEWSPAPER, "nl.folder" to StatIcons.FOLDER, "nl.reader" to StatIcons.BOOK,
            "t3s.sideButton" to StatIcons.PHONE_SMALL, "t3s.glassLook" to QuickIcons.SCREEN, "t3s.after" to RIGHT, "t3s.recordOnOpen" to StatIcons.MIC, "t3s.screenOnOpen" to QuickIcons.SCREEN, "t3s.privateApps" to StatIcons.LOCK, "t3s.iconsOpen" to SettingsIcons.APPS, "t3s.iconNames" to ListIcons.TAG,
            "t3s.pills" to SettingsIcons.APPS, "t3s.pillStyle" to FolderIcons.SLIDERS, "t3s.pill." to SettingsIcons.APPS, "t3s.pill.screen" to QuickIcons.SCREEN, "t3s.pill.file" to T3PageIcons.PAPERCLIP,
            "t3s.pill.photo" to T3PageIcons.CAMERA, "t3s.pill.image" to T3PageIcons.IMAGE, "t3s.pill.screenshots" to T3PageIcons.SCREENSHOT, "t3s.pill.copy" to T3PageIcons.COPY,
            "t3s.lockdown" to StatIcons.LOCK, "t3s.key" to StatIcons.PHONE_SMALL, "t3s.sendInBackground" to StatIcons.MIC,
            "t3.status" to T3Icons.CHIP, "t3.account" to ListIcons.PERSON, "t3.sound." to StatIcons.MUSIC, "t3.summaryCards" to SettingsIcons.CARDS, "t3.sharedInbox" to T3Icons.INBOX,
            "t3.order" to StatIcons.FOLDER, "t3.assistant" to StatIcons.MOOD, "t3.assistant.look" to StatIcons.MOOD, "t3.lists." to FolderIcons.LIST,
            "t3.menuOrder" to StatIcons.LOOP, "t3.push" to BELL, "t3.settings" to StatIcons.GEAR, "t3.set." to FolderIcons.SLIDERS, "t3." to ProjectArt.T3,
            "t3.inbox.signIn" to ListIcons.PERSON, "t3.inbox.status" to T3Icons.CHIP, "t3.inbox.rule." to BELL,
            "t3.inbox.rule.quiz.phone" to T3Icons.QUESTION, "t3.inbox.rule.quiz.desktop" to T3Icons.QUESTION, "t3.inbox.rule.approval." to StatIcons.CHECK,
            "t3.inbox.rule.waiting." to CLOCK, "t3.inbox.rule.stopped." to StatIcons.CROSS, "t3.inbox.rule.done." to StatIcons.CHECK,
            "t3.inbox.idle" to CLOCK, "t3.inbox.escalate" to BELL, "t3.inbox.quiet" to StatIcons.SLEEP, "t3.inbox.quiet." to CLOCK, "t3.inbox.snooze" to StatIcons.SLEEP,
            "t3.inbox.digest" to FolderIcons.LIST, "t3.inbox.summarySize" to SIZE, "t3.inbox.summaryStyle" to StatIcons.CHAT, "t3.inbox.summaryModel" to T3Icons.CHIP,
            "t3.inbox.quiz." to T3Icons.QUESTION, "t3.inbox.quiz.shuffle" to StatIcons.LOOP, "t3.inbox.quiz.mockups" to IMAGE, "t3.inbox.quiz.questionPictures" to IMAGE,
            "t3.inbox.quiz.mockupEagerness" to IMAGE, "t3.inbox.quiz.defaultMockupCount" to IMAGE, "t3.inbox.quiz.notes" to SettingsIcons.NOTES, "t3.inbox.quiz.optionStyle" to FolderIcons.LIST,
            "t3.inbox.wd" to EYE, "t3.inbox.wd." to EYE, "t3.inbox.wd.quiet" to StatIcons.SLEEP, "t3.inbox.wd.quiet." to CLOCK, "t3.inbox.wd.digest" to FolderIcons.LIST, "t3.inbox.wd.digest." to CLOCK,
            "t3.inbox.desktop" to StatIcons.LAPTOP, "t3.inbox.click" to SettingsIcons.GESTURES, "t3.inbox.raycast" to StatIcons.BOLT, "t3.inbox.machine." to StatIcons.LAPTOP,
            "t3.inbox.project." to StatIcons.FOLDER, "t3.inbox.icon." to IMAGE,
            "t3p." to FolderIcons.SLIDERS, "t3p.journalWords" to SettingsIcons.NOTES,
            "postsPerSubreddit" to FolderIcons.LIST, "sort" to FolderIcons.LIST, "timeframe" to CLOCK, "randomizeSubredditOrder" to StatIcons.LOOP, "includeInternalLinks" to FolderIcons.GLOBE,
            "includeVideoContent" to FolderIcons.PLAY, "skipImageAndGalleryPosts" to IMAGE, "allowImagePostsIfCantFindOtherPosts" to IMAGE, "skipUnfetchableArticles" to StatIcons.CROSS,
            "sourceMode" to StatIcons.NEWSPAPER, "commentsPerPost" to StatIcons.CHAT, "commentStyle" to StatIcons.CHAT, "maxCommentDepth" to FolderIcons.LIST, "minCommentLength" to SIZE,
            "skipAutoModerator" to StatIcons.CROSS, "showNestedCommentGuideLines" to FolderIcons.LIST, "downloadImages" to IMAGE, "imageOptimizationPreset" to IMAGE, "galleryFirstImageOnly" to IMAGE,
            "articleImages" to IMAGE, "title" to LETTER, "generateDatedCover" to FolderIcons.CALENDAR, "hierarchicalTOC" to StatIcons.BOOK, "simplifiedTOC" to StatIcons.BOOK,
            "massage.account" to ListIcons.PERSON, "massage.repeat" to StatIcons.LOOP, "massage.sort" to FolderIcons.LIST, "massage.discount" to ListIcons.TAG,
            "tama.theme" to HALF, "tama.vibrate" to TamaToolIcons.DISPLAY_VIBRATE, "tama.detailed" to TamaToolIcons.DISPLAY_DETAILED, "tama.mini" to TamaToolIcons.DISPLAY_FLOATING,
        )
    }

    fun of(key: String): String? = known[key] ?: known.entries.filter { (k, _) -> (k.endsWith('.') || k.endsWith(':')) && key.startsWith(k) }.maxByOrNull { it.key.length }?.value
}
