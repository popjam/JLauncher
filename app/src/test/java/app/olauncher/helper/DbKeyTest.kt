package app.olauncher.helper

import org.junit.Assert.assertEquals
import org.junit.Test

class DbKeyTest {

    @Test fun plainNamesStayAsTheyAre() {
        assertEquals("T3 Code (Beta)", DbKey.of("T3 Code (Beta)"))
        assertEquals("Café 9\uD83C\uDF7F", DbKey.of("Café 9\uD83C\uDF7F"))
    }

    @Test fun whatTheDatabaseRefusesIsEncoded() {
        assertEquals("com%2Estremio%2Eone", DbKey.of("com.stremio.one"))
        assertEquals("100%25 %24%23%5B%5D%2F%0A%7F", DbKey.of("100% $#[]/\n\u007f"))
        assertEquals("%20", DbKey.of(""))
    }
}
