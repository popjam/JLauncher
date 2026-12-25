package app.olauncher.helper

import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppLookTest {

    @Test
    fun aChosenThemeIsWrittenDownAndTheSystemsIsNot() {
        assertEquals(Configuration.UI_MODE_NIGHT_YES, AppLook.night(AppCompatDelegate.MODE_NIGHT_YES))
        assertEquals(Configuration.UI_MODE_NIGHT_NO, AppLook.night(AppCompatDelegate.MODE_NIGHT_NO))
        assertNull(AppLook.night(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM))
    }
}
