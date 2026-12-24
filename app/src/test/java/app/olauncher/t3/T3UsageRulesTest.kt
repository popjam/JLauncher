package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class T3UsageRulesTest {

    private val now = T3UsageRules.time("2026-12-21T10:00:00Z")!!
    private val min = 60_000L
    private val hour = 60 * min
    private val day = 24 * hour

    private fun w(id: String, kind: String, used: Double, resetsIn: Long? = null, label: String = id, models: List<String> = emptyList()) =
        T3UsageWindow(id, kind, label, used, resetsIn?.let { now + it }, models)

    private fun p(id: String, vararg windows: T3UsageWindow, status: T3UsageStatus = T3UsageStatus.OK, credits: T3ResetCredits? = null) =
        T3UsageProvider(id, status, now - 4 * min, windows.toList(), credits)

    @Test fun parsesTheServerAnswer() {
        val body = """{"main":"codex","providers":[
            {"id":"claudeAgent","status":"ok","checkedAt":"2026-12-21T09:56:00.000Z",
             "windows":[{"id":"five_hour","kind":"session","label":"5-hour","usedPercent":62,"resetsAt":"2026-12-21T12:00:00.000Z"},
                        {"id":"opus","kind":"weekly","label":"Opus weekly","usedPercent":10,"modelIds":["claude-opus"]}],
             "resetCredits":{"availableCount":2,"nextCreditId":"g1","options":[{"creditId":"g1","label":"Weekly","description":"Restores the weekly limit.","availableCount":2}]}},
            {"id":"codex","status":"signedOut","checkedAt":null,"windows":[],"resetCredits":null}]}"""
        val data = T3UsageRules.parse(body)!!
        assertEquals("codex", data.main)
        assertEquals(listOf("claudeAgent", "codex", "antigravity"), data.providers.map { it.id })
        val claude = data.provider("claudeAgent")!!
        assertEquals(now - 4 * min, claude.checkedAt)
        assertEquals(now + 2 * hour, claude.windows[0].resetsAt)
        assertEquals(listOf("claude-opus"), claude.windows[1].modelIds)
        assertEquals(2, claude.credits!!.count)
        assertEquals(T3UsageStatus.SIGNED_OUT, data.provider("codex")!!.status)
        assertEquals(T3UsageStatus.UNSUPPORTED, data.provider("antigravity")!!.status)
        assertEquals(data, T3UsageRules.parse(T3UsageRules.toJson(data)))
        assertNull(T3UsageRules.parse("nonsense"))
    }

    @Test fun formatsLeftAndCountdown() {
        assertEquals(45, T3UsageRules.left(54.9))
        assertEquals(0, T3UsageRules.left(130.0))
        assertEquals(100, T3UsageRules.left(-5.0))
        assertEquals("45% 3d", T3UsageRules.value(w("a", "weekly", 55.0, 3 * day + 5 * hour), now))
        assertEquals("45% 5h", T3UsageRules.value(w("a", "session", 55.0, 5 * hour + 59 * min), now))
        assertEquals("45% 40m", T3UsageRules.value(w("a", "session", 55.0, 40 * min + 30_000), now))
        assertEquals("45% 0m", T3UsageRules.value(w("a", "session", 55.0, 30_000), now))
        assertEquals("45%", T3UsageRules.value(w("a", "session", 55.0), now))
        assertEquals("45%", T3UsageRules.value(w("a", "session", 55.0, -min), now))
        assertEquals("45%", T3UsageRules.percent(w("a", "weekly", 55.0, 3 * day)))
    }

    @Test fun keepsAccountWideLimitsForClaudeAndChatGpt() {
        val claude = p("claudeAgent", w("5h", "session", 10.0), w("wk", "weekly", 20.0), w("opus", "weekly", 90.0, models = listOf("opus")),
            w("month", "monthly", 99.0))
        assertEquals(listOf("5h", "wk"), T3UsageRules.shown(claude).map { it.id })
        val onlyModels = p("codex", w("m1", "session", 10.0, models = listOf("x")))
        assertEquals(listOf("m1"), T3UsageRules.shown(onlyModels).map { it.id })
    }

    @Test fun geminiKeepsEveryBucketWithShortLabels() {
        val gemini = p("antigravity",
            w("pro5", "session", 30.0, label = "Pro · 5h", models = listOf("pro")),
            w("flash5", "session", 10.0, label = "Flash and Flash Lite · 5h", models = listOf("flash")),
            w("wk", "weekly", 20.0, label = "All models weekly"))
        val limits = T3UsageRules.limits(gemini, "5-hour", "Weekly")
        assertEquals(listOf("Pro · 5h", "Flash and Flash…", "Weekly"), limits.map { it.label })
    }

    @Test fun lowestIsLeastLeftThenSoonestReset() {
        val a = w("a", "weekly", 60.0, 3 * day)
        val b = w("b", "session", 60.0, 2 * hour)
        val c = w("c", "session", 50.0, hour)
        assertEquals("b", T3UsageRules.lowest(listOf(a, b, c), now)!!.id)
        val emptyA = w("a", "session", 100.0, hour)
        val emptyB = w("b", "weekly", 100.0, 3 * day)
        assertEquals("b", T3UsageRules.lowest(listOf(emptyA, emptyB), now)!!.id)
        val sameA = w("a", "weekly", 50.0)
        val sameB = w("b", "session", 50.0)
        assertEquals("b", T3UsageRules.lowest(listOf(sameA, sameB), now)!!.id)
        assertNull(T3UsageRules.lowest(emptyList(), now))
    }

    @Test fun rowHintIsTheMainProvidersSessionLimit() {
        val data = T3UsageData("codex", listOf(
            p("claudeAgent", w("5h", "session", 99.0, hour)),
            p("codex", w("5h", "session", 20.0, 2 * hour), w("wk", "weekly", 90.0, 3 * day)),
        ))
        assertEquals("5h", T3UsageRules.rowHint(data, now)!!.id)
        val passed = data.copy(providers = listOf(p("codex", w("5h", "session", 20.0, -min), w("wk", "weekly", 90.0, 3 * day))))
        assertEquals("5h", T3UsageRules.rowHint(passed, now)!!.id)
        val weeklyOnly = data.copy(providers = listOf(p("codex", w("wk", "weekly", 90.0, 3 * day))))
        assertEquals("wk", T3UsageRules.rowHint(weeklyOnly, now)!!.id)
        assertNull(T3UsageRules.rowHint(null, now))
    }

    @Test fun ageIsRoundedDown() {
        assertEquals(T3AgeUnit.NOW to 0L, T3UsageRules.age(now - 30_000, now))
        assertEquals(T3AgeUnit.NOW to 0L, T3UsageRules.age(now + hour, now))
        assertEquals(T3AgeUnit.MINUTES to 4L, T3UsageRules.age(now - 4 * min - 59_000, now))
        assertEquals(T3AgeUnit.HOURS to 2L, T3UsageRules.age(now - 2 * hour - 59 * min, now))
        assertEquals(T3AgeUnit.DAYS to 3L, T3UsageRules.age(now - 3 * day, now))
    }

    @Test fun aColdAnswerNeverWipesKeptNumbers() {
        val kept = T3UsageData("claudeAgent", listOf(p("claudeAgent", w("5h", "session", 20.0, hour)), p("codex", w("5h", "session", 30.0))))
        val fresh = T3UsageData("claudeAgent", listOf(
            p("claudeAgent", status = T3UsageStatus.COLD),
            p("codex", status = T3UsageStatus.PROBE_FAILED),
            p("antigravity", w("g", "session", 5.0)),
        ))
        val merged = T3UsageRules.merge(kept, fresh)
        assertEquals(T3UsageStatus.OK, merged.provider("claudeAgent")!!.status)
        assertEquals(listOf("5h"), merged.provider("claudeAgent")!!.windows.map { it.id })
        assertEquals(T3UsageStatus.PROBE_FAILED, merged.provider("codex")!!.status)
        assertEquals(listOf("5h"), merged.provider("codex")!!.windows.map { it.id })
        assertEquals(listOf("g"), merged.provider("antigravity")!!.windows.map { it.id })
        val signedOut = T3UsageRules.merge(kept, fresh.copy(providers = listOf(p("claudeAgent", status = T3UsageStatus.SIGNED_OUT))))
        assertEquals(emptyList<T3UsageWindow>(), signedOut.provider("claudeAgent")!!.windows)
    }

    @Test fun aLightReadNeverPutsBackOlderNumbers() {
        val kept = T3UsageData("claudeAgent", listOf(p("claudeAgent", w("5h", "session", 40.0)).copy(checkedAt = now), p("codex", w("5h", "session", 30.0)).copy(checkedAt = now - hour)))
        val light = T3UsageData("codex", listOf(p("claudeAgent", w("5h", "session", 20.0)).copy(checkedAt = now - min), p("codex", w("5h", "session", 35.0)).copy(checkedAt = now)))
        val after = T3UsageRules.mergeNewer(kept, light)
        assertEquals("codex", after.main)
        assertEquals(40.0, after.provider("claudeAgent")!!.windows[0].usedPercent, 0.0)
        assertEquals(35.0, after.provider("codex")!!.windows[0].usedPercent, 0.0)
        assertEquals(light, T3UsageRules.mergeNewer(null, light))
    }

    @Test fun aResetReplacesOneProvider() {
        val kept = T3UsageData("claudeAgent", listOf(p("claudeAgent", w("5h", "session", 90.0)), p("codex", w("5h", "session", 30.0))))
        val after = T3UsageRules.replace(kept, p("claudeAgent", w("5h", "session", 0.0)))!!
        assertEquals(0.0, after.provider("claudeAgent")!!.windows[0].usedPercent, 0.0)
        assertEquals(30.0, after.provider("codex")!!.windows[0].usedPercent, 0.0)
    }

    @Test fun bankedResetsAreOneRowForOneKind() {
        val one = p("claudeAgent", credits = T3ResetCredits(2, "g1", listOf(T3ResetOption("g1", "Weekly", "Restores the weekly limit.", 2))))
        assertEquals(listOf(T3ResetChoice("reset", "g1", null, "Restores the weekly limit.", 2)), T3UsageRules.resetChoices(one))
        val bare = p("codex", credits = T3ResetCredits(1, null, emptyList()))
        assertEquals(listOf(T3ResetChoice("reset", null, null, null, 1)), T3UsageRules.resetChoices(bare))
        val two = p("claudeAgent", credits = T3ResetCredits(3, "g1", listOf(
            T3ResetOption("g1", "Weekly", "Restores the weekly limit.", 2),
            T3ResetOption("g2", "Fable only", "Restores Fable.", 1),
            T3ResetOption("g3", "Spent", "None left.", 0))))
        assertEquals(listOf("reset:g1", "reset:g2"), T3UsageRules.resetChoices(two).map { it.key })
        assertEquals(emptyList<T3ResetChoice>(), T3UsageRules.resetChoices(p("codex", credits = T3ResetCredits(0, null, emptyList()))))
        assertEquals(emptyList<T3ResetChoice>(), T3UsageRules.resetChoices(p("codex")))
    }
}
