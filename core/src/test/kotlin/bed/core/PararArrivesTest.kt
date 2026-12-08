package bed.core

import bed.core.BedCommand.FLAT
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.LIGHT
import bed.core.BedCommand.MASSAGE_TOGGLE
import bed.core.BedCommand.STOP
import bed.core.BedCommand.ZERO_G
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** H-5, AC-89, AC-90, AC-92 (spec 019): PARAR with no connection is remembered, said, and sent on reconnecting. */
class PararArrivesTest {
    private val rig = RemoteRig()

    /** Link lost at 500, PARAR at 1000. */
    private fun RemoteRig.lostThenParar() {
        at(500) { drop() }
        parar(1_000)
    }

    /** Gravedad cero at 0.1 s (head 0 -> 30, 7.5 s); the link is gone from 1 s to 3 s; PARAR at [pararAt]. */
    private fun headAt4sAnd10s(pararAt: Long): Pair<Double, Double> {
        val r = RemoteRig()
        val bed = r.withBed()
        r.at(0) { down(0, ZERO_G) }
        r.at(100) { up(0) }
        r.at(1_000) { drop() }
        r.at(pararAt) { down(0, STOP) }
        r.at(pararAt + 100) { up(0) }
        r.at(3_000) { reconnect() }
        r.run(4_000)
        val at4 = bed.head
        r.run(10_000)
        return at4 to bed.head
    }

    @Test
    fun `H-5 AC-89 control, PARAR after the reconnection stops a travelling preset`() {
        val (head4, head10) = headAt4sAnd10s(pararAt = 3_500)
        assertTrue(head4 > 0, "the preset was travelling")
        assertEquals(head4, head10, 0.01)
    }

    @Test
    fun `H-5 AC-89 PARAR touched with no connection stops a travelling preset once reconnected`() {
        val (head4, head10) = headAt4sAnd10s(pararAt = 2_000)
        assertTrue(head4 > 0, "the preset was travelling")
        assertEquals(head4, head10, 0.01, "PARAR at 2 s, reconnected at 3 s, head still moving after 4 s")
    }

    @Test
    fun `AC-89 with no connection the message shows at once`() {
        rig.lostThenParar()
        rig.run(1_500)
        assertEquals(listOf(1_000L to true), rig.notArrived)
        assertTrue(rig.remote.pararPending, "pending")
        assertTrue(rig.remote.busy, "busy while pending")
    }

    @Test
    fun `AC-89 after reconnecting the PARAR sequence is all that is sent`() {
        rig.lostThenParar()
        rig.at(3_000) { reconnect(); query() }
        rig.at(8_000) { query() }
        rig.run(30_000)
        assertEquals(sequence(3_000), rig.sentFrom(500).filter { it.second != Frames.STATUS_QUERY })
        assertEquals(sequence(3_000).take(2), rig.sentFrom(500).take(2), "first thing sent")
        assertFalse(rig.remote.pararPending, "arrived")
        assertFalse(rig.remote.busy, "not busy once it arrived")
    }

    @Test
    fun `AC-89 the app just opened and not connected yet`() {
        val opened = RemoteRig(connected = false)
        opened.parar(100)
        opened.at(2_000) { reconnect() }
        opened.run(1_000)
        assertEquals(listOf(100L to true), opened.notArrived)
        assertEquals(sequence(2_000), opened.run(30_000).sent)
    }

    @Test
    fun `AC-89 once it arrived, a later reconnection does not send it again`() {
        rig.lostThenParar()
        rig.at(2_000) { reconnect() }
        rig.at(4_000) { drop() }
        rig.at(5_000) { reconnect() }
        assertEquals(sequence(2_000), rig.run(30_000).sentFrom(500))
    }

    @Test
    fun `AC-89 a PARAR that arrived at the first try is not sent on reconnecting`() {
        rig.parar(1_000)
        rig.at(2_000) { drop() }
        rig.at(3_000) { reconnect() }
        assertEquals(sequence(1_000), rig.run(30_000).sent)
    }

    // --- the link drops before the whole sequence was accepted ---------------------------------------------------

    @Test
    fun `H-5 AC-89 link lost between STOP and massage-off, it starts again from the first STOP`() {
        var cut = false
        rig.onWrite = { hex ->
            if (hex == STOP_HEX && !cut) {
                cut = true
                rig.ready = false // the link dies right after this frame; the BLE thread is told next
                rig.drop()
            }
        }
        rig.parar(1_000)
        rig.at(3_000) { reconnect() }
        assertEquals(listOf(1_000L to STOP_HEX) + sequence(3_000), rig.run(30_000).sent)
        assertEquals(listOf(1_000L to true, 3_105L to false), rig.notArrived)
    }

    @Test
    fun `H-5 AC-89 link lost before the closing STOP, it starts again from the first STOP, as often as needed`() {
        rig.parar(1_000)
        rig.at(1_050) { drop() }
        rig.at(3_000) { reconnect() }
        rig.at(3_050) { drop() }
        rig.at(5_000) { reconnect() }
        rig.run(30_000)
        assertEquals(sequence(1_000).take(2) + sequence(3_000).take(2) + sequence(5_000), rig.sent)
        assertEquals(listOf(1_050L to true, 5_105L to false), rig.notArrived)
    }

    @Test
    fun `H-5 AC-89 link lost while massage-off is being refused, it starts again from the first STOP`() {
        rig.refuseIf = { it == OFF_HEX && rig.looper.now() < 2_500 }
        rig.parar(1_000)
        rig.at(2_000) { drop() }
        rig.at(3_000) { reconnect() }
        assertEquals(listOf(1_000L to STOP_HEX) + sequence(3_000), rig.run(30_000).sent)
    }

    // --- other touches while it is pending -----------------------------------------------------------------------

    @Test
    fun `AC-90 with no connection other touches neither cancel it nor do anything`() {
        val wrong = TOUCHES_AND_STOPS.associate { touch ->
            val r = RemoteRig()
            r.lostThenParar()
            touch.go(r, 1_500)
            r.at(3_000) { reconnect() }
            touch.name to r.run(30_000).sentFrom(500)
        }.filterValues { it != sequence(3_000) }
        assertEquals(emptyMap(), wrong)
    }

    @Test
    fun `AC-90 a key touched in the same instant as the reconnection does nothing`() {
        val wrong = TOUCHES.associate { touch ->
            val r = RemoteRig()
            r.lostThenParar()
            touch.go(r, 3_000)
            r.at(3_000) { reconnect() }
            touch.name to r.run(30_000).sentFrom(500)
        }.filterValues { it != sequence(3_000) }
        assertEquals(emptyMap(), wrong)
    }

    @Test
    fun `AC-90 a fresh key after it arrived works`() {
        for (key in listOf(HEAD_UP, FLAT, MASSAGE_TOGGLE, LIGHT)) {
            val r = RemoteRig()
            r.lostThenParar()
            r.at(1_500) { down(0, key) } // dropped, and its finger stays
            r.at(3_000) { reconnect() }
            r.at(4_000) { up(0) }
            r.at(5_000) { down(0, key) }
            r.at(5_100) { up(0) }
            r.run(30_000)
            assertEquals(sequence(3_000), r.sentFrom(500).take(3), key.name)
            assertEquals(key.lower(), r.sentFrom(5_000).firstOrNull()?.second, "${key.name} touched again")
        }
    }

    @Test
    fun `AC-90 a fresh key before the closing STOP works after a reconnection, STOP first`() {
        rig.lostThenParar()
        rig.at(3_000) { reconnect() }
        rig.at(3_050) { down(0, HEAD_UP) }
        rig.at(3_150) { up(0) }
        val expected = listOf(3_000L to STOP_HEX, 3_000L to OFF_HEX, 3_050L to STOP_HEX, 3_050L to HEAD_UP.lower(), 3_150L to STOP_HEX)
        assertEquals(expected, rig.run(30_000).sentFrom(500))
    }

    @Test
    fun `AC-90 PARAR again counts its 10 s from the new touch`() {
        fun sent(reconnectAt: Long): List<Pair<Long, String>> {
            val r = RemoteRig()
            r.lostThenParar()
            r.parar(9_000)
            r.at(reconnectAt) { reconnect() }
            return r.run(60_000).sentFrom(500)
        }
        assertEquals(sequence(18_000), sent(18_000), "17 s after the first touch, 9 s after the second")
        assertEquals(emptyList(), sent(19_000), "10 s after the second touch")
    }

    // --- the message ---------------------------------------------------------------------------------------------

    @Test
    fun `AC-92 the message goes away when PARAR arrives, all three frames`() {
        rig.lostThenParar()
        rig.at(3_000) { reconnect() }
        rig.run(30_000)
        assertEquals(listOf(1_000L to true, 3_105L to false), rig.notArrived)
    }

    @Test
    fun `AC-92 the message goes away when a second PARAR arrives after the first expired`() {
        val r = expired()
        r.parar(13_000)
        r.run(30_000)
        assertEquals(listOf(1_000L to true, 13_105L to false), r.notArrived)
    }

    /** PARAR at 1 s with no connection; reconnected at 12 s, too late. */
    private fun expired() = RemoteRig().apply {
        lostThenParar()
        at(12_000) { reconnect() }
    }

    @Test
    fun `AC-92 a key that Bluetooth takes after it expired clears the message`() {
        for (key in listOf(HEAD_UP, FLAT, MASSAGE_TOGGLE, LIGHT)) {
            val r = expired()
            r.at(13_000) { down(0, key) }
            r.at(13_100) { up(0) }
            r.run(12_900)
            assertEquals(listOf(1_000L to true), r.notArrived, "$key: reconnecting alone does not clear it")
            r.run(30_000)
            val first = r.sentFrom(13_000).first { it.second == key.lower() }.first
            assertEquals(listOf(1_000L to true, first to false), r.notArrived, key.name)
        }
    }

    @Test
    fun `AC-92 a key accepted at a later try clears the message then`() {
        val r = expired()
        r.at(13_000) { refuseUntil = 13_040; down(0, HEAD_UP) }
        r.at(13_500) { up(0) }
        r.run(30_000)
        assertEquals(listOf(1_000L to true, 13_045L to false), r.notArrived)
    }

    @Test
    fun `AC-92 a key refused or dropped, or a stop, does not clear the message`() {
        val notSent = listOf(
            UiStop("refused motor") { at(12_900) { refuseUntil = 15_000 }; at(13_000) { down(0, HEAD_UP) }; at(14_000) { up(0) } },
            UiStop("refused massage") { at(12_900) { refuseUntil = 15_000 }; at(13_000) { down(0, MASSAGE_TOGGLE) } },
            UiStop("refused preset") { at(12_900) { refuseUntil = 15_000; down(0, FLAT) }; at(13_000) { up(0) } },
            UiStop("not connected") { at(11_500) { down(0, HEAD_UP) }; at(11_600) { up(0) } },
            UiStop("finger down since before reconnecting") { at(11_500) { down(0, FLAT) }; at(13_000) { up(0) } },
            UiStop("stop(focus)") { at(13_000) { remote.stop("focus") } },
        )
        val wrong = notSent.associate { it.name to expired().apply { it.go(this, 0) }.run(30_000).notArrived }
            .filterValues { it != listOf(1_000L to true) }
        assertEquals(emptyMap(), wrong)
    }
}
