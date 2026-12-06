package dev.santi.bed.sim

import android.content.res.Configuration
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.WindowCompat
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import dev.santi.bed.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.junit.runners.model.Statement
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** Sets the phone's theme (`cmd uimode night yes|no`) for one test and always restores the phone's own value. */
class NightModeRule(private val night: String) : TestRule {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    override fun apply(base: Statement, description: Description) = object : Statement() {
        override fun evaluate() {
            // Prints "Night mode: no" (yes, auto, custom_schedule, custom_bedtime).
            val reply = device.executeShellCommand("cmd uimode night")
            val was = Regex("""Night mode: (\w+)""").find(reply)?.groupValues?.get(1)
                ?: error("cannot read the phone's theme, so it could not be restored: '$reply'")
            try {
                device.executeShellCommand("cmd uimode night $night")
                Thread.sleep(500)
                base.evaluate()
            } finally {
                device.executeShellCommand("cmd uimode night $was")
            }
        }
    }
}

/** Spec 016 AC-69 on the phone: light system bar icons whatever theme the phone uses. */
@RunWith(Parameterized::class)
class SystemBarsTest(private val night: String) {
    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "night {0}")
        fun themes() = listOf("no", "yes")
    }

    val rule = createAndroidComposeRule<MainActivity>()

    @get:Rule val chain: RuleChain = RuleChain.outerRule(NightModeRule(night)).around(rule)

    @Test
    fun `AC-69 the system bar icons are light`() {
        rule.connected()
        rule.runOnUiThread {
            val want = if (night == "yes") Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            val theme = rule.activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            assertEquals(want, theme, "the phone did not change theme")
            val bars = WindowCompat.getInsetsController(rule.activity.window, rule.activity.window.decorView)
            assertFalse(bars.isAppearanceLightStatusBars, "night=$night: dark status bar icons")
            assertFalse(bars.isAppearanceLightNavigationBars, "night=$night: dark navigation bar icons")
        }
    }
}
