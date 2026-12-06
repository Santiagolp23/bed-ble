package bed.core

import bed.core.BedCommand.HEAD_UP
import bed.core.TouchAction.CANCEL
import bed.core.TouchAction.DOWN
import bed.core.TouchAction.MOVE
import bed.core.TouchAction.POINTER_DOWN
import bed.core.TouchAction.POINTER_UP
import bed.core.TouchAction.UP
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * AC-48 / AC-49 (spec 011 round 2). Hub v0.1.59 c1b: DOWN on Subir cabeza, `input tap` on PARAR (a second DOWN with
 * the same pointer id 0), UP: the app never heard the hold end and sent HEAD_UP for 58 s with no finger on screen.
 * [TouchGuard] sees the raw window stream, so the hold ends on whatever reached the window.
 */
class TouchGuardTest {
    private val ends = mutableListOf<Pair<BedCommand, String>>()
    private val guard = TouchGuard { cmd, why -> ends += cmd to why }

    /** A finger on the key, then the press binds the hold to it (what the app does). */
    private fun held(): TouchToken {
        guard.onTouch(DOWN, 0)
        val t = guard.current()!!
        assertTrue(guard.bind(HEAD_UP, t))
        return t
    }

    @Test
    fun `AC-48 c1b - a second DOWN with the same pointer id ends the hold`() {
        held()
        guard.onTouch(MOVE, 0)
        guard.onTouch(DOWN, 0) // input tap on PARAR
        assertEquals(listOf(HEAD_UP to "new-down"), ends)
        assertFalse(guard.stillHeld(HEAD_UP))
        guard.onTouch(UP, 0) // the tap's UP, then the stray UP: nothing more
        guard.onTouch(UP, 0)
        assertEquals(1, ends.size)
    }

    @Test
    fun `AC-48 ACTION_CANCEL ends the hold`() {
        held()
        guard.onTouch(CANCEL, 0)
        assertEquals(listOf(HEAD_UP to "cancel"), ends)
        assertFalse(guard.stillHeld(HEAD_UP))
    }

    @Test
    fun `AC-48 a second finger anywhere ends the hold`() {
        held()
        guard.onTouch(POINTER_DOWN, 1)
        assertEquals(listOf(HEAD_UP to "new-down"), ends)
    }

    @Test
    fun `AC-48 the held finger's lift is a clean end`() {
        held()
        guard.onTouch(UP, 0)
        assertEquals(listOf(HEAD_UP to "up"), ends)
    }

    @Test
    fun `AC-48 another finger lifting does not end the hold, the held one lifting does`() {
        guard.onTouch(DOWN, 1)
        guard.onTouch(POINTER_DOWN, 0)
        assertTrue(guard.bind(HEAD_UP, guard.current()!!))
        guard.onTouch(POINTER_UP, 1)
        assertEquals(emptyList(), ends)
        assertTrue(guard.stillHeld(HEAD_UP))
        guard.onTouch(POINTER_UP, 0)
        assertEquals(listOf(HEAD_UP to "up"), ends)
    }

    @Test
    fun `AC-48 moves keep the hold`() {
        held()
        repeat(50) { guard.onTouch(MOVE, 0) }
        assertEquals(emptyList(), ends)
        assertTrue(guard.stillHeld(HEAD_UP))
    }

    @Test
    fun `AC-48 nothing bound - raw events report no end`() {
        guard.onTouch(DOWN, 0)
        guard.onTouch(CANCEL, 0)
        guard.onTouch(DOWN, 0)
        guard.onTouch(UP, 0)
        assertEquals(emptyList(), ends)
    }

    @Test
    fun `AC-48 a hold whose gesture already ended cannot bind`() {
        guard.onTouch(DOWN, 0)
        val t = guard.current()!!
        guard.onTouch(DOWN, 0) // new gesture, same id
        assertFalse(guard.bind(HEAD_UP, t))
        assertFalse(guard.bind(HEAD_UP, null))
        assertFalse(guard.stillHeld(HEAD_UP))
    }

    @Test
    fun `AC-48 no pointer down - current is null`() {
        assertNull(guard.current())
        guard.onTouch(DOWN, 0)
        guard.onTouch(UP, 0)
        assertNull(guard.current())
    }

    @Test
    fun `AC-49 stillHeld only for the bound key, and not after unbind`() {
        held()
        assertTrue(guard.stillHeld(HEAD_UP))
        assertFalse(guard.stillHeld(BedCommand.HEAD_DOWN))
        guard.unbind()
        assertFalse(guard.stillHeld(HEAD_UP))
        guard.onTouch(CANCEL, 0)
        assertEquals(emptyList(), ends)
    }

    /** AC-49 with the controller: c1b as the app wires it, but the window event is lost; the 300 ms tick stops it. */
    @Test
    fun `AC-49 watchdog - pointer gone stops on the next tick with no motor frame`() {
        val rig = Rig()
        val g = TouchGuard { _, _ -> } // ends not acted on: only the watchdog is left
        val ctl = BedController(rig.sink, rig.sched, mayContinue = { g.stillHeld(HEAD_UP) })
        g.onTouch(DOWN, 0)
        assertTrue(g.bind(HEAD_UP, g.current()))
        ctl.press(HEAD_UP)
        rig.sched.advanceTo(400)
        g.onTouch(DOWN, 0) // the tap reached the window; nobody listened
        val cutAt = rig.sched.now()
        rig.sched.advanceTo(5_000)
        val after = rig.sink.sentAfter(cutAt)
        assertEquals(listOf(600L to BedCommand.STOP.hex.lowercase()), after, "frames after the cut: $after")
        assertNull(ctl.active)
    }

    @Test
    fun `AC-49 a press with no finger down sends no motor frame`() {
        val rig = Rig()
        val g = TouchGuard { _, _ -> }
        val ctl = BedController(rig.sink, rig.sched, mayContinue = { g.stillHeld(HEAD_UP) })
        assertFalse(g.bind(HEAD_UP, g.current()))
        ctl.press(HEAD_UP)
        rig.sched.advanceTo(2_000)
        assertEquals(listOf(BedCommand.STOP.hex.lowercase()), rig.sink.sent().map { it.second })
    }
}
