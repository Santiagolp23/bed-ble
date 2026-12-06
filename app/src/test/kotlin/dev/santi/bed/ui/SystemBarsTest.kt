package dev.santi.bed.ui

import android.content.res.Configuration
import androidx.core.view.WindowCompat
import dev.santi.bed.MainActivity
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Spec 016 AC-69: the app is always dark, so the clock and the system icons are light in both phone themes. */
@RunWith(RobolectricTestRunner::class)
class SystemBarsTest {
    private fun assertLightIcons(night: Int) {
        Robolectric.buildActivity(MainActivity::class.java).use { controller ->
            val activity = controller.create().get()
            val theme = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            assertEquals(night, theme, "the phone theme of this test")
            val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            assertFalse(bars.isAppearanceLightStatusBars, "dark status bar icons on the dark app")
            assertFalse(bars.isAppearanceLightNavigationBars, "dark navigation bar icons on the dark app")
        }
    }

    @Test
    @Config(qualifiers = "notnight")
    fun `AC-69 light system bar icons with the phone in light theme`() = assertLightIcons(Configuration.UI_MODE_NIGHT_NO)

    @Test
    @Config(qualifiers = "night")
    fun `AC-69 light system bar icons with the phone in dark theme`() = assertLightIcons(Configuration.UI_MODE_NIGHT_YES)
}
