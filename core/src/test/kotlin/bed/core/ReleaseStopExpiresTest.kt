package bed.core

import bed.core.BedCommand.HEAD_UP
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** H-12, AC-129, AC-130 (spec 024): the insisting STOP gives up after 10 s and says so; a lost link or leaving the app keeps it. */
class ReleaseStopExpiresTest {
    // --- AC-129: gives up after 10 s and says so ------------------------------------------------------------------

    @Test
    fun `H-12 AC-129 never accepted - at 10 s it stops trying and says so, then a key works and hides it`() {
        val r = RemoteRig()
        val tried = r.tries()
        r.busyRelease(20_000)
        r.run(10_900)
        r.assertNeverShown("still trying")
        assertTrue(tried.last() > 10_700, "still trying at 9.7 s: last try at ${tried.last()}")
        r.run(20_500)
        assertEquals(listOf(true), r.stopNotSent.map { it.second })
        assertInRange(11_000L..11_200L, r.stopNotSent[0].first, "the message")
        assertEquals(emptyList(), tried.filter { it >= 11_000 }, "tried after 10 s")
        assertFalse(r.remote.stopPending, "expired")
        assertFalse(r.remote.busy, "expired")
        assertEquals(emptyList(), r.notArrived, "'PARAR no llegó' is PARAR's message, not this one's")
        r.at(21_000) { down(0, HEAD_UP) }
        r.at(21_100) { up(0) }
        r.run(30_000)
        assertEquals(listOf(21_000L to HEAD_UP.lower(), 21_100L to STOP_HEX), r.sentFrom(1_000))
        assertEquals(21_000L to false, r.stopNotSent.last(), "a key sent hides it")
    }

    /** Tries come every 15 ms; the release falls at 15 different moments so that the 10 s land anywhere between two. */
    @Test
    fun `H-12 AC-129 a try under way at 10 s is not written after them`() {
        for (release in 1_000L..1_014L) for (free in listOf(10_000L, 10_001L, 10_010L, 10_040L)) {
            val r = RemoteRig()
            val tried = r.tries(STOP_HEX)
            r.at(0) { down(0, HEAD_UP) }
            r.at(release) { refuseUntil = release + free }
            r.at(release) { up(0) }
            r.run(30_000)
            val what = "release $release, free $free ms later"
            assertEquals(emptyList(), r.sentFrom(release), what)
            assertTrue(tried.last() in release + 9_850 until release + 10_000, "$what: last try ${tried.last()}")
            assertEquals(listOf(true), r.stopNotSent.map { it.second }, "$what: it says so")
        }
    }

    /** After it expired (shown at about 11 s), [then] (things at 15 s and later) with Bluetooth free again since 12 s. */
    private fun afterExpiry(then: UiStop): RemoteRig {
        val r = RemoteRig().busyRelease(12_000)
        then.go(r, 15_000)
        r.run(30_000)
        assertEquals(true, r.stopNotSent.firstOrNull()?.second, "shown at 10 s: ${r.stopNotSent}")
        return r
    }

    @Test
    fun `H-12 AC-129 it goes when a STOP or PARAR is accepted or a key is sent`() {
        val hides = listOf(
            UiStop("a STOP (focus lost)") { t -> at(t) { remote.stop("focus") } },
            UiStop("PARAR") { t -> parar(t) },
            UiStop("a motor key") { t -> at(t) { down(0, HEAD_UP) }; at(t + 200) { up(0) } },
            UiStop("a preset") { t -> at(t) { down(0, BedCommand.FLAT) }; at(t) { up(0) } },
            UiStop("the light") { t -> at(t) { down(0, BedCommand.LIGHT) }; at(t) { up(0) } },
        )
        for (h in hides) {
            val r = afterExpiry(h)
            val hidden = r.stopNotSent.last()
            assertFalse(hidden.second, "${h.name}: still shown ${r.stopNotSent}")
            assertInRange(15_000L..15_105L, hidden.first, "${h.name}: hidden")
            assertEquals(2, r.stopNotSent.size, "${h.name}: on change only ${r.stopNotSent}")
        }
    }

    @Test
    fun `H-12 AC-129 it stays through a status query, a lost link and a reconnection`() {
        val r = afterExpiry(
            UiStop("query, drop, reconnect") { t ->
                at(t) { query() }
                at(t + 1_000) { drop() }
                at(t + 2_000) { reconnect() }
            },
        )
        assertEquals(listOf(true), r.stopNotSent.map { it.second })
        assertEquals(emptyList(), r.sentFrom(1_000).filter { it.second != Frames.STATUS_QUERY }, "nothing of it after 10 s")
    }

    @Test
    fun `H-12 AC-129 phone sleep counts`() {
        val r = RemoteRig().busyRelease(3_000)
        r.at(2_000) { elapsedAhead = 9_000 } // the 10 s are over at 2 000 on the looper's clock
        r.run(30_000)
        assertEquals(emptyList(), r.sentFrom(1_000))
        assertEquals(listOf(true), r.stopNotSent.map { it.second })
        assertFalse(r.remote.stopPending)
    }

    @Test
    fun `H-12 AC-129 control - free link, nothing is shown`() {
        val r = RemoteRig().busyRelease(1_000)
        r.run(30_000)
        assertEquals(listOf(1_000L to STOP_HEX), r.sentFrom(1_000))
        assertEquals(emptyList(), r.stopNotSent)
    }

    // --- AC-130: link lost or app left while it insists -----------------------------------------------------------

    @Test
    fun `H-12 AC-130 link lost while it insists, back within 10 s - STOP is the first frame, no message`() {
        for (busyUntil in listOf(3_000L, 5_000L)) { // free again before, or only after, the reconnection
            val r = RemoteRig().busyRelease(busyUntil)
            r.at(2_000) { drop() }
            r.at(4_000) { reconnect() }
            r.run(30_000)
            r.assertOnlyStop(1_000, maxOf(4_000L, busyUntil), "busy until $busyUntil")
            r.assertNeverShown("busy until $busyUntil")
        }
    }

    @Test
    fun `H-12 AC-130 link lost while it insists - no message before the 10 s`() {
        val r = RemoteRig().busyRelease(5_000)
        r.at(2_000) { drop() }
        r.run(10_900)
        r.assertNeverShown("before 10 s")
        assertTrue(r.remote.stopPending, "kept")
        r.run(30_000)
        assertEquals(listOf(true), r.stopNotSent.map { it.second })
        assertInRange(11_000L..11_200L, r.stopNotSent[0].first, "the message")
    }

    @Test
    fun `H-12 AC-130 link back after the 10 s - nothing is sent`() {
        for (back in listOf(11_000L, 11_001L, 15_000L)) {
            val r = RemoteRig().busyRelease(3_000)
            r.at(2_000) { drop() }
            r.at(back) { reconnect() }
            r.run(30_000)
            assertEquals(emptyList(), r.sentFrom(1_000), "back at $back")
            assertEquals(listOf(true), r.stopNotSent.map { it.second }, "back at $back")
        }
    }

    @Test
    fun `H-12 AC-130 link lost twice while it insists keeps the same 10 s`() {
        val r = RemoteRig().busyRelease(20_000)
        r.at(2_000) { drop() }
        r.at(3_000) { reconnect() }
        r.at(6_000) { drop() }
        r.at(8_000) { reconnect() }
        r.run(10_900)
        r.assertNeverShown("before 10 s")
        r.run(30_000)
        assertEquals(emptyList(), r.sentFrom(1_000))
        assertInRange(11_000L..11_200L, r.shownTimes().single(), "the message")
    }

    @Test
    fun `H-12 AC-130 app to the background while it insists, back within 10 s - STOP goes out first`() {
        for ((busyUntil, back) in listOf(3_000L to 6_000L, 7_000L to 5_000L)) {
            val r = RemoteRig().busyRelease(busyUntil)
            r.background(2_000, back)
            r.run(30_000)
            r.assertOnlyStop(1_000, maxOf(busyUntil, back), "busy until $busyUntil, back at $back")
            r.assertNeverShown("busy until $busyUntil, back at $back")
        }
    }

    @Test
    fun `H-12 AC-130 leaving the app ends the hold with Bluetooth busy - its STOP goes out on coming back`() {
        val r = RemoteRig()
        r.at(0) { down(0, HEAD_UP) }
        r.at(1_000) { refuseUntil = 6_000 }
        r.background(1_000, back = 8_000)
        r.at(9_000) { up(0) }
        r.run(30_000)
        r.assertOnlyStop(1_000, 8_000, "back at 8 000")
        r.assertNeverShown("back within 10 s")
    }

    @Test
    fun `H-12 AC-130 app to the background, back after the 10 s - nothing is sent and it says so`() {
        val r = RemoteRig().busyRelease(3_000)
        r.background(2_000, back = 12_000)
        r.run(30_000)
        assertEquals(emptyList(), r.sentFrom(1_000))
        assertEquals(listOf(true), r.stopNotSent.map { it.second })
    }

    @Test
    fun `H-12 AC-130 phone asleep in the background counts`() {
        val r = RemoteRig().busyRelease(3_000)
        r.background(2_000, back = 5_000)
        r.at(2_500) { elapsedAhead = 9_000 }
        r.run(30_000)
        assertEquals(emptyList(), r.sentFrom(1_000))
        assertEquals(listOf(true), r.stopNotSent.map { it.second })
    }
}
