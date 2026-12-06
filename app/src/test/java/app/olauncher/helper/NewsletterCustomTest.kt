package app.olauncher.helper

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NewsletterCustomTest {

    private val daily = JSONObject("""{"reddit": {"subreddits": ["worldnews", {"name": "science", "postsPerSubreddit": 5}],
        "defaults": {"postsPerSubreddit": 10, "sort": "top", "timeframe": "day"}, "randomizeSubredditOrder": false},
        "epub": {"title": "Reddit Daily"}}""")
    private val weekly = JSONObject("""{"reddit": {"subreddits": ["Science", "AskHistorians"], "defaults": {"postsPerSubreddit": 3}}}""")

    private fun names(setup: NewsletterCustom.Setup) = setup.ticked.map { it.name }

    @Test
    fun `the first time offers Daily's and Weekly's subreddits with Daily's ticked and Daily's settings`() {
        val setup = NewsletterCustom.start(null, daily, weekly)
        assertEquals(listOf("worldnews", "science", "AskHistorians"), setup.names)
        assertEquals(listOf("worldnews", "science"), names(setup))
        assertEquals(10, setup.settings.getJSONObject("reddit").getJSONObject("defaults").getInt("postsPerSubreddit"))
        assertTrue(setup.send)
        // A copy: changing it leaves Daily alone
        NewsletterCustom.tick(setup, "worldnews", false)
        assertEquals(2, NewsletterSync.subreddits(daily).size)
    }

    @Test
    fun `without Daily's settings nothing is ticked`() {
        val setup = NewsletterCustom.start(null, null, weekly)
        assertEquals(listOf("Science", "AskHistorians"), setup.names)
        assertTrue(setup.ticked.isEmpty())
        assertNull(NewsletterCustom.request(setup))
    }

    @Test
    fun `ticking keeps the offered order and unticking drops the subreddit`() {
        var setup = NewsletterCustom.start(null, daily, weekly)
        setup = NewsletterCustom.tick(setup, "AskHistorians", true)
        setup = NewsletterCustom.tick(setup, "worldnews", false)
        assertEquals(listOf("science", "AskHistorians"), names(setup))
        setup = NewsletterCustom.tick(setup, "worldnews", true)
        assertEquals(listOf("worldnews", "science", "AskHistorians"), names(setup))
        // Ticking one already ticked changes nothing, whatever its case
        assertEquals(names(setup), names(NewsletterCustom.tick(setup, "SCIENCE", true)))
        // Its own settings stay while it's ticked
        assertEquals(5, setup.ticked[1].own.getInt("postsPerSubreddit"))
    }

    @Test
    fun `a new name is offered last and ticked`() {
        val setup = NewsletterCustom.tick(NewsletterCustom.start(null, daily, weekly), "AusFinance", true)
        assertEquals("AusFinance", setup.names.last())
        assertEquals("AusFinance", names(setup).last())
    }

    @Test
    fun `the search finds names and offers to add a new one`() {
        val names = listOf("worldnews", "science", "AskHistorians")
        assertEquals(listOf("worldnews"), NewsletterCustom.filter(names, "WORLD"))
        assertEquals(listOf("science"), NewsletterCustom.filter(names, "r/sci"))
        assertEquals(names, NewsletterCustom.filter(names, "  "))
        assertEquals("AusFinance", NewsletterCustom.addable(names, "r/AusFinance"))
        assertNull(NewsletterCustom.addable(names, "Science"))
        assertNull(NewsletterCustom.addable(names, "not a name!"))
    }

    @Test
    fun `the request is a custom run with the ticked subreddits and the profile's settings only`() {
        var setup = NewsletterCustom.start(null, daily, weekly)
        setup = NewsletterCustom.tick(setup, "worldnews", false).withSend(false)
        setup.settings.put("email", JSONObject().put("password", "nope"))
        val request = NewsletterCustom.request(setup)!!
        assertEquals("run", request.getString("type"))
        assertEquals("custom", request.getString("profile"))
        assertFalse(request.getBoolean("send"))
        val settings = request.getJSONObject("settings")
        assertEquals(setOf("reddit", "epub"), settings.keys().asSequence().toSet())
        val reddit = settings.getJSONObject("reddit")
        val subs = reddit.getJSONArray("subreddits")
        assertEquals(1, subs.length())
        assertEquals("science", subs.getJSONObject(0).getString("name"))
        assertEquals(5, subs.getJSONObject(0).getInt("postsPerSubreddit"))
        assertEquals("top", reddit.getJSONObject("defaults").getString("sort"))
        assertFalse(reddit.getBoolean("randomizeSubredditOrder"))
        assertEquals("Reddit Daily", settings.getJSONObject("epub").getString("title"))
    }

    @Test
    fun `plain subreddits go as names`() {
        val setup = NewsletterCustom.start(null, daily, weekly)
        val subs = NewsletterCustom.request(setup)!!.getJSONObject("settings").getJSONObject("reddit").getJSONArray("subreddits")
        assertEquals("worldnews", subs.get(0))
    }

    @Test
    fun `the setup kept on the phone comes back, offering subreddits added since`() {
        var setup = NewsletterCustom.tick(NewsletterCustom.start(null, daily, null), "AusFinance", true).withSend(false)
        val back = NewsletterCustom.fromJson(NewsletterCustom.toJson(setup).toString())!!
        assertEquals(setup.names, back.names)
        assertEquals(names(setup), names(back))
        assertFalse(back.send)
        // Weekly read since: its subreddits are offered too, the kept ticks stay
        setup = NewsletterCustom.start(back, daily, weekly)
        assertEquals(listOf("worldnews", "science", "AskHistorians", "AusFinance"), setup.names)
        assertEquals(listOf("worldnews", "science", "AusFinance"), names(setup))
        assertNull(NewsletterCustom.fromJson("nonsense"))
    }

    @Test
    fun `an empty settings object still makes a list`() {
        val setup = NewsletterCustom.tick(NewsletterCustom.Setup(emptyList(), JSONObject()), "news", true)
        val request = NewsletterCustom.request(setup)!!
        assertEquals(JSONArray().put("news").toString(), request.getJSONObject("settings").getJSONObject("reddit").getJSONArray("subreddits").toString())
        assertFalse(request.getJSONObject("settings").has("epub"))
    }
}
