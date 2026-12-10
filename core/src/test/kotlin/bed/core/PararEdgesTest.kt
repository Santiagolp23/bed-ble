package bed.core

import bed.core.BedCommand.FLAT
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.LIGHT
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Spec 019, the corners Pitest showed unwatched. */
class PararEdgesTest {
    @Test
    fun `H-9 AC-91 accepted just before the 10 s, the closing STOP goes out early, inside them`() {
        for (ms in listOf(9_890L, 9_895L, 9_950L, 9_999L)) {
            val r = RemoteRig()
            r.at(500) { drop() }
            r.parar(1_000)
            r.at(1_000 + ms) { reconnect() }
            val closing = minOf(1_000 + ms + 105, 10_999)
            assertEquals(listOf(1_000 + ms to STOP_HEX, 1_000 + ms to OFF_HEX, closing to STOP_HEX), r.run(60_000).sentFrom(500), "$ms ms")
            assertEquals(listOf(true, false), r.notArrived.map { it.second }, "$ms ms: it arrived")
        }
    }

    /** Touched while PARAR insisted; it expires, Bluetooth works again, and only then the finger lifts. */
    @Test
    fun `AC-90 a preset or the light under a finger when PARAR expires does nothing on lift`() {
        for (key in listOf(FLAT, LIGHT)) {
            val r = RemoteRig()
            r.refuseUntil = 12_000
            r.parar(1_000)
            r.at(5_000) { down(0, key) }
            r.at(13_000) { up(0) }
            assertEquals(emptyList(), r.run(20_000).sent, key.name)
        }
    }

    @Test
    fun `AC-91 with no connection it stops being pending at 10 s, not before`() {
        val r = RemoteRig()
        r.at(500) { drop() }
        r.parar(1_000)
        r.run(10_999)
        assertTrue(r.remote.pararPending && r.remote.busy)
        r.run(11_000)
        assertFalse(r.remote.pararPending || r.remote.busy)
    }

    @Test
    fun `AC-93 losing the link with no PARAR pending says nothing`() {
        val r = RemoteRig()
        r.at(100) { drop() }
        r.at(500) { reconnect() }
        r.run(2_000)
        assertEquals(emptyList(), r.notArrived)
        assertEquals(emptyList(), r.sent)
    }

    /** A key PARAR already dropped must not cut short the 105 ms the bed gets to read all-massage-off. */
    @Test
    fun `AC-93 a key dropped by PARAR does not hurry its closing STOP`() {
        val r = RemoteRig()
        r.busyWithLight()
        r.at(20) { down(0, HEAD_UP) }
        r.parar(30)
        r.run(5_000)
        val off = r.sent.first { it.second == OFF_HEX }.first
        assertEquals(listOf(off + 105 to STOP_HEX), r.sentFrom(off + 1))
    }
}
