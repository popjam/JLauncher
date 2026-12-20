package app.olauncher.t3

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class T3TokenRulesTest {
    @Test fun sameCertKeepsToken() = assertFalse(T3TokenRules.needsNewToken("abc", "abc"))
    @Test fun changedCertRenewsToken() = assertTrue(T3TokenRules.needsNewToken("pc", "mac"))
    @Test fun noSavedCertRenewsToken() = assertTrue(T3TokenRules.needsNewToken(null, "mac"))
    @Test fun unreadableCertKeepsToken() = assertFalse(T3TokenRules.needsNewToken("mac", null))
}
