package dev.santi.bed.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import bed.core.MassageStatus
import dev.santi.bed.MassageView
import dev.santi.bed.UiState
import dev.santi.bed.ble.LinkState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Spec 014 screenshots (ADR 0025: before/after for every UI change): the whole screen at fonts 0.9 / 1.0 / 1.3 with
 * massage off (Temporizador's "off" look) and with the longest massage texts. A06 width (720 px = 360 dp).
 * Writes proof/screenshots/s014-<state>-font<scale>.png; it checks nothing (the AC tests do).
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h800dp-xhdpi")
class TasteShotsTest(private val scale: Float) {
    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "font {0}")
        fun scales() = listOf(arrayOf<Any>(0.9f), arrayOf<Any>(1.0f), arrayOf<Any>(1.3f))
    }

    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun shot(name: String, massage: MassageView) {
        RuntimeEnvironment.setFontScale(scale)
        rule.setContent { BedTheme { BedScreen(UiState(link = LinkState.CONNECTED, massage = massage), RecordingActions()) } }
        rule.waitForIdle()
        rule.shot("s014-$name-font$scale")
    }

    @Test
    fun `screenshot massage off`() =
        shot("massage-off", MassageView(MassageStatus(on = false, timerMin = 0, head = 0, foot = 0, remainingSec = 0, mode = 1), fromBed = true))

    @Test
    fun `screenshot massage on longest texts`() = shot("massage-on", dev.santi.bed.testkit.LONGEST_MASSAGE)
}
