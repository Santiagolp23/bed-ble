package bed.core

import bed.core.BedCommand.MASSAGE_FOOT_DOWN
import bed.core.BedCommand.MASSAGE_FOOT_UP
import bed.core.BedCommand.MASSAGE_HEAD_DOWN
import bed.core.BedCommand.MASSAGE_HEAD_UP
import bed.core.BedCommand.MASSAGE_MODE_NEXT
import bed.core.BedCommand.MASSAGE_MODE_PREV
import bed.core.BedCommand.MASSAGE_TIMER
import bed.core.BedCommand.MASSAGE_TOGGLE
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** AC-11: the app-side massage model tracks only what we sent. */
class MassageModelTest {
    private val otherMassageKeys = listOf(
        MASSAGE_TIMER, MASSAGE_HEAD_UP, MASSAGE_HEAD_DOWN, MASSAGE_FOOT_UP, MASSAGE_FOOT_DOWN,
        MASSAGE_MODE_NEXT, MASSAGE_MODE_PREV,
    )

    private fun offModel() = MassageModel().apply { onMassageOff() }

    @Test
    fun `AC-11 a new model is unknown and not known off`() {
        val m = MassageModel()
        assertNull(m.on)
        assertFalse(m.knownOff)
    }

    @Test
    fun `AC-11 ALL_MASSAGE_OFF makes it off`() {
        val m = offModel()
        assertEquals(false, m.on)
        assertTrue(m.knownOff)
    }

    @Test
    fun `AC-11 MASSAGE_TOGGLE flips a known value`() {
        val m = offModel()
        m.onSent(MASSAGE_TOGGLE)
        assertEquals(true, m.on)
        assertFalse(m.knownOff)
        m.onSent(MASSAGE_TOGGLE)
        assertEquals(false, m.on)
        assertTrue(m.knownOff)
    }

    @Test
    fun `AC-11 MASSAGE_TOGGLE leaves unknown unknown`() {
        val m = MassageModel()
        m.onSent(MASSAGE_TOGGLE)
        assertNull(m.on)
        m.onSent(MASSAGE_TOGGLE)
        assertNull(m.on)
        assertFalse(m.knownOff)
    }

    @Test
    fun `AC-11 every other massage key makes it unknown`() {
        for (cmd in otherMassageKeys) {
            for (start in listOf(false, true)) {
                val m = offModel()
                if (start) m.onSent(MASSAGE_TOGGLE)
                m.onSent(cmd)
                assertNull(m.on, "$cmd from on=$start")
                assertFalse(m.knownOff, "$cmd from on=$start")
            }
        }
    }

    @Test
    fun `AC-11 knownOff is true only when on is false`() {
        val m = MassageModel()
        val ops = listOf<() -> Unit>(
            { m.onMassageOff() }, { m.onSent(MASSAGE_TOGGLE) }, { m.onSent(MASSAGE_TIMER) },
            { m.reset() }, { m.onSent(MASSAGE_TOGGLE) }, { m.onMassageOff() }, { m.onSent(MASSAGE_MODE_NEXT) },
        )
        for (op in ops) {
            op()
            assertEquals(m.on == false, m.knownOff, "on=${m.on}")
        }
    }

    @Test
    fun `AC-11 reset on a new connection makes it unknown`() {
        val m = offModel()
        m.reset()
        assertNull(m.on)
        assertFalse(m.knownOff)
        m.onMassageOff()
        m.onSent(MASSAGE_TOGGLE)
        m.reset()
        assertNull(m.on)
    }

    @Test
    fun `A-7 STOP and other non-massage keys leave the massage model as it was`() {
        val nonMassage = BedCommand.entries.filter { !it.name.startsWith("MASSAGE") }
        for (cmd in nonMassage) {
            val m = offModel()
            m.onSent(cmd)
            assertEquals(false, m.on, cmd.name)
        }
    }
}
