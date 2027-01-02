package app.olauncher.helper

import app.olauncher.helper.Defensive.Fix
import app.olauncher.helper.Defensive.Habit
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class DefensiveTest {

    private val hour = Defensive.HOUR
    private val today = LocalDate.of(2026, 12, 20)
    private val now = 1_000_000_000_000L
    private val all = Habit.values().toSet()
    private val any: (String) -> Boolean = { true }

    private fun option(label: String, fix: JSONObject) = JSONObject().put("label", label).put("fix", fix)
    private fun lock(days: Int, vararg pkgs: String) = JSONObject().put("kind", "lock").put("pkgs", JSONArray(pkgs.toList())).put("days", days)
    private fun window(kind: String, start: String, end: String, days: Int = 7) =
        JSONObject().put("kind", kind).put("start", start).put("end", end).put("days", days)

    private fun suggestion(vararg options: JSONObject, habit: String = "app") = JSONObject()
        .put("id", "s-1").put("at", now).put("habit", habit)
        .put("title", "You've been on Reddit a lot this week")
        .put("body", "About 3 hours a day. Block it for a few days?")
        .put("options", JSONArray(options.toList()))

    @Test fun parsesAPlainSuggestion() {
        val s = Defensive.parse(suggestion(option("1 day", lock(1, "r")), option("2 days", lock(2, "r"))), now, any)!!
        assertEquals("s-1", s.id)
        assertEquals(Habit.APP, s.habit)
        assertEquals(listOf("1 day", "2 days"), s.options.map { it.label })
        assertEquals(Fix.Lock(listOf("r"), 2), s.options[1].fix)
        assertEquals(now + Defensive.DAY, s.expires)
    }

    @Test fun expiredOrTooLongLived() {
        val json = suggestion(option("1 day", lock(1, "r"))).put("expires", now + 10 * Defensive.DAY)
        assertEquals(now + Defensive.MAX_LIFE, Defensive.parse(json, now, any)!!.expires)
        assertNull(Defensive.parse(json, now + Defensive.MAX_LIFE, any))
    }

    @Test fun dropsBadOptions() {
        val s = Defensive.parse(suggestion(
            option("forever", lock(60, "r")),
            option("nope", lock(1, "blocked")),
            option("T3", lock(1, "com.t3tools.t3code")),
            option("odd", JSONObject().put("kind", "wipe")),
            option("a very long label indeed", lock(1, "r")),
            option("1 day", lock(1, "r")),
        ), now) { it != "blocked" }!!
        assertEquals(listOf("1 day"), s.options.map { it.label })
    }

    @Test fun noGoodOptionsMeansNothing() {
        assertNull(Defensive.parse(suggestion(option("x", lock(1, "blocked"))), now) { false })
        assertNull(Defensive.parse(suggestion(option("1 day", lock(1, "r")), habit = "other"), now, any))
        assertNull(Defensive.parse(suggestion(option("1 day", lock(1, "r"))).put("title", ""), now, any))
    }

    @Test fun atMostThreeDistinctOptions() {
        val s = Defensive.parse(suggestion(option("1 day", lock(1, "r")), option("Also 1", lock(1, "r")),
            option("2 days", lock(2, "r")), option("3 days", lock(3, "r")), option("4 days", lock(4, "r"))), now, any)!!
        assertEquals(listOf("1 day", "2 days", "3 days"), s.options.map { it.label })
    }

    @Test fun lockdownLengthsAreBounded() {
        fun ld(min: Int) = JSONObject().put("kind", "lockdown").put("minutes", min)
        val s = Defensive.parse(suggestion(option("10m", ld(10)), option("2 hours", ld(120)), option("4 hours", ld(240)), option("5 hours", ld(300)), habit = "screen"), now, any)!!
        assertEquals(listOf(Fix.Lockdown(2 * hour), Fix.Lockdown(4 * hour)), s.options.map { it.fix })
    }

    @Test fun overnightIsTenToNine() {
        fun on(days: Int) = JSONObject().put("kind", "overnight").put("days", days)
        val s = Defensive.parse(suggestion(option("3 days", on(3)), option("1 week", on(7)), option("too long", on(30)), habit = "late"), now, any)!!
        assertEquals(listOf(Fix.Nightly(LocalTime.of(22, 0), LocalTime.of(9, 0), 3), Fix.Nightly(LocalTime.of(22, 0), LocalTime.of(9, 0), 7)), s.options.map { it.fix })
        assertEquals(Habit.MORNING, Defensive.parse(suggestion(option("1 week", on(7)), habit = "morning"), now, any)!!.habit)
    }

    @Test fun fixMustFitTheHabit() {
        val overnight = JSONObject().put("kind", "overnight").put("days", 7)
        assertNull(Defensive.parse(suggestion(option("1 week", overnight), habit = "app"), now, any))
        assertNull(Defensive.parse(suggestion(option("1 day", lock(1, "r")), habit = "late"), now, any))
        assertNull(Defensive.parse(suggestion(option("1 hour", JSONObject().put("kind", "lockdown").put("minutes", 60)), habit = "app"), now, any))
        assertTrue(Defensive.parse(suggestion(option("2 days", lock(2, "r")), habit = "spend"), now, any) != null)
    }

    @Test fun locksAreAtMostAWeek() {
        val s = Defensive.parse(suggestion(option("7 days", lock(7, "r")), option("8 days", lock(8, "r"))), now, any)!!
        assertEquals(listOf("7 days"), s.options.map { it.label })
    }

    @Test fun digestKeepsOnlyHabitsSwitchedOn() {
        val signals = Defensive.Signals(today,
            totals = mapOf(today to 7 * hour),
            apps = mapOf(today to mapOf("Reddit" to 3 * hour, "Clock" to 60_000L)),
            lockable = mapOf("Reddit" to listOf("com.reddit.frontpage")),
            nights = mapOf(today to Defensive.Night(LocalDateTime.of(2026, 12, 19, 23, 40), LocalDateTime.of(2026, 12, 20, 6, 50), 50 * 60_000L, 35 * 60_000L)),
            spend = mapOf(today to 6000L), weekLimitCents = 20000L, shopApps = mapOf("com.ubercab.eats" to "Uber Eats"))
        val d = Defensive.digest(signals, setOf(Habit.APP, Habit.MORNING), "Australia/Sydney", now)
        val day = d.getJSONObject("days").getJSONObject(today.toString())
        assertEquals(180L, day.getJSONObject("apps").getLong("Reddit"))
        assertFalse(day.getJSONObject("apps").has("Clock"))
        assertEquals(35L, day.getLong("morning"))
        assertEquals("06:50", day.getString("wake"))
        assertFalse(day.has("screen"))
        assertFalse(day.has("late"))
        assertFalse(day.has("bed"))
        assertFalse(day.has("spend"))
        assertEquals(0, d.getJSONArray("shopApps").length())
        assertEquals(0L, d.getLong("weekLimitCents"))
        assertEquals("com.reddit.frontpage", d.getJSONObject("lockable").getJSONArray("Reddit").getString(0))
    }

    @Test fun digestTakesAnAppKnownOnlyByItsPackage() {
        val day = LocalDate.of(2026, 12, 29)
        val signals = Defensive.Signals(day, emptyMap(), mapOf(day to mapOf("com.stremio.one" to 2 * 3_600_000L)),
            mapOf("com.stremio.one" to listOf("com.stremio.one")), emptyMap(), emptyMap(), 0L, emptyMap())
        val d = Defensive.digest(signals, setOf(Habit.APP), "UTC", 0L)
        assertEquals(120, d.getJSONObject("days").getJSONObject("2026-12-29").getJSONObject("apps").getInt("com%2Estremio%2Eone"))
        assertEquals("com.stremio.one", d.getJSONObject("lockable").getJSONArray("com%2Estremio%2Eone").getString(0))
    }

    @Test fun digestDropsOldDays() {
        val signals = Defensive.Signals(today, totals = mapOf(today to hour, today.minusDays(20) to hour))
        val days = Defensive.digest(signals, all, "UTC", now).getJSONObject("days")
        assertEquals(setOf(today.toString()), days.keys().asSequence().toSet())
    }

    @Test fun lockableNeedsHalfAnHourOnADay() {
        val apps = mapOf(today to mapOf("A" to 31 * 60_000L, "B" to 10 * 60_000L), today.minusDays(1) to mapOf("B" to 20 * 60_000L))
        assertEquals(setOf("A"), Defensive.lockableNames(apps))
    }

    @Test fun answersAreRemembered() {
        val s = Defensive.parse(suggestion(option("1 day", lock(1, "r"))), now, any)!!
        assertEquals("1 day", Defensive.answer(s, 0, now).getString("label"))
        assertEquals("Not now", Defensive.answer(s, -1, now).getString("label"))
        val many = (1..40).fold(emptyList<String>()) { acc, i -> Defensive.remember(acc, "s-$i") }
        assertEquals(Defensive.MAX_ANSWERED, many.size)
        assertEquals("s-40", many.last())
        assertEquals(listOf("a", "b"), Defensive.remember(listOf("b", "a"), "b"))
    }

    @Test fun nightlyWindowsStartTonight() {
        val at = LocalDateTime.of(2026, 12, 20, 21, 0)
        val w = Defensive.windows(Fix.Nightly(LocalTime.of(23, 30), LocalTime.of(7, 0), 3), at)
        assertEquals(3, w.size)
        assertEquals(LocalDateTime.of(2026, 12, 20, 23, 30), w.first().start)
        assertEquals(LocalDateTime.of(2026, 12, 23, 7, 0), w.last().end)
    }

    @Test fun nightlyAfterMidnightKeepsTonight() {
        val at = LocalDateTime.of(2026, 12, 21, 1, 0)
        val w = Defensive.windows(Fix.Nightly(LocalTime.of(23, 30), LocalTime.of(7, 0), 2), at)
        assertEquals(LocalDateTime.of(2026, 12, 20, 23, 30), w.first().start)
    }

    @Test fun overnightAcceptedAtEightStartsTonight() {
        val at = LocalDateTime.of(2026, 12, 20, 20, 0)
        val w = Defensive.windows(Fix.Nightly(Defensive.NIGHT_START, Defensive.NIGHT_END, 3), at)
        assertEquals(3, w.size)
        assertEquals(LocalDateTime.of(2026, 12, 20, 22, 0), w.first().start)
        assertEquals(LocalDateTime.of(2026, 12, 23, 9, 0), w.last().end)
    }

    @Test fun habitsRoundTrip() {
        assertEquals(setOf(Habit.LATE, Habit.APP), Defensive.decodeHabits(Defensive.encodeHabits(setOf(Habit.LATE, Habit.APP))))
    }

    @Test fun neverLocksT3() {
        assertTrue(Defensive.neverLocked("com.t3tools.t3code"))
        assertFalse(Defensive.neverLocked("com.google.android.youtube"))
    }

    private fun lockdown(minutes: Int) = JSONObject().put("kind", "lockdown").put("minutes", minutes)

    private fun screen() = Defensive.parse(suggestion(option("1h", lockdown(60)), option("2h", lockdown(120)), habit = "screen"), now, any)!!

    @Test
    fun optionsHaveStableIds() {
        val s = Defensive.parse(suggestion(option("Bad", lockdown(5)), option("2h", lockdown(120)), habit = "screen"), now, any)!!
        assertEquals(listOf("2"), s.options.map { it.id })
        val given = Defensive.parse(suggestion(option("2h", lockdown(120)).put("id", "b"), habit = "screen"), now, any)!!
        assertEquals("b", given.options.single().id)
    }

    @Test
    fun chatOnlyIsReadFromIn() {
        assertFalse(screen().chatOnly)
        val json = suggestion(option("1h", lockdown(60)), habit = "screen")
        assertTrue(Defensive.parse(json.put("in", "chat"), now, any)!!.chatOnly)
        assertFalse(Defensive.parse(json.put("in", "home"), now, any)!!.chatOnly)
    }

    @Test
    fun anotherFixFollowsTheOptionsRules() {
        val s = screen()
        assertEquals(Fix.Lockdown(90 * 60_000L), Defensive.otherFix(s, lockdown(90), any, emptySet()).fix)
        assertNull(Defensive.otherFix(s, lockdown(10), any, emptySet()).fix)
        assertNull(Defensive.otherFix(s, lockdown(300), any, emptySet()).fix)
        assertNull(Defensive.otherFix(s, lockdown(90).put("minutes", "90"), any, emptySet()).fix)
        assertNull(Defensive.otherFix(s, lock(2, "a.b"), any, emptySet()).fix)
        val app = Defensive.parse(suggestion(option("1 day", lock(1, "a.b"))), now, any)!!
        assertEquals(Fix.Lock(listOf("c.d"), 3), Defensive.otherFix(app, lock(3, "c.d"), any, emptySet()).fix)
        assertNull(Defensive.otherFix(app, lock(3, "c.d"), { it != "c.d" }, emptySet()).fix)
        assertNull(Defensive.otherFix(app, lock(3, "com.t3tools.t3code"), any, emptySet()).fix)
        val spend = Defensive.parse(suggestion(option("1 day", lock(1, "a.b")), habit = "spend"), now, any)!!
        assertNull(Defensive.otherFix(spend, lock(2, "c.d"), any, setOf("a.b")).fix)
        assertEquals(Fix.Lock(listOf("a.b"), 2), Defensive.otherFix(spend, lock(2, "a.b"), any, setOf("a.b")).fix)
    }

    @Test
    fun onlyTighteningCounts() {
        val at = today.atTime(12, 0)
        val epoch: (LocalDateTime) -> Long = { it.toEpochSecond(java.time.ZoneOffset.UTC) * 1000 }
        fun tighter(fix: Fix, lockdownUntil: Long? = null, locked: Long = 0L, nightly: List<Lockdown.Window> = emptyList()) =
            Defensive.tightens(fix, at, now, lockdownUntil, { locked }, nightly, epoch)
        assertTrue(tighter(Fix.Lockdown(hour)))
        assertFalse(tighter(Fix.Lockdown(hour), lockdownUntil = now + 2 * hour))
        assertFalse(tighter(Fix.Lockdown(hour), lockdownUntil = Long.MAX_VALUE))
        assertTrue(tighter(Fix.Lockdown(3 * hour), lockdownUntil = now + 2 * hour))
        assertTrue(tighter(Fix.Lock(listOf("a"), 2), locked = now + Defensive.DAY))
        assertFalse(tighter(Fix.Lock(listOf("a"), 1), locked = now + 2 * Defensive.DAY))
        val three = Fix.Nightly(Defensive.NIGHT_START, Defensive.NIGHT_END, 3)
        val kept = Defensive.windows(three, at)
        assertFalse(tighter(three, nightly = kept))
        assertTrue(tighter(three.copy(nights = 4), nightly = kept))
    }

    @Test
    fun answersSayWhereAndWhat() {
        val s = screen()
        assertEquals("card", Defensive.answer(s, 0, now).getString("where"))
        assertEquals("Not now", Defensive.answer(s, Defensive.NOT_NOW, now, Defensive.CHAT).getString("label"))
        assertEquals("Tomorrow", Defensive.answer(s, Defensive.TOMORROW, now, Defensive.CHAT).getString("label"))
        assertEquals("90m", Defensive.answer(s, Defensive.OTHER, now, Defensive.CHAT, Fix.Lockdown(90 * 60_000L)).getString("label"))
    }
}
