package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PairingLinkTest {
    private val url = "https://example-default-rtdb.asia-southeast1.firebasedatabase.app/"
    private val key = "abcdefghijkmnpqrstuvwxyz23456789abcdefgh"

    @Test fun roundTrips() {
        assertEquals(url to key, PairingLink.read(PairingLink.make(url, key)))
    }

    @Test fun keepsAwkwardCharactersInTheServer() {
        val odd = "https://host/path?x=1&y=2"
        assertEquals(odd to key, PairingLink.read(PairingLink.make(odd, key)))
    }

    @Test fun ignoresSurroundingSpace() {
        assertEquals(url to key, PairingLink.read("  " + PairingLink.make(url, key) + "\n"))
    }

    @Test fun rejectsOtherText() {
        assertNull(PairingLink.read(key))
        assertNull(PairingLink.read("jlauncher://pair?url=&key=$key"))
        assertNull(PairingLink.read("jlauncher://pair?url=x"))
    }
}
