package app.olauncher.t3

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SightRulesTest {

    private val own = "app.olauncher"
    private val nothing = SightRules.Edits(emptySet(), emptySet())

    private fun seen(launcher: Boolean? = null, front: String? = "com.example.maps", apps: List<String?> = listOf("com.example.maps"), password: Boolean = false,
                     covered: Boolean = false, service: Boolean = true) = SightRules.Seen(service, covered, launcher, own, front, apps, password)

    private fun takes(s: SightRules.Seen) = SightRules.takes(s) { it == "com.example.bank" }

    @Test
    fun anOrdinaryAppIsTaken() = assertTrue(takes(seen()))

    @Test
    fun nothingIsTakenWhenUnsure() {
        assertFalse(takes(seen(apps = emptyList())))
        assertFalse(takes(seen(apps = listOf("com.example.maps", null))))
        assertFalse(takes(seen(service = false)))
        assertFalse(takes(seen(covered = true)))
    }

    @Test
    fun privateAppsAndPasswordsAreNotTaken() {
        assertFalse(takes(seen(apps = listOf("com.example.bank"))))
        assertFalse(takes(seen(apps = listOf("com.example.maps", "com.example.bank"))))
        assertFalse(takes(seen(password = true)))
    }

    @Test
    fun ofJLauncherOnlyWhatItAllowsIsTaken() {
        assertTrue(takes(seen(launcher = true, front = own, apps = emptyList())))
        assertTrue(takes(seen(launcher = true, front = null, apps = emptyList())))
        assertFalse(takes(seen(launcher = false, front = own, apps = emptyList())))
        assertFalse(takes(seen(launcher = true, front = "com.example.bank", apps = emptyList())))
    }

    @Test
    fun banksPaymentsAndPasswordAppsAreFound() {
        listOf("com.commbank.netbank" to "CommBank", "com.x8bit.bitwarden" to "Bitwarden", "com.paypal.android.p2pmobile" to "PayPal",
            "com.google.android.apps.walletnfcrel" to "Google Wallet", "com.afterpay.caportal" to "Afterpay", "au.com.nab.mobile" to "NAB",
            "au.com.up.money" to "Up", "com.transferwise.android" to "Wise", "proton.android.pass" to "Proton Pass", "com.anz.android.gomoney" to "ANZ",
            "com.agilebits.onepassword" to "1Password").forEach { (pkg, name) -> assertTrue(name, SightRules.found(pkg, name)) }
    }

    @Test
    fun otherAppsAreNot() {
        listOf("com.google.android.apps.authenticator2" to "Authenticator", "com.authy.authy" to "Authy", "com.google.android.youtube" to "YouTube",
            "com.android.chrome" to "Chrome", "org.wikipedia" to "Wikipedia", "com.spotify.music" to "Spotify", "com.android.vending" to "Google Play Store",
            "com.google.android.keep" to "Google Keep", "com.whatsapp" to "WhatsApp", "com.displayfusion" to "Display").forEach { (pkg, name) ->
            assertFalse(name, SightRules.found(pkg, name))
        }
    }

    @Test
    fun theListKeepsHisEdits() {
        val phone = mapOf("com.commbank.netbank" to "CommBank", "com.example.diary" to "Diary", "com.x8bit.bitwarden" to "Bitwarden")
        assertEquals(setOf("com.commbank.netbank", "com.x8bit.bitwarden"), SightRules.list(phone, emptySet(), emptySet()))
        val edits = SightRules.edits(phone, setOf("com.commbank.netbank", "com.example.diary"), nothing)
        assertEquals(SightRules.Edits(setOf("com.example.diary"), setOf("com.x8bit.bitwarden")), edits)
        assertEquals(setOf("com.commbank.netbank", "com.example.diary"), SightRules.list(phone, edits.added, edits.removed))
        val later = phone + ("com.example.newbank" to "New Bank")
        assertTrue("com.example.newbank" in SightRules.list(later, edits.added, edits.removed))
    }

    @Test
    fun anUntouchedPictureAloneIsBare() {
        val shot = T3Added("a", T3Added.Kind.IMAGE, "Screen.jpg")
        assertTrue(SightRules.bare(T3Draft(added = listOf(shot)), "a"))
        assertFalse(SightRules.bare(T3Draft(text = "hi", added = listOf(shot)), "a"))
        assertFalse(SightRules.bare(T3Draft(added = listOf(shot, shot.copy(id = "b"))), "a"))
        assertFalse(SightRules.bare(T3Draft(added = listOf(shot)), null))
    }

    @Test
    fun aKeyPressWithNothingSaidSendsNoPictureByItself() {
        val shot = T3Added("a", T3Added.Kind.IMAGE, "screen.jpg", "/x", "image/jpeg", 1)
        val own = shot.copy(id = "b")
        assertTrue(SightRules.needsWords(T3Draft(added = listOf(shot)), "a", byKey = true))
        assertTrue(SightRules.needsWords(T3Draft(), null, byKey = true))
        assertFalse(SightRules.needsWords(T3Draft(added = listOf(shot)), "a", byKey = false))
        assertFalse(SightRules.needsWords(T3Draft(added = listOf(shot, own)), "a", byKey = true))
        assertFalse(SightRules.needsWords(T3Draft(text = "hi", added = listOf(shot)), "a", byKey = true))
        assertFalse(SightRules.needsWords(T3Draft(added = listOf(own)), null, byKey = true))
        assertFalse(SightRules.needsWords(T3Draft(quote = "said"), null, byKey = true))
    }
}
