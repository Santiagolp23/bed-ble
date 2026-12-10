package bed.core

import bed.core.BedCommand.FLAT
import bed.core.BedCommand.FOOT_UP
import bed.core.BedCommand.HEAD_UP
import bed.core.BedCommand.MASSAGE_TOGGLE
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** H-9, AC-91 (spec 019): a remembered PARAR expires 10 s after the touch, and it only ever stops. */
class PararExpiresTest {
    /** Link lost at 500, PARAR at 1000, link back [ms] after the touch. */
    private fun reconnected(ms: Long) = RemoteRig().apply {
        at(500) { drop() }
        parar(1_000)
        at(1_000 + ms) { reconnect() }
    }

    @Test
    fun `H-9 AC-91 reconnected 9999 ms after the touch it is sent`() {
        val sent = reconnected(9_999).run(60_000).sentFrom(500)
        assertEquals(sequence(10_999).take(2), sent.take(2)) // whether the closing STOP, past the 10 s, goes out is open
    }

    @Test
    fun `H-9 AC-91 reconnected 10 s after the touch or later nothing is ever sent`() {
        for (ms in listOf(10_000L, 10_001L, 10_105L, 15_000L, 60_000L)) {
            val r = reconnected(ms)
            assertEquals(emptyList(), r.run(120_000).sentFrom(500), "$ms ms")
            assertEquals(listOf(1_000L to true), r.notArrived, "$ms ms: the message stays")
            assertFalse(r.remote.pararPending, "$ms ms")
            assertFalse(r.remote.busy, "$ms ms")
        }
    }

    @Test
    fun `H-9 AC-91 an expired PARAR does not stop what a key started later`() {
        val r = reconnected(12_000)
        val bed = r.withBed()
        r.at(14_000) { down(0, BedCommand.TV_PC) }
        r.at(14_100) { up(0) }
        r.run(40_000)
        assertEquals(70.0, bed.head, 0.01, "the preset arrives")
    }

    /** Tries come every 15 ms; the touch is at 15 different moments so that the 10 s fall at any point between two. */
    @Test
    fun `H-9 AC-91 a write being refused over the 10 s is not written after them`() {
        for (touch in 1_000L..1_014L) for (free in listOf(10_000L, 10_001L, 10_010L, 10_040L)) {
            val r = RemoteRig()
            val tried = mutableListOf<Long>()
            r.onAttempt = { _, _ -> tried += r.looper.now() }
            r.at(touch) { refuseUntil = touch + free }
            r.parar(touch)
            r.run(30_000)
            assertEquals(emptyList(), r.sent, "touch $touch, free $free ms later")
            assertTrue(tried.last() in touch + 9_850 until touch + 10_000, "touch $touch: last try ${tried.last()}")
            assertEquals(listOf(true), r.notArrived.map { it.second }, "touch $touch: it says so")
        }
    }

    @Test
    fun `H-9 AC-91 massage-off refused over the 10 s is not written after them`() {
        val r = RemoteRig()
        r.refuseIf = { it == OFF_HEX && r.looper.now() < 11_000 }
        r.parar(1_000)
        assertEquals(listOf(1_000L to STOP_HEX), r.run(30_000).sent)
        assertEquals(listOf(true), r.notArrived.map { it.second })
    }

    // --- phone asleep: the 10 s go on, the looper's clock does not -------------------------------------------------

    @Test
    fun `H-9 AC-91 phone sleep counts, with no connection`() {
        for ((slept, expected) in listOf(8_000L to sequence(2_100), 8_900L to emptyList(), 60_000L to emptyList())) {
            val r = reconnected(1_100)
            r.at(2_000) { elapsedAhead = slept } // 1000 ms after the touch; reconnected at 1100
            assertEquals(expected, r.run(30_000).sentFrom(500), "slept $slept ms")
        }
    }

    @Test
    fun `H-9 AC-91 phone sleep counts, with Bluetooth busy`() {
        val r = RemoteRig()
        r.at(1_000) { refuseUntil = 3_000 }
        r.parar(1_000)
        r.at(2_000) { elapsedAhead = 9_000 }
        r.run(30_000)
        assertEquals(emptyList(), r.sent)
        assertEquals(listOf(true), r.notArrived.map { it.second })
        assertFalse(r.remote.pararPending)
    }

    // --- it only stops -------------------------------------------------------------------------------------------

    /** What was going on when PARAR was touched at 1000 ms with finger 1. */
    private val states = listOf(
        UiStop("idle") { },
        UiStop("motor held") { at(400) { down(0, HEAD_UP) }; at(5_000) { up(0) } },
        UiStop("two motors held") {
            at(300) { down(0, HEAD_UP) }
            at(400) { down(2, FOOT_UP) }
            at(5_000) { up(0) }
            at(5_100) { up(2) }
        },
        UiStop("preset travelling") { at(300) { down(0, FLAT) }; at(400) { up(0) } },
        UiStop("preset before its STOP") { at(300) { down(0, FLAT) }; at(950) { up(0) } },
        UiStop("preset under a finger") { at(400) { down(0, FLAT) }; at(5_000) { up(0) } },
        UiStop("massage on") { at(300) { down(0, MASSAGE_TOGGLE) }; at(400) { up(0) } },
        UiStop("massage key just touched") { at(999) { down(0, MASSAGE_TOGGLE) }; at(5_000) { up(0) } },
        UiStop("motor key just touched") { at(999) { down(0, HEAD_UP) }; at(5_000) { up(0) } },
        UiStop("screen off") { at(900) { screenOn = false } },
    )

    @Test
    fun `H-9 AC-91 a pending PARAR sends STOP and massage-off and nothing else, whatever was going on`() {
        val faults = listOf(
            UiStop("no connection") { at(990) { drop() }; at(3_000) { reconnect() } },
            UiStop("busy") { at(990) { refuseUntil = 3_000 } },
            UiStop("dropped right after") { at(1_000) { drop() }; at(3_000) { reconnect() } },
        )
        for (state in states) for (fault in faults) {
            val r = RemoteRig()
            state.go(r, 0)
            fault.go(r, 0)
            r.parar(1_000)
            val sent = r.run(30_000).sentFrom(1_000).map { it.second }
            val name = "${state.name}, ${fault.name}: $sent"
            assertEquals(emptyList(), sent.filter { it != STOP_HEX && it != OFF_HEX }, name)
            assertEquals(listOf(STOP_HEX, OFF_HEX, STOP_HEX), sent.takeLast(3), name)
        }
    }

    // --- background ----------------------------------------------------------------------------------------------

    /** The app leaves the screen and lets go of the link, as BedViewModel.onBackground does; back at [back]. */
    private fun RemoteRig.background(from: Long, back: Long) {
        at(from) {
            remote.stop("pause")
            remote.dropPresses()
            looper.post {
                remote.stopMotion()
                ready = false
                remote.onConnected(false)
            }
        }
        at(back) { reconnect() }
    }

    @Test
    fun `AC-91 touched with no connection, background and back within 10 s, it is sent`() {
        val r = RemoteRig()
        r.at(500) { drop() }
        r.parar(1_000)
        r.background(2_000, back = 8_000)
        r.at(2_000) { screenOn = false }
        r.at(7_900) { screenOn = true }
        assertEquals(sequence(8_000), r.run(30_000).sentFrom(500))
    }

    @Test
    fun `AC-91 touched with Bluetooth busy, background and back within 10 s, it is sent and the preset stops`() {
        val r = RemoteRig()
        val bed = r.withBed()
        r.presetTravels()
        r.at(1_000) { refuseUntil = 6_000 }
        r.parar(1_000)
        r.background(2_000, back = 8_000)
        r.assertPresetStopped(bed, 8_200)
        assertEquals(sequence(8_000), r.sentFrom(1_000))
        assertEquals(listOf(true, false), r.notArrived.map { it.second })
    }

    @Test
    fun `AC-91 background and back after 10 s, nothing is sent`() {
        for (busy in listOf(false, true)) {
            val r = RemoteRig()
            if (busy) r.at(1_000) { refuseUntil = 6_000 } else r.at(500) { drop() }
            r.parar(1_000)
            r.background(2_000, back = 11_000)
            assertEquals(emptyList(), r.run(30_000).sentFrom(500), "busy=$busy")
            assertEquals(listOf(true), r.notArrived.map { it.second }, "busy=$busy")
        }
    }
}
