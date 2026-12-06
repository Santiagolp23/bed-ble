package bed.core

import bed.core.BedCommand.FOOT_DOWN
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.TILT_UP
import bed.core.TouchAction.CANCEL
import bed.core.TouchAction.DOWN
import bed.core.TouchAction.MOVE
import bed.core.TouchAction.POINTER_DOWN
import bed.core.TouchAction.POINTER_UP
import bed.core.TouchAction.UP
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Spec 013 AC-57 / AC-58 / AC-59 / A-32: [TouchGuard] with two motor keys held by two fingers of one gesture.
 * A second finger on a motor key keeps the first hold; anywhere else it ends every hold; a third finger ends all.
 */
class MultiTouchGuardTest {
    private val ends = mutableListOf<Pair<BedCommand, String>>()
    private val guard = TouchGuard { cmd, why -> ends += cmd to why }

    /** Finger 0 on HEAD_UP, bound. */
    private fun one() {
        guard.onTouch(DOWN, 0, onMotorKey = true)
        assertTrue(guard.bind(HEAD_UP, guard.current()))
    }

    /** Finger 0 on HEAD_UP and finger 1 on FOOT_DOWN, both bound. */
    private fun two() {
        one()
        guard.onTouch(POINTER_DOWN, 1, onMotorKey = true)
        assertTrue(guard.bind(FOOT_DOWN, guard.current(), alongside = true), "second key alongside the first")
    }

    @Test
    fun `AC-57 a second finger on a motor key does not end the first hold`() {
        one()
        guard.onTouch(POINTER_DOWN, 1, onMotorKey = true)
        assertEquals(emptyList(), ends)
        assertEquals(setOf(HEAD_UP), guard.held())
        assertTrue(guard.stillHeld(HEAD_UP))
    }

    @Test
    fun `AC-57 two keys bound alongside are both held`() {
        two()
        assertEquals(emptyList(), ends)
        assertEquals(setOf(HEAD_UP, FOOT_DOWN), guard.held())
        assertTrue(guard.stillHeld(HEAD_UP))
        assertTrue(guard.stillHeld(FOOT_DOWN))
        assertTrue(guard.bound)
    }

    @Test
    fun `AC-57 a second finger outside every motor key ends the hold as new-down`() {
        one()
        guard.onTouch(POINTER_DOWN, 1) // PARAR, a preset, empty space: onMotorKey defaults to false
        assertEquals(listOf(HEAD_UP to "new-down"), ends)
        assertEquals(emptySet(), guard.held())
        guard.onTouch(POINTER_UP, 1)
        guard.onTouch(UP, 0)
        assertEquals(1, ends.size, "ended once")
    }

    @Test
    fun `AC-57 bind without alongside replaces the bound hold, as today`() {
        one()
        guard.onTouch(POINTER_DOWN, 1, onMotorKey = true)
        assertTrue(guard.bind(FOOT_DOWN, guard.current()))
        assertEquals(setOf(FOOT_DOWN), guard.held())
    }

    @Test
    fun `AC-58 A-32 a third finger on a motor key ends both holds as third-finger`() {
        two()
        guard.onTouch(POINTER_DOWN, 2, onMotorKey = true)
        assertEquals(setOf(HEAD_UP to "third-finger", FOOT_DOWN to "third-finger"), ends.toSet())
        assertEquals(2, ends.size)
        assertEquals(emptySet(), guard.held())
    }

    @Test
    fun `AC-58 A-32 a third finger outside the keys also ends both holds`() {
        two()
        guard.onTouch(POINTER_DOWN, 2)
        assertEquals(setOf(HEAD_UP to "third-finger", FOOT_DOWN to "third-finger"), ends.toSet())
        assertEquals(2, ends.size)
    }

    @Test
    fun `AC-58 a third finger ends a single bound hold too, while the second finger has not bound yet`() {
        one()
        guard.onTouch(POINTER_DOWN, 1, onMotorKey = true)
        guard.onTouch(POINTER_DOWN, 2, onMotorKey = true)
        assertEquals(listOf(HEAD_UP to "third-finger"), ends)
    }

    @Test
    fun `AC-58 bind refuses while three or more fingers are down`() {
        two()
        guard.onTouch(POINTER_DOWN, 2, onMotorKey = true)
        val third = guard.current()
        assertFalse(guard.bind(TILT_UP, third, alongside = true))
        assertFalse(guard.bind(TILT_UP, third))
        assertEquals(emptySet(), guard.held())
        guard.onTouch(POINTER_DOWN, 3, onMotorKey = true)
        assertFalse(guard.bind(TILT_UP, guard.current(), alongside = true))
        assertEquals(2, ends.size, "nothing more to end")
    }

    @Test
    fun `AC-56 lifting one of two fingers ends only its hold as up`() {
        two()
        guard.onTouch(POINTER_UP, 1)
        assertEquals(listOf(FOOT_DOWN to "up"), ends)
        assertEquals(setOf(HEAD_UP), guard.held())
        guard.onTouch(UP, 0)
        assertEquals(listOf(FOOT_DOWN to "up", HEAD_UP to "up"), ends)
        assertEquals(emptySet(), guard.held())
    }

    @Test
    fun `AC-56 lifting the first finger keeps the second hold`() {
        two()
        guard.onTouch(POINTER_UP, 0)
        assertEquals(listOf(HEAD_UP to "up"), ends)
        assertEquals(setOf(FOOT_DOWN), guard.held())
        repeat(10) { guard.onTouch(MOVE, 1) }
        assertTrue(guard.stillHeld(FOOT_DOWN))
    }

    @Test
    fun `AC-59 ACTION_CANCEL ends both holds once each`() {
        two()
        guard.onTouch(CANCEL, 0)
        assertEquals(setOf(HEAD_UP to "cancel", FOOT_DOWN to "cancel"), ends.toSet())
        assertEquals(2, ends.size)
        guard.onTouch(UP, 0)
        assertEquals(2, ends.size)
    }

    @Test
    fun `AC-59 a new gesture DOWN ends both holds`() {
        two()
        guard.onTouch(DOWN, 0)
        assertEquals(setOf(HEAD_UP to "new-down", FOOT_DOWN to "new-down"), ends.toSet())
        assertEquals(2, ends.size)
    }

    @Test
    fun `AC-59 held drops a key whose finger is gone, even with no end listened to`() {
        two()
        guard.onTouch(POINTER_UP, 1)
        assertFalse(guard.stillHeld(FOOT_DOWN))
        assertFalse(FOOT_DOWN in guard.held())
    }

    @Test
    fun `AC-57 unbind of one key leaves the other bound`() {
        two()
        guard.unbind(FOOT_DOWN)
        assertEquals(setOf(HEAD_UP), guard.held())
        guard.onTouch(POINTER_UP, 1)
        assertEquals(emptyList(), ends, "an unbound key reports no end")
        guard.unbind()
        assertEquals(emptySet(), guard.held())
    }
}
