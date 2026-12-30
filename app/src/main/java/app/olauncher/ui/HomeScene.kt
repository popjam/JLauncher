package app.olauncher.ui

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import app.olauncher.R
import app.olauncher.data.Constants
import app.olauncher.data.Prefs
import app.olauncher.helper.Sky
import app.olauncher.scene.Box
import app.olauncher.scene.FigureDress
import app.olauncher.scene.SceneCalendar
import app.olauncher.scene.SceneCast
import app.olauncher.scene.SceneData
import app.olauncher.scene.SceneDigits
import app.olauncher.scene.SceneFigure
import app.olauncher.scene.SceneGround
import app.olauncher.scene.SceneHits
import app.olauncher.scene.SceneJob
import app.olauncher.scene.SceneLight
import app.olauncher.scene.SceneLook
import app.olauncher.scene.ScenePaint
import app.olauncher.scene.SceneProps
import app.olauncher.scene.SceneRules
import app.olauncher.scene.SceneSteps
import app.olauncher.scene.SceneStore
import app.olauncher.scene.SceneTarget
import app.olauncher.scene.SceneVisits
import app.olauncher.scene.VisitKind
import app.olauncher.t3.Portrait
import app.olauncher.t3.AlmanacStore
import app.olauncher.t3.T3AssistantStore
import app.olauncher.t3.T3ServerSettingsRules
import app.olauncher.t3.T3Settings
import app.olauncher.t3.T3Hints
import app.olauncher.t3.T3Kind
import app.olauncher.t3.T3Moods
import app.olauncher.t3.T3Sync
import app.olauncher.ui.t3ui.AvatarMotion
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Date
import java.util.Locale
import kotlin.math.hypot
import kotlin.random.Random

class HomeScene(private val context: Context, private val host: Host) {

    interface Host {
        fun battery(): Int
        fun skyNow(): Sky?
        fun sun(): Pair<LocalTime, LocalTime>?
        fun moneyShare(): Float?
        fun screenMillis(): Long?
        fun locked(): Boolean
        fun sceneTapped(target: SceneTarget)
        fun sceneHeld(target: SceneTarget)
        fun faceHeld(): Boolean
        fun emptyTouch(view: View): View.OnTouchListener
        fun partTouch(view: View, tapped: () -> Unit): View.OnTouchListener
        fun spoken(target: SceneTarget): String
        fun bubbleOpen(): Boolean
        fun others(): List<String>
        fun body(who: String): IntArray?
    }

    private val prefs = Prefs(context)
    val view = SceneView(context, ::spokenParts) { target, held -> if (held) hold(target) else act(target) }

    private var data: SceneData? = null
    private var look = SceneLook()
    private var painted: Pair<SceneData, SceneLook>? = null
    private var base: IntArray? = null
    private var painting: Pair<SceneData, SceneLook>? = null
    private var time: String? = null
    private var date: String? = null
    private var written: List<Any?>? = null

    private var portrait: Portrait? = null
    private var dress = FigureDress()
    private var drawnFigure: List<Any?>? = null
    private var x = -1
    private var left = false
    private var bob = 0
    private var frame = -1
    private var party = false

    private class Extra(val job: SceneJob, val sprite: SceneSprite, var x: Int, val w: Int, val h: Int, val tall: Int)

    private var extras: List<Extra> = emptyList()
    private var cast: List<Any?>? = null
    private val spots = HashMap<String, Int>()
    private var visit: SceneVisits.Visit? = null
    private var visitX = 0
    private var visitDrawn: Any? = null
    private var seed = Random.nextInt(1000)

    private var moves = T3Moods.MOVES_OFF
    private var everyMs = 20_000L
    private var inSaver = true
    private var touchedAt = 0L

    var running = false
        set(value) {
            if (field == value) return
            field = value
            if (value) arrive() else {
                stopAll()
                left = false
            }
        }

    init {
        view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        view.setOnTouchListener(Touch())
        view.onFocus = { wake() }
    }

    private val stored: () -> Unit = { onStored() }
    var onStored: () -> Unit = {}

    fun listen(on: Boolean) = if (on) SceneStore.addListener(stored) else SceneStore.removeListener(stored)

    fun ready(): Boolean {
        val avatar = AvatarNow.avatar(context) ?: return false
        data = SceneStore.room(context, avatar)
        return data != null || SceneStore.pending(context)
    }

    private fun arrive() {
        seed = Random.nextInt(1000)
        spots.clear()
        cast = null
        x = -1
        arriving = moves == T3Moods.MOVES_HOME
        plan(START_MS)
    }

    fun arrived() {
        if (moves != T3Moods.MOVES_HOME || !running) return
        arriving = true
        plan(START_MS)
    }

    fun refresh() {
        val scene = data ?: return
        val now = System.currentTimeMillis()
        val clock = LocalTime.now()
        val chat = T3AssistantStore.chat(context)
        val name = AvatarNow.name(context).orEmpty()
        val shown = AvatarNow.onHome(context)
        val phone = AvatarNow.phone(context)
        val battery = phone.battery
        val bedtime = shown?.mood == AvatarNow.BEDTIME
        val awake = SceneRules.wake(SceneStore.wokeAt, touchedAt, now, prefs.sceneSleepMinutes)
        val asleep = bedtime && !awake
        val sky = if (prefs.sceneWeather) host.skyNow() else null
        val locked = prefs.sceneLock && host.locked()
        val low = prefs.scenePhone && battery != null && battery <= SceneRules.LOW_BATTERY && !phone.charging
        val today = LocalDate.now()
        val special = SceneRules.special(today, T3ServerSettingsRules.valueOf(T3Settings.shown(context), BIRTHDAY) as? String)
        if (prefs.sceneAppointment) SceneCalendar.look(context, now) { onStored() }
        look = SceneLook(
            light = if (!prefs.sceneLight) SceneLight.DAY else host.sun().let { SceneRules.light(clock, it?.first, it?.second) },
            sky = sky,
            money = if (prefs.sceneMoney) host.moneyShare() else null,
            screen = if (prefs.sceneScreen) host.screenMillis()?.let { step(it) } else null,
            locked = locked,
            asleep = asleep,
            working = shown?.mood in WORKING && !asleep,
            music = prefs.scenePhone && phone.music,
            alarm = prefs.sceneAlarm && SceneRules.alarmShows(context.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime, now, clock.hour),
            bulbs = if (prefs.scenePhone && phone.charging && battery != null) SceneRules.bulbs(battery, scene.bulbs.size) else null,
            candle = low,
            special = special,
            boxes = name.isNotEmpty() && AlmanacStore.back(context) == null && now - SceneStore.firstSeen(context, name, now) in 0 until SceneRules.BOXES_MS,
            suitcase = prefs.sceneAppointment && SceneRules.suitcase(SceneCalendar.starts, now, prefs.sceneAppointmentMinutes),
            next = AlarmPages.homeLine(context)?.second?.uppercase(Locale.ENGLISH)?.takeIf { Constants.DateTime.isDateVisible(prefs.dateTimeVisibility) },
        )
        val showsTime = Constants.DateTime.isTimeVisible(prefs.dateTimeVisibility)
        val showsDate = Constants.DateTime.isDateVisible(prefs.dateTimeVisibility)
        val day = Date(now)
        time = if (showsTime) SimpleDateFormat(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm", Locale.getDefault()).format(day) else null
        date = if (showsDate) SceneDigits.date(SimpleDateFormat("EEE", Locale.ENGLISH).format(day), today.dayOfMonth, SimpleDateFormat("MMM", Locale.ENGLISH).format(day),
            host.battery().takeIf { it > 0 }) else null
        paint(scene)

        portrait = if (bedtime && awake) AvatarNow.awake(context) ?: shown else shown
        val jobs = if (prefs.sceneCreatures) SceneCast.shown(SceneStore.jobs(context), SceneStore.gone(context), today, ZoneId.systemDefault()) else emptyList()
        if (running && !asleep && SceneStore.celebrates(context, jobs.filter { it.state == SceneJob.DONE }, now)) celebrate()
        dress = FigureDress.of(sky, scene.inside, special, if (prefs.sceneSigns && !host.bubbleOpen()) sign() else null)
        cast(scene, jobs)
        if (x < 0) x = if (look.working) scene.workAt else SceneSteps.spot(scene.from, scene.to, busy() + SceneHits.door(scene), { Random.nextInt(it) })
        else if (look.working && !walking && step == null) x = scene.workAt
        visitors(scene, now, today, clock.hour, asleep || locked || low)
        figure()
        setMoves(chat?.avatarMoves ?: T3Moods.MOVES_OFF, chat?.avatarEverySeconds ?: 20, chat?.avatarBatterySaver ?: true)
        wake()
        view.removeCallbacks(sleepAgain)
        if (running && bedtime && awake) view.postDelayed(sleepAgain, maxOf(SceneStore.wokeAt, touchedAt) + prefs.sceneSleepMinutes * 60_000L - now + 500)
    }

    private val sleepAgain = Runnable { onStored() }

    private fun step(ms: Long) = SCREEN_HOURS.count { ms >= it * 3_600_000L }

    private fun sign(): SceneProps.Sign? {
        val letters = T3AssistantStore.unread(context) - T3AssistantStore.requests(context).size
        return when {
            asks(context) -> SceneProps.Sign.ASKS
            letters > 0 -> SceneProps.Sign.LETTER
            T3Sync.cached(context).any { it.kind == T3Kind.STOPPED } -> SceneProps.Sign.FAILED
            else -> null
        }
    }

    private fun paint(scene: SceneData) {
        val wanted = scene to look
        val kept = base
        if (kept != null && painted?.first === scene && painted?.second == look) return write(kept, wanted)
        if (painting?.first === scene && painting?.second == look) return
        painting = wanted
        SceneStore.worker.execute {
            val made = ScenePaint(scene, wanted.second).base()
            view.post {
                if (painting !== wanted) return@post
                painting = null
                painted = wanted
                base = made
                write(made, wanted)
            }
        }
        if (kept != null && painted?.first === scene) write(kept, painted!!)
    }

    private fun write(cells: IntArray, of: Pair<SceneData, SceneLook>) {
        val now = listOf(cells, time, date)
        if (now == written) return
        written = now
        ScenePaint.windows(cells, of.first, of.second, time, date)
        view.picture(cells)
        view.spoken()
    }

    private fun figure() {
        val p = portrait
        val hidden = look.asleep || p == null
        if ((view.me.visibility == View.VISIBLE) == hidden) view.me.visibility = if (hidden) View.GONE else View.VISIBLE
        if (hidden || p == null) return
        val drawing = if (party) AvatarNow.avatar(context)?.moods?.get(LANDED)?.let { Portrait(it, null, LANDED, null) } ?: p else p
        val now = listOf(drawing.drawing, drawing.sign, frame, dress, left)
        if (now != drawnFigure) {
            drawnFigure = now
            view.figure(view.me, body(drawing), dress, left)
        }
        view.put(view.me, x - SceneFigure.WIDTH / 2, SceneData.GROUND - SceneFigure.HEIGHT - bob)
    }

    private fun body(p: Portrait): IntArray = p.moves.getOrNull(frame)?.let { p.drawing.pixels(it.rows) } ?: p.pixels

    private fun busy(): List<IntRange> = extras.map { it.x..it.x + it.w }

    private fun cast(scene: SceneData, jobs: List<SceneJob>) {
        val now = listOf(scene, jobs, look.suitcase, look.boxes, seed)
        if (now == cast) return extras.forEach { view.put(it.sprite, it.x, SceneData.GROUND + 1 - it.tall) }
        cast = now
        val taken = ArrayList<IntRange>()
        if (look.boxes) SceneGround.free(scene, SceneProps.BOXES.w, SceneProps.BOXES.h, emptyList())?.let { taken += it..it + SceneProps.BOXES.w }
        ScenePaint.suitcaseAt(scene, look)?.let { taken += it..it + SceneProps.SUITCASE.w }
        val pics = jobs.map { job ->
            val left = Math.floorMod(job.id.hashCode() + seed, 2) == 0
            val own = when (job.state) {
                SceneJob.DONE -> scene.gift
                SceneJob.WAITING -> scene.creatureNap
                SceneJob.FAILED -> scene.creatureSad
                else -> scene.creatureWork
            }
            val body = own.scaled(job.scale)
            if (job.state == SceneJob.DONE) body to body
            else SceneFigure.creature(own, job.scale, left, SceneCast.sign(job), job.state == SceneJob.WAITING) to body
        }
        val places = SceneGround.spots(scene, pics.map { (pic, _) -> pic.w to pic.h }, taken, seed)
        extras = view.sprites(jobs.size).mapIndexed { i, sprite ->
            val (pic, body) = pics[i]
            sprite.show(pic)
            val at = spots.getOrPut(jobs[i].id + jobs[i].state) { places[i] }
            view.put(sprite, at, SceneData.GROUND + 1 - pic.h)
            Extra(jobs[i], sprite, at, pic.w, body.h, pic.h)
        }
        view.spoken()
    }

    private fun visitors(scene: SceneData, now: Long, today: LocalDate, hour: Int, away: Boolean) {
        val next = if (!prefs.sceneVisits || away) null
            else SceneStore.visit(context, { host.others() }, prefs.sceneVisitDays, now, today.toEpochDay(), hour)
        val body = next?.let { host.body(it.who) }
        visit = next.takeIf { body != null }
        val shown = visit
        if (shown == null || body == null) {
            if (view.visitor.visibility != View.GONE) view.visitor.visibility = View.GONE
            visitDrawn = null
            return
        }
        val key = listOf(shown, seed, scene)
        if (visitDrawn != key) {
            visitDrawn = key
            val home = scene.awake.box
            visitX = when (shown.kind) {
                VisitKind.PEEK -> (home.x + home.w / 2).coerceIn(10, SceneData.WIDTH - 10)
                else -> {
                    val (mine, theirs) = SceneSteps.pair(x, scene, SceneHits.door(scene).firstOrNull())
                    x = mine
                    theirs
                }
            }
            val cells = SceneFigure.draw(body, FigureDress(present = shown.kind == VisitKind.PRESENT), left = if (shown.kind == VisitKind.PEEK) visitX > SceneData.WIDTH / 2 else visitX > x)
            if (shown.kind == VisitKind.PEEK) for (y in SceneFigure.HEIGHT - 9 until SceneFigure.HEIGHT) for (i in 0 until SceneFigure.WIDTH) cells[y * SceneFigure.WIDTH + i] = 0
            if (shown.kind == VisitKind.PRESENT) SceneProps.PRESENT.let { gift ->
                for (j in 0 until gift.h) for (i in 0 until gift.w) gift.at(i, j).let { if (it != 0) cells[(SceneFigure.HEIGHT - gift.h + j) * SceneFigure.WIDTH + i] = it }
            }
            view.visitor.show(cells, SceneFigure.WIDTH, SceneFigure.HEIGHT)
            view.visitor.visibility = View.VISIBLE
        }
        view.put(view.visitor, visitX - SceneFigure.WIDTH / 2, SceneData.GROUND - SceneFigure.HEIGHT)
    }

    private fun figureBox(): Box? {
        val p = portrait ?: return null
        if (look.asleep) return null
        val ink = SceneFigure.ink(p.pixels)
        val from = if (left) SceneFigure.BODY - ink.right else ink.x
        return Box(x - SceneFigure.BODY / 2 + from, SceneData.GROUND - ink.h, ink.w, ink.h)
    }

    private fun signBox(): Box? {
        val sign = dress.sign?.pic ?: return null
        val p = portrait ?: return null
        if (look.asleep) return null
        val top = SceneFigure.top(p.pixels, dress)
        return Box(x - sign.w / 2, SceneData.GROUND - SceneFigure.HEIGHT + (top - sign.h - 1).coerceAtLeast(0), sign.w, sign.h)
    }

    fun faceRect(): Rect? = (figureBox() ?: data?.let { Box(it.z.first - 6, it.z.second, 12, 10) })?.let { view.rect(it) }

    fun lockRect(): Rect? = data?.let { scene -> SceneHits.parts(scene, look.copy(asleep = false)).first { it.first == SceneTarget.Lock }.second }?.let { view.rect(it) }

    fun keep(): List<Rect> = listOfNotNull(view.rect(SceneData.CLOCK), view.rect(SceneData.DATE), look.next?.let { view.rect(SceneDigits.plate(it)) })

    private fun small(): List<Pair<SceneTarget, Box>> {
        val scene = data ?: return emptyList()
        return extras.map { SceneTarget.Job(it.job) to Box(it.x, SceneData.GROUND + 1 - it.tall, it.w, it.tall) } +
            listOfNotNull(ScenePaint.suitcaseAt(scene, look)?.let { SceneTarget.Suitcase to Box(it, SceneData.GROUND - SceneProps.SUITCASE.h, SceneProps.SUITCASE.w, SceneProps.SUITCASE.h) })
    }

    private fun figures(): List<Pair<SceneTarget, Box>> = listOfNotNull(signBox()?.let { SceneTarget.Sign to it }, figureBox()?.let { SceneTarget.Face to Box(it.x - 3, it.y - 3, it.w + 6, it.h + 6) },
        visit?.let { SceneTarget.Visitor(it.who) to Box(visitX - 12, SceneData.GROUND - 24, 24, 24) })

    private fun hit(px: Float, py: Float): SceneTarget {
        val scene = data ?: return SceneTarget.Empty
        val (a, b) = view.cellAt(px, py)
        return SceneHits.at(a, b, small(), figures(), scene, look)
    }

    private fun spokenParts(): List<Triple<SceneTarget, Box, String>> {
        val scene = data ?: return emptyList()
        return (SceneHits.parts(scene, look).asReversed() + figures().asReversed() + small()).map { (target, box) -> Triple(target, box, host.spoken(target)) }.filter { it.third.isNotEmpty() }
    }

    val asleep get() = look.asleep

    private fun act(target: SceneTarget) {
        val scene = data ?: return
        val bed = look.asleep && (target == SceneTarget.Bed || target == SceneTarget.Lock && SceneHits.sameDoor(scene))
        if (bed) {
            SceneStore.wokeAt = System.currentTimeMillis()
            wokeTapAt = SystemClock.uptimeMillis()
            x = SceneHits.beside(scene)
            return onStored()
        }
        if (target == SceneTarget.Lock && SystemClock.uptimeMillis() - wokeTapAt < WAKE_GUARD_MS) return
        if (target is SceneTarget.Job && target.job.state in setOf(SceneJob.DONE, SceneJob.FAILED)) SceneStore.away(context, target.job)
        host.sceneTapped(target)
    }

    private fun hold(target: SceneTarget) = host.sceneHeld(if (target == SceneTarget.Bed && data?.let { SceneHits.sameDoor(it) } == true) SceneTarget.Lock else target)

    private var wokeTapAt = 0L

    private var walking = false
    private var step: Runnable? = null
    private var arriving = false
    private var pressed = false

    private val still get() = !walking && step == null && frame < 0

    private fun setMoves(mode: String, everySeconds: Int, saver: Boolean) {
        inSaver = saver
        val ms = everySeconds.coerceAtLeast(1) * 1000L
        if (mode == moves && ms == everyMs) return
        if (moves != mode && mode == T3Moods.MOVES_HOME) arriving = true
        moves = mode
        everyMs = ms
        plan()
    }

    private fun allowed() = running && moves != T3Moods.MOVES_OFF && view.isAttachedToWindow && view.hasWindowFocus() && !look.asleep && !host.bubbleOpen() &&
        !(AvatarMotion.batterySaver(context) && !inSaver)

    private val next = Runnable {
        planned = false
        if (!still || !allowed()) return@Runnable
        if (AvatarMotion.touching) return@Runnable plan(RECHECK_MS)
        if (moves == T3Moods.MOVES_HOME) {
            if (!arriving) return@Runnable
            arriving = false
        }
        something()
    }

    private var planned = false

    private fun unplan() {
        view.removeCallbacks(next)
        planned = false
    }

    private fun wake() {
        if (!planned && still && allowed()) plan()
    }

    private fun plan(after: Long? = null) {
        unplan()
        if (!running || moves == T3Moods.MOVES_OFF || moves == T3Moods.MOVES_HOME && !arriving) return
        planned = true
        view.postDelayed(next, after ?: when (moves) {
            T3Moods.MOVES_ALWAYS -> PAUSE_MS
            T3Moods.MOVES_HOME -> START_MS
            else -> everyMs
        })
    }

    private fun something() {
        val scene = data ?: return
        val walkers = extras.filter { it.job.state == SceneJob.WORKING || it.job.state == SceneJob.NEEDS_YOU }
        val moods = portrait?.moves.orEmpty().isNotEmpty()
        val choice = Random.nextInt(100)
        when {
            walkers.isNotEmpty() && choice < 35 -> creatureWalks(walkers.random(), scene)
            moods && (choice < 65 || look.working) -> play(once = true)
            look.working || visit != null -> if (moods) play(once = true) else plan()
            else -> walkTo(SceneSteps.spot(scene.from, scene.to, busy() + SceneHits.door(scene), { Random.nextInt(it) }))
        }
    }

    private fun walkTo(target: Int) = stepping(SceneSteps.STEP_MS) {
        if (x == target) return@stepping false
        left = target < x
        x = SceneSteps.toward(x, target)
        bob = if (bob == 0) 1 else 0
        figure()
        true
    }

    private fun creatureWalks(extra: Extra, scene: SceneData) {
        val by = (12 + Random.nextInt(24)) * if (Random.nextBoolean()) 1 else -1
        val target = (extra.x + by).coerceIn(2, SceneData.WIDTH - extra.w - 2)
        val pic = SceneFigure.creature(scene.creatureWork, extra.job.scale, target < extra.x, SceneCast.sign(extra.job), false)
        extra.sprite.show(pic)
        var up = 0
        stepping(SceneSteps.STEP_MS) {
            if (extra !in extras || extra.x == target) return@stepping false
            extra.x = SceneSteps.toward(extra.x, target)
            spots[extra.job.id + extra.job.state] = extra.x
            up = 1 - up
            view.put(extra.sprite, extra.x, SceneData.GROUND + 1 - extra.tall - if (extra.x == target) 0 else up)
            true
        }
    }

    private fun stepping(ms: Long, beat: () -> Boolean) {
        step?.let { view.removeCallbacks(it) }
        val run = object : Runnable {
            override fun run() {
                if (step !== this) return
                if (beat()) view.postDelayed(this, ms) else {
                    step = null
                    bob = 0
                    figure()
                    view.spoken()
                    plan()
                }
            }
        }
        step = run
        view.post(run)
    }

    private fun play(once: Boolean) {
        val frames = portrait?.moves.orEmpty()
        if (frames.isEmpty()) return plan()
        view.removeCallbacks(beat)
        looping = !once
        frame = 0
        figure()
        view.postDelayed(beat, frames[0].ms)
    }

    private var looping = false
    private val beat: Runnable = Runnable { nextFrame() }

    private fun nextFrame() {
        val frames = portrait?.moves.orEmpty()
        frame++
        if (frame >= frames.size) frame = if (looping && pressed && frames.isNotEmpty()) 0 else -1
        figure()
        if (frame >= 0) view.postDelayed(beat, frames[frame].ms) else plan()
    }

    fun press(): Boolean {
        if (portrait?.moves.orEmpty().isEmpty() || look.asleep) return false
        pressed = true
        stopSteps()
        play(once = false)
        return true
    }

    fun release() {
        pressed = false
    }

    private val partyOver = Runnable {
        party = false
        figure()
    }

    private fun celebrate() {
        party = true
        view.removeCallbacks(partyOver)
        view.postDelayed(partyOver, PARTY_MS)
    }

    private fun stopSteps() {
        step?.let { view.removeCallbacks(it) }
        step = null
        walking = false
        bob = 0
    }

    private fun stopAll() {
        stopSteps()
        frame = -1
        pressed = false
        party = false
        unplan()
        listOf(beat, partyOver, sleepAgain).forEach { view.removeCallbacks(it) }
    }

    private fun walkBy(toLeft: Boolean) {
        unplan()
        view.removeCallbacks(beat)
        frame = -1
        walking = true
        stepping(SceneSteps.FAST_MS) {
            if (!walking) return@stepping false
            left = toLeft
            x = SceneSteps.wrapped(x + if (left) -SceneSteps.FAST else SceneSteps.FAST)
            bob = 1 - bob
            figure()
            true
        }
    }

    private fun settle() {
        walking = false
        val scene = data ?: return
        val target = x.coerceIn(scene.from, scene.to)
        if (target != x) walkTo(target)
    }

    private inner class Touch : View.OnTouchListener {

        private var target: SceneTarget = SceneTarget.Empty
        private var downX = 0f
        private var downY = 0f
        private var lifted = false
        private var faceMoved = false
        private val empty = host.emptyTouch(view)
        private val part = host.partTouch(view) { act(target) }

        private val lift = Runnable {
            val walk = target == SceneTarget.Empty && prefs.sceneWalk && !look.asleep && portrait != null
            if (target == SceneTarget.Empty && !walk) return@Runnable
            lifted = true
            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            val cancel = MotionEvent.obtain(downAt, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, downX, downY, 0)
            listener().onTouch(view, cancel)
            cancel.recycle()
            if (walk) {
                view.parent?.requestDisallowInterceptTouchEvent(true)
                walkBy(downX < view.left0 + x * view.cell)
            } else if (target == SceneTarget.Face) faceMoved = host.faceHeld()
        }

        private var downAt = 0L

        private fun listener() = if (target == SceneTarget.Empty) empty else part

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    touchedAt = System.currentTimeMillis()
                    downAt = event.downTime
                    downX = event.x
                    downY = event.y
                    lifted = false
                    faceMoved = false
                    target = hit(event.x, event.y)
                    v.postDelayed(lift, if (target == SceneTarget.Empty) WALK_MS else (ViewConfiguration.getLongPressTimeout() - 60L).coerceAtLeast(250L))
                }
                MotionEvent.ACTION_MOVE -> if (!lifted && hypot(event.x - downX, event.y - downY) > ViewConfiguration.get(context).scaledTouchSlop) v.removeCallbacks(lift)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(lift)
                    if (lifted) {
                        lifted = false
                        if (walking) settle()
                        release()
                        if (event.actionMasked == MotionEvent.ACTION_UP && target != SceneTarget.Empty && !faceMoved) hold(target)
                        return true
                    }
                }
            }
            if (lifted) return true
            listener().onTouch(v, event)
            return true
        }
    }

    companion object {
        fun asks(context: Context) = T3AssistantStore.requests(context).isNotEmpty() || T3Hints.top(T3Sync.cached(context), requestsOnly = true) != null

        const val LANDED = "landed"
        private const val BIRTHDAY = "assistant.birthday"
        private val WORKING = setOf("thinking", "replying", "working")
        private val SCREEN_HOURS = listOf(2, 4, 6, 8)
        private const val START_MS = 300L
        private const val PAUSE_MS = 500L
        private const val RECHECK_MS = 1000L
        private const val PARTY_MS = 4000L
        private const val WALK_MS = 260L
        private const val WAKE_GUARD_MS = 600L
    }
}
