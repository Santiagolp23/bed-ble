package dev.santi.bed.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ApplicationProvider
import bed.core.BedCommand
import bed.core.MassageStatus
import dev.santi.bed.MassageView
import dev.santi.bed.R
import dev.santi.bed.UiState
import dev.santi.bed.ble.LinkState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * AC-24: the massage block for each state the bed reports. Interface: UiState.massage =
 * MassageView(status, fromBed, stale); tags led_10/20/30, massage_timer_left, level_head, level_foot,
 * level_mode, massage_source_note, key_MASSAGE_*; "selected" semantics = lit (as the LEDs in spec 002).
 * Copy is never hard-coded: texts are matched against the app's string resources.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real rendering for the proof screenshots
@Config(qualifiers = "w360dp-h728dp-xxhdpi")
class MassageLiveUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val actions = RecordingActions()
    private var ui by mutableStateOf(UiState(link = LinkState.CONNECTED))
    private var started = false
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val leds = listOf("led_10", "led_20", "led_30")

    private fun bedOn(sec: Int, timer: Int, mode: Int = 1, head: Int = 1, foot: Int = 1) =
        MassageStatus(on = true, timerMin = timer, head = head, foot = foot, remainingSec = sec, mode = mode)

    private fun bedOff(mode: Int = 1) = MassageStatus(on = false, timerMin = 0, head = 0, foot = 0, remainingSec = 0, mode = mode)

    private fun fromBed(s: MassageStatus, stale: Boolean = false) = MassageView(s, fromBed = true, stale = stale)

    private fun show(massage: MassageView) {
        ui = UiState(link = LinkState.CONNECTED, massage = massage)
        if (!started) {
            rule.setContent { BedTheme { BedScreen(ui, actions) } }
            started = true
        }
        rule.waitForIdle()
    }

    private fun node(tag: String): SemanticsNode = rule.tagged(tag)[tag] ?: error("no node tagged $tag")

    private fun text(tag: String): String = allText(node(tag)).trim()

    private fun lit(tag: String) = node(tag).config.getOrNull(SemanticsProperties.Selected) == true

    private fun litLeds() = leds.map(::lit)

    /** Everything a key tells the user: text, description and state description. */
    private fun looks(tag: String): String {
        val c = node(tag).config
        return listOf(
            allText(node(tag)),
            c.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" "),
            c.getOrNull(SemanticsProperties.StateDescription),
        ).joinToString("|")
    }

    /** String resources that, formatted with [n], give exactly [shown]. */
    private fun resourcesFormatting(shown: String, n: Int): List<String> =
        R.string::class.java.fields.map { it.getInt(null) }
            .filter { id -> ctx.getString(id).contains('%') && runCatching { ctx.getString(id, n) }.getOrNull() == shown }
            .map { ctx.resources.getResourceEntryName(it) }

    private fun unknownMark() = ctx.getString(R.string.massage_state_unknown)

    private fun unknownMarkShown(): Boolean =
        rule.onAllNodesWithText(unknownMark(), substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() ||
            looks(keyTag(BedCommand.MASSAGE_TOGGLE)).contains(unknownMark())

    @Test
    fun `AC-24 off - no timer light, ON-OFF key shows off, levels not lit`() {
        show(fromBed(bedOff()))
        assertEquals(listOf(false, false, false), litLeds())
        assertTrue(looks(keyTag(BedCommand.MASSAGE_TOGGLE)).contains(ctx.getString(R.string.massage_state_off)))
        assertTrue(!lit("level_head") && !lit("level_foot"), "levels lit while off")
    }

    @Test
    fun `AC-24 on 10, 20 and 30 - its LED only and the minutes left from strings_xml`() {
        val cases = listOf(Triple(577, 10, listOf(true, false, false)), Triple(1197, 20, listOf(false, true, false)), Triple(1796, 30, listOf(false, false, true)))
        for ((sec, timer, expected) in cases) {
            show(fromBed(bedOn(sec, timer)))
            assertEquals(expected, litLeds(), "LEDs at $timer min")
            val left = text("massage_timer_left")
            assertTrue(left.contains(timer.toString()), "minutes left '$left' should say $timer (from $sec s)")
            assertTrue(resourcesFormatting(left, timer).isNotEmpty(), "'$left' is not a strings.xml text formatted with $timer")
            if (timer == 20) rule.shot("ac24-massage-on-20")
        }
    }

    @Test
    fun `AC-24 at 30 the timer key says the next tap turns massage off`() {
        show(fromBed(bedOn(599, 10)))
        val at10 = looks(keyTag(BedCommand.MASSAGE_TIMER))
        show(fromBed(bedOn(1199, 20)))
        val at20 = looks(keyTag(BedCommand.MASSAGE_TIMER))
        show(fromBed(bedOn(1799, 30)))
        val at30 = looks(keyTag(BedCommand.MASSAGE_TIMER))
        assertNotEquals(at20, at30, "timer key looks the same at 20 and 30")
        assertNotEquals(at10, at30, "timer key looks the same at 10 and 30")
    }

    @Test
    fun `AC-24 head and foot levels are shown and lit only when above 0`() {
        for ((h, f) in listOf(0 to 1, 1 to 0, 2 to 3, 3 to 2)) {
            show(fromBed(bedOn(599, 10, head = h, foot = f)))
            assertTrue(text("level_head").contains(h.toString()), "head level $h: '${text("level_head")}'")
            assertTrue(text("level_foot").contains(f.toString()), "foot level $f: '${text("level_foot")}'")
            assertEquals(h > 0, lit("level_head"), "head $h lit")
            assertEquals(f > 0, lit("level_foot"), "foot $f lit")
        }
    }

    @Test
    fun `AC-27 the mode is shown as Modo N with no maximum`() {
        for (m in 1..5) {
            show(fromBed(bedOn(599, 10, mode = m)))
            val shown = text("level_mode")
            assertTrue(shown.contains("Modo $m"), "mode $m: '$shown'")
            assertTrue(!shown.contains(" de "), "mode $m claims a maximum: '$shown'")
        }
    }

    @Test
    fun `AC-24 the stale note shows only when stale`() {
        val noteShown = { rule.tagged("massage_source_note")["massage_source_note"]?.let { allText(it).isNotBlank() } == true }
        show(fromBed(bedOn(599, 10)))
        assertTrue(!noteShown(), "note with a fresh state")
        show(fromBed(bedOn(599, 10), stale = true))
        assertTrue(noteShown(), "no note while stale")
        rule.shot("ac24-massage-stale")
        show(fromBed(bedOff()))
        assertTrue(!noteShown(), "note with a fresh off state")
    }

    @Test
    fun `AC-24 the unknown mark shows only while nothing was ever received`() {
        show(MassageView(MassageStatus.UNKNOWN, fromBed = false))
        assertTrue(unknownMarkShown(), "nothing received: the ON-OFF key should show '${unknownMark()}'")
        for (v in listOf(fromBed(bedOn(599, 10)), fromBed(bedOff()), fromBed(bedOn(599, 10), stale = true), fromBed(bedOff(), stale = true))) {
            show(v)
            assertTrue(!unknownMarkShown(), "'${unknownMark()}' shown for $v")
        }
    }

    @Test
    fun `AC-32 a pending mode or level key shows the pending mark, never a guessed value`() {
        val pending = ctx.getString(R.string.massage_pending)
        show(fromBed(bedOn(599, 10, mode = 4, head = 1, foot = 1)).copy(pending = BedCommand.MASSAGE_MODE_NEXT))
        assertEquals(ctx.getString(R.string.massage_mode_pending), text("level_mode"))
        assertTrue(!text("level_mode").contains("5"), "guessed mode shown: ${text("level_mode")}")
        show(fromBed(bedOn(599, 10, head = 1)).copy(pending = BedCommand.MASSAGE_HEAD_UP))
        assertEquals(pending, text("level_head"))
        assertEquals(ctx.getString(R.string.massage_level, 1), text("level_foot"), "foot is not pending")
        show(fromBed(bedOn(599, 10, head = 1, foot = 3)))
        assertEquals(ctx.getString(R.string.massage_level, 3), text("level_foot"), "the bed value once it answers")
    }

    @Test
    fun `B3 AC-33 the lounge key reads Lounge`() {
        show(fromBed(bedOff()))
        assertEquals("Lounge", allText(node(keyTag(BedCommand.LOUNGE))).trim())
    }

    @Test
    // Spec 013 AC-52: the labels show percent of the measured range (raw head 1974 = 50 %, raw foot 1104 = 50 %, spec 015).
    fun `AC-36 AC-52 head and foot positions are shown as percent, a dash when unknown`() {
        show(fromBed(bedOff()))
        assertEquals(ctx.getString(R.string.pos_head_unknown), text("pos_head"))
        assertEquals(ctx.getString(R.string.pos_foot_unknown), text("pos_foot"))
        ui = ui.copy(positions = bed.core.BedPositions(1974, 1104)) // half-way: head 3948/2, foot 12 + 2183/2 (spec 015 AC-65)
        rule.waitForIdle()
        assertEquals(ctx.getString(R.string.pos_head, 50), text("pos_head"))
        assertEquals(ctx.getString(R.string.pos_foot, 50), text("pos_foot"))
    }

    @Test
    fun `A-1 the cap message says 60 seconds (owner, spec 009)`() {
        assertTrue("60" in ctx.getString(R.string.msg_cap), ctx.getString(R.string.msg_cap))
    }
}
