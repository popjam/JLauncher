package app.olauncher.t3

object T3TokenRules {
    fun needsNewToken(savedCert: String?, currentCert: String?): Boolean =
        currentCert != null && savedCert != currentCert
}
