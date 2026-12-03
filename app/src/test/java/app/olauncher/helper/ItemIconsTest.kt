package app.olauncher.helper

import app.olauncher.helper.ItemIcons.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemIconsTest {

    @Test
    fun categoriesGetIconsFromTheirNames() {
        assertEquals("cart", ItemIcons.auto(Kind.CATEGORY, "Groceries"))
        assertEquals("restaurant", ItemIcons.auto(Kind.CATEGORY, "Dining out"))
        assertEquals("restaurant", ItemIcons.auto(Kind.CATEGORY, "Takeaway"))
        assertEquals("train", ItemIcons.auto(Kind.CATEGORY, "Transport"))
        assertEquals("mall", ItemIcons.auto(Kind.CATEGORY, "Shopping"))
        assertEquals("bar", ItemIcons.auto(Kind.CATEGORY, "Bars and pubs"))
        assertEquals("cinema", ItemIcons.auto(Kind.CATEGORY, "Entertainment"))
        assertEquals("hospital", ItemIcons.auto(Kind.CATEGORY, "Health"))
        assertEquals("receipt", ItemIcons.auto(Kind.CATEGORY, "Bills"))
        assertEquals("home", ItemIcons.auto(Kind.CATEGORY, "Bills & utilities"))
        assertEquals("card", ItemIcons.auto(Kind.CATEGORY, "Bank fees"))
    }

    @Test
    fun shopsGetIconsFromTheirNames() {
        assertEquals("cafe", ItemIcons.auto(Kind.SHOP, "Cafe Ish"))
        assertEquals("cart", ItemIcons.auto(Kind.SHOP, "Woolworths Marrickville"))
        assertEquals("restaurant", ItemIcons.auto(Kind.SHOP, "Uber Eats"))
        assertEquals("car", ItemIcons.auto(Kind.SHOP, "Uber"))
        assertEquals("bar", ItemIcons.auto(Kind.SHOP, "Dan Murphy's"))
        assertEquals("library", ItemIcons.auto(Kind.SHOP, "Gleebooks"))
        assertEquals("mall", ItemIcons.auto(Kind.SHOP, "JB Hi-Fi"))
        assertEquals("cinema", ItemIcons.auto(Kind.SHOP, "Event Cinemas"))
        assertEquals("music", ItemIcons.auto(Kind.SHOP, "Spotify"))
        assertEquals("receipt", ItemIcons.auto(Kind.SHOP, "Google One"))
        // A petrol station, not a terminal
        assertEquals("car", ItemIcons.auto(Kind.SHOP, "Shell"))
    }

    @Test
    fun shortWordsOnlyMatchWholeWords() {
        // "bar" in "Barbers", "uni" in "Uniqlo" and "car" in "Scarf" don't count
        assertEquals("shop", ItemIcons.auto(Kind.SHOP, "Barbers"))
        assertEquals("mall", ItemIcons.auto(Kind.SHOP, "Uniqlo"))
        assertEquals("shop", ItemIcons.auto(Kind.SHOP, "Scarf Co"))
        assertEquals("bar", ItemIcons.auto(Kind.SHOP, "Wine Bar"))
    }

    @Test
    fun projectsGetCodeIcons() {
        assertEquals("terminal", ItemIcons.auto(Kind.PROJECT, "budget-cli"))
        assertEquals("climbing", ItemIcons.auto(Kind.PROJECT, "climbing-log"))
        assertEquals("forest", ItemIcons.auto(Kind.PROJECT, "plant-tracker"))
        assertEquals("code", ItemIcons.auto(Kind.PROJECT, "Scratch"))
        assertEquals("code", ItemIcons.auto(Kind.PROJECT, "JLauncher"))
        assertEquals("code", ItemIcons.auto(Kind.PROJECT, "my-web-app"))
    }

    @Test
    fun shopsShownInTheMoneyLists() {
        assertEquals("mall", ItemIcons.auto(Kind.SHOP, "Kmart"))
        assertEquals("hospital", ItemIcons.auto(Kind.SHOP, "Priceline Pharmacy"))
        assertEquals("restaurant", ItemIcons.auto(Kind.SHOP, "Gelato Messina"))
        assertEquals("restaurant", ItemIcons.auto(Kind.SHOP, "Thai Riffic"))
        assertEquals("cart", ItemIcons.auto(Kind.SHOP, "Aldi Marrickville"))
        assertEquals("gym", ItemIcons.auto(Kind.SHOP, "Anytime Fitness"))
        assertEquals("train", ItemIcons.auto(Kind.SHOP, "Transport for NSW"))
        assertEquals("cinema", ItemIcons.auto(Kind.SHOP, "Netflix"))
    }

    @Test
    fun nothingMatchingGivesTheKindsIcon() {
        assertEquals("shop", ItemIcons.auto(Kind.SHOP, "Two Chaps"))
        assertEquals("receipt", ItemIcons.auto(Kind.CATEGORY, "Other"))
        assertEquals("code", ItemIcons.auto(Kind.PROJECT, ""))
    }

    @Test
    fun everyIconIsInThePlaceSet() {
        val names = listOf("Groceries", "Dining out", "Cafe", "Bar", "Health", "Transport", "Bus", "Uber", "Flights", "Hotel", "Cinema",
            "Music", "Gym", "Climbing", "Sport", "Books", "School", "Pet", "Garden", "Rent", "Bank", "Bills", "Shopping", "Gift", "cli", "app", "x")
        val keys = app.olauncher.ui.PlaceIcons.KEYS
        Kind.values().forEach { kind ->
            names.forEach { name -> ItemIcons.auto(kind, name).let { assertTrue("$name: $it", it in keys) } }
        }
    }
}
