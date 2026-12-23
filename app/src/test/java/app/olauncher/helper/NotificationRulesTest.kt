package app.olauncher.helper

import app.olauncher.helper.NotificationRules.Entry
import app.olauncher.helper.NotificationRules.Message
import app.olauncher.helper.NotificationRules.Raw
import app.olauncher.helper.NotificationRules.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationRulesTest {

    private val salt = "test".toByteArray()
    private val t0 = 1_800_000_000_000L
    private val minute = 60_000L

    private fun raw(title: String = "", text: String = "", pkg: String = "com.example.shop", app: String = "Shop", key: String = "k1", at: Long = t0,
                    others: List<String> = emptyList(), messages: List<Message> = emptyList(), sensitive: Boolean = false, conversation: String? = null) =
        Raw(pkg, app, key, at, title, text, others, conversation, messages, sensitive = sensitive)

    private fun only(r: Raw) = NotificationRules.pieces(r).single()

    private fun hides(title: String, text: String = "") = assertTrue("$title / $text", only(raw(title, text)).let { it.hidden && it.title.isEmpty() && it.text.isEmpty() })

    private fun keeps(title: String, text: String = "") = assertFalse("$title / $text", only(raw(title, text)).hidden)

    private fun post(known: List<Entry>, r: Raw): List<Entry> {
        val changed = NotificationRules.merge(known, r, salt).associateBy { it.id }
        return known.map { changed[it.id] ?: it } + changed.values.filter { c -> known.none { it.id == c.id } }
    }

    @Test
    fun codesAreHidden() {
        hides("MadeUpBank", "482913 is your code. Don't share it.")
        hides("MadeUpBank", "Your NetCode is 48 29 13")
        hides("G-482913 is your Example verification code")
        hides("Example", "Use 482 913 to finish")
        hides("Example", "Your one-time PIN: 4829")
        hides("Example", "Enter 48291 on the website")
        hides("482913")
        hides("Example", "482-913")
        hides("Example", "4 8 2 9 1 3")
        hides("Your code", "K7PX2Q")
        hides("Example code", "４８２９１３")
        hides("Example", "Your c\u200Bode is 482913")
        hides("Beispiel", "Ihr Bestätigungscode lautet 482913")
        hides("Collection", "Pickup code 4829 at locker 3")
    }

    @Test
    fun aCodeInAnotherFieldHidesTheWhole() {
        assertTrue(only(raw("Example", "Tap to finish", others = listOf("Copy code 482913"))).hidden)
        assertTrue(only(raw("Example", "482913 or tap below", others = listOf("Copy code"))).hidden)
        assertTrue(only(raw("Example", "Tap", others = listOf("482913"))).hidden)
        assertTrue(only(raw("Example", "x".repeat(600) + " your code is 482913")).hidden)
    }

    @Test
    fun signInsAndResetsAreHidden() {
        hides("New sign-in on Windows")
        hides("Example", "Someone logged in to your account")
        hides("Example", "Is this you?")
        hides("Is it you trying to sign in?")
        hides("Reset your password")
        hides("Example", "Click to reset the link")
        hides("Security alert", "Check your recent activity")
        hides("Example", "Approve this request")
        hides("Example", "Verify your email address")
        hides("Example", "Your magic link is ready")
        hides("Sam", "the wifi password is on the fridge")
        hides("Example", "Two-factor is now on")
        hides("Example", "New device added")
        hides("Example", "Account recovery started")
    }

    @Test
    fun ordinaryOnesAreKept() {
        keeps("Sam", "Dinner at 7:30? I'm at 12 Example St, postcode 3999")
        keeps("Parcel", "Your parcel arrives today between 1pm and 3pm")
        keeps("Appointment tomorrow", "10:15 am with Dr Example, 24 Dec 2026")
        keeps("Bill due", "\$84.20 is due on 2026-12-30")
        keeps("Massage", "Recovery session moved to 4 pm")
        keeps("Weather", "Rain from 3 pm, 22°")
        keeps("Missed call", "0491 570 156")
        keeps("Project", "Build 1.24.3 is ready")
    }

    @Test
    fun secretAppsAreHidden() {
        listOf("com.x8bit.bitwarden" to "Bitwarden", "com.google.android.apps.authenticator2" to "Authenticator", "com.made.up" to "My Password Safe",
            "com.made.up.authenticator" to "Codes", "com.authy.authy" to "Authy").forEach { (pkg, app) ->
            assertTrue(app, only(raw("Hello", "Anything", pkg, app)).hidden)
        }
        assertFalse(NotificationRules.keepsSecrets("com.example.golf", "Goal Keeper"))
        assertFalse(NotificationRules.keepsSecrets("com.example.air", "Boarding Pass"))
    }

    @Test
    fun whatAndroidMarksSensitiveIsHidden() {
        val p = only(raw("Hello", "Anything", sensitive = true))
        assertTrue(p.hidden)
        assertEquals("", p.title + p.text)
    }

    @Test
    fun cardAndAccountNumbersAreMasked() {
        mapOf(
            "Card 4111 1111 1111 1111 was used" to "Card •• was used",
            "Card 4111-1111-1111-1111 was used" to "Card •• was used",
            "Card 4111111111111111 was used" to "Card •• was used",
            "Card 4111.1111.1111.1111 was used" to "Card •• was used",
            "Card ending 4242: \$12.50 at Example" to "Card ending ••: \$12.50 at Example",
            "Card ending in 4242" to "Card ending ••",
            "Paid with xx4242" to "Paid with ••",
            "Paid with •••• 4242" to "Paid with ••",
            "To account 12345678, BSB 062-000" to "To account ••, BSB ••",
            "Account 0491570156 got \$5" to "Account •• got \$5",
            "IBAN DE89370400440532013000 saved" to "IBAN •• saved",
            "IBAN GB29 NWBK 6016 1331 9268 19 saved" to "IBAN •• saved",
            "A\$1,234,567.89 received" to "A\$1,234,567.89 received",
        ).forEach { (from, to) -> assertEquals(to, NotificationRules.mask(from)) }
    }

    @Test
    fun datesTimesPhonesAndScoresStay() {
        listOf("Due 2026-12-30 at 10:30", "Ring 0491 570 156 back", "Ring +61 491 570 156", "Missed call 03 5550 1234", "Call 1300 555 012", "Won 6-4 6-3 7-5",
            "In 2026 at 7:30").forEach { assertEquals(it, NotificationRules.mask(it)) }
        assertEquals("Order ••", NotificationRules.mask("Order 03 5550 1234"))
    }

    @Test
    fun linksKeepOnlyTheirSite() {
        assertEquals("See example.com now", NotificationRules.mask("See https://example.com/a?token=abc123 now"))
        assertEquals("example.com", NotificationRules.mask("https://user:pw@example.com/x"))
    }

    @Test
    fun titlesAreMaskedToo() {
        val p = only(raw("Card 4111 1111 1111 1111", "Used at Example"))
        assertFalse(p.title.contains("1111"))
    }

    @Test
    fun noiseIsSkipped() {
        fun r(ongoing: Boolean = false, clearable: Boolean = true, summary: Boolean = false, moving: Boolean = false, category: String? = null, title: String = "a") =
            Raw("p", "P", "k", t0, title, ongoing = ongoing, clearable = clearable, summary = summary, moving = moving, category = category)
        assertFalse(NotificationRules.skips(r()))
        assertTrue(NotificationRules.skips(r(ongoing = true)))
        assertTrue(NotificationRules.skips(r(clearable = false)))
        assertTrue(NotificationRules.skips(r(summary = true)))
        assertTrue(NotificationRules.skips(r(moving = true)))
        assertTrue(NotificationRules.skips(r(category = "transport")))
        assertTrue(NotificationRules.skips(r(title = " ")))
        assertTrue(NotificationRules.skipsApp("app.olauncher.debug", emptySet()))
        assertTrue(NotificationRules.skipsApp("com.t3tools.t3code", emptySet()))
        assertTrue(NotificationRules.skipsApp("com.example.shop", setOf("com.example.shop")))
        assertFalse(NotificationRules.skipsApp("com.example.shop", emptySet()))
    }

    @Test
    fun updatesOfOneNotificationStayOneEntry() {
        var all = post(emptyList(), raw("Weather", "22° now"))
        all = post(all, raw("Weather", "22° now", at = t0 + minute))
        assertEquals(1, all.size)
        all = post(all, raw("Weather", "23° now", at = t0 + 5 * minute))
        assertEquals("23° now", all.single().text)
        assertEquals(t0, all.single().at)
        assertEquals(t0 + 5 * minute, all.single().updated)
    }

    @Test
    fun aNewTitleIsANewEntry() {
        val all = post(post(emptyList(), raw("First story")), raw("Second story", at = t0 + minute))
        assertEquals(listOf(State.GONE, State.SHOWING), all.map { it.state })
        assertEquals(listOf("First story", "Second story"), all.map { it.title })
    }

    @Test
    fun theSameAgainLaterIsANewEntry() {
        val first = post(emptyList(), raw("Missed call", "Sam")).map { NotificationRules.gone(it, State.DISMISSED, t0 + minute)!! }
        assertEquals(1, post(first, raw("Missed call", "Sam", at = t0 + 2 * minute)).size)
        val later = post(first, raw("Missed call", "Sam", at = t0 + 120 * minute))
        assertEquals(2, later.size)
        assertEquals(t0 + 120 * minute, later.last().at)
    }

    @Test
    fun aHiddenOneStaysHiddenWhileItShows() {
        var all = post(emptyList(), raw("Example", "482913 is your code"))
        all = post(all, raw("Something else", "Thanks", at = t0 + 2 * minute))
        assertEquals(1, all.size)
        assertTrue(all.single().hidden)
        assertEquals("", all.single().title + all.single().text)
    }

    @Test
    fun anUpdateThatTurnsSecretClearsWhatWasKept() {
        val all = post(post(emptyList(), raw("Example", "Hello")), raw("Example", "482913 is your code", at = t0 + minute))
        assertEquals(1, all.size)
        assertTrue(all.single().hidden && all.single().text.isEmpty())
    }

    @Test
    fun eachChatMessageIsKeptOnce() {
        val a = Message(t0, "Sam", "Running late")
        val b = Message(t0 + minute, "Sam", "Ten minutes")
        var all = post(emptyList(), raw(messages = listOf(a), at = t0))
        all = post(all, raw(messages = listOf(a, b), at = t0 + minute))
        all = post(all, raw(messages = listOf(a, b), at = t0 + 2 * minute))
        assertEquals(listOf("Running late", "Ten minutes"), all.map { it.text })
        assertEquals(listOf("Sam", "Sam"), all.map { it.title })
        assertEquals("Family: Sam", only(raw(messages = listOf(a), conversation = "Family")).title)
    }

    @Test
    fun aCodeSplitOverChatMessagesIsHidden() {
        val word = Message(t0, "Example", "Here is your code:")
        val number = Message(t0 + 1000, "Example", "4829 thanks")
        assertTrue(NotificationRules.pieces(raw(messages = listOf(word, number), at = t0 + minute)).last().hidden)
        val first = post(emptyList(), raw(messages = listOf(number), at = t0 + 1000))
        assertFalse(first.single().hidden)
        val after = post(first, raw(messages = listOf(Message(t0 + 2000, "Example", "That's your code")), at = t0 + 2000))
        assertTrue(after.first().hidden && after.first().text.isEmpty())
    }

    @Test
    fun marksDontCarryHiddenText() {
        val one = NotificationRules.pieces(raw(messages = listOf(Message(t0, "Example", "482913")))).single()
        val two = NotificationRules.pieces(raw(messages = listOf(Message(t0, "Example", "111222")))).single()
        assertEquals(one.mark, two.mark)
        assertNotEquals(NotificationRules.mark("a".toByteArray(), "k"), NotificationRules.mark("b".toByteArray(), "k"))
        assertTrue(NotificationRules.mark(salt, "k").matches(Regex("[0-9a-f]{24}")))
    }

    @Test
    fun oldOnesExpire() {
        assertTrue(NotificationRules.expired(t0 - 3 * NotificationRules.DAY_MS - 1, t0, 3))
        assertFalse(NotificationRules.expired(t0 - 3 * NotificationRules.DAY_MS + 1, t0, 3))
    }

    @Test
    fun longTextIsCut() {
        val p = only(raw("t".repeat(300), "word ".repeat(300)))
        assertEquals(120, p.title.length)
        assertTrue(p.text.length <= 500)
    }
}
