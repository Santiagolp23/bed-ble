package bed.core

import bed.core.BedCommand.HEAD_UP
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** H-6, AC-93 (spec 019): connected but Bluetooth refuses writes; PARAR insists. */
class PararBusyTest {
    private val rig = RemoteRig()
    private val query = Frames.STATUS_QUERY

    /** PARAR at 1000; every write refused until [until]. */
    private fun RemoteRig.busyParar(until: Long) {
        at(1_000) { refuseUntil = until }
        parar(1_000)
    }

    /** STOP, massage-off, STOP since 1000 and nothing else; the first two in [range], the last 105 ms after the second. */
    private fun assertWholeSequence(r: RemoteRig, range: LongRange, what: String) {
        val sent = r.sentFrom(1_000)
        assertEquals(listOf(STOP_HEX, OFF_HEX, STOP_HEX), sent.map { it.second }, "$what: $sent")
        sent.take(2).forEach { assertInRange(range, it.first, "$what: ${it.second}") }
        assertEquals(sent[1].first + 105, sent[2].first, "$what: the closing STOP")
    }

    @Test
    fun `H-6 AC-93 PARAR arrives and the preset stops, however long Bluetooth refuses`() {
        for (ms in listOf(95L, 120L, 1_000L, 9_000L)) {
            val r = RemoteRig()
            val bed = r.withBed()
            r.presetTravels()
            r.busyParar(1_000 + ms)
            r.assertPresetStopped(bed, 1_300 + ms, "busy for $ms ms")
            assertWholeSequence(r, 1_000 + ms..1_040 + ms, "busy for $ms ms")
            assertEquals(emptyList(), r.notArrived, "busy for $ms ms: it arrived, no message")
        }
    }

    @Test
    fun `H-6 AC-93 only massage-off is refused, STOP is not repeated and the preset stops`() {
        val bed = rig.withBed()
        rig.refuseIf = { it == OFF_HEX && rig.looper.now() < 2_000 }
        rig.presetTravels()
        rig.parar(1_000)
        rig.run(1_900)
        assertTrue(rig.remote.pararPending, "STOP alone is not arrived")
        rig.assertPresetStopped(bed, 2_300)
        val sent = rig.sentFrom(1_000)
        assertEquals(listOf(STOP_HEX, OFF_HEX, STOP_HEX), sent.map { it.second }, "$sent")
        assertEquals(1_000L, sent[0].first, "the first STOP")
        assertInRange(2_000L..2_040L, sent[1].first, "massage-off")
        assertEquals(sent[1].first + 105, sent[2].first, "the closing STOP")
    }

    @Test
    fun `H-6 AC-93 only the closing STOP is refused, nothing is repeated`() {
        rig.refuseIf = { it == STOP_HEX && rig.looper.now() in 1_050L until 2_000L }
        rig.parar(1_000)
        rig.run(1_900)
        assertTrue(rig.remote.pararPending, "not arrived without the closing STOP")
        rig.run(30_000)
        assertEquals(listOf(STOP_HEX, OFF_HEX, STOP_HEX), rig.sent.map { it.second }, "${rig.sent}")
        assertEquals(sequence(1_000).take(2), rig.sent.take(2))
        assertInRange(2_000L..2_040L, rig.sent[2].first, "the closing STOP")
        assertFalse(rig.remote.pararPending, "arrived")
    }

    @Test
    fun `AC-93 AC-90 keys touched while it insists do nothing, then or later`() {
        val wrong = TOUCHES.associate { touch ->
            val r = RemoteRig()
            r.busyParar(3_000)
            touch.go(r, 1_500)
            touch.name to r.run(30_000).sentFrom(1_000).map { it.second }
        }.filterValues { it != listOf(STOP_HEX, OFF_HEX, STOP_HEX) }
        assertEquals(emptyMap(), wrong)
    }

    /** Their own STOP may go out too; what matters is that massage-off arrives and nothing else does. */
    @Test
    fun `AC-93 AC-90 losing focus or pausing while it insists does not cancel it`() {
        for (why in listOf("focus", "pause")) {
            val r = RemoteRig()
            val bed = r.withBed()
            r.presetTravels()
            r.busyParar(3_000)
            r.at(1_500) { remote.stop(why) }
            r.assertPresetStopped(bed, 3_300, why)
            val hexes = r.sentFrom(1_000).map { it.second }
            assertEquals(1, hexes.count { it == OFF_HEX }, "$why: $hexes")
            assertEquals(setOf(STOP_HEX, OFF_HEX), hexes.toSet(), why)
            assertEquals(STOP_HEX, hexes.last(), why)
        }
    }

    @Test
    fun `AC-93 a status query tried while it insists is never written, nor tried`() {
        val tried = mutableListOf<Long>()
        rig.onAttempt = { hex, _ -> if (hex == query) tried += rig.looper.now() }
        rig.busyParar(3_000)
        for (t in 1_100L..2_980L step 37) rig.at(t) { query() }
        rig.at(4_000) { query() }
        rig.run(2_000)
        assertFalse(rig.remote.mayMove(Frames.bytes(query)), "asked between tries")
        assertTrue(rig.remote.busy, "busy: the app does not even ask")
        assertTrue(rig.remote.pararPending, "pending")
        rig.run(30_000)
        assertEquals(listOf(4_000L), tried, "only the query after it arrived")
        assertWholeSequence(RemoteRig().apply { sent += rig.sent.filter { it.second != query } }, 3_000L..3_040L, "with queries")
        assertFalse(rig.remote.busy, "no longer busy")
    }

    @Test
    fun `AC-93 AC-90 a key touched during the first try works if that try succeeds`() {
        rig.busyParar(1_040)
        rig.at(1_010) { down(0, HEAD_UP) }
        rig.at(1_500) { up(0) }
        val hexes = rig.run(30_000).sentFrom(1_000).map { it.second }
        assertEquals(listOf(STOP_HEX, OFF_HEX, STOP_HEX, HEAD_UP.lower()), hexes.take(4))
    }

    @Test
    fun `AC-93 AC-90 a key touched during the first try does nothing if that try fails`() {
        rig.busyParar(1_500)
        rig.at(1_010) { down(0, HEAD_UP) }
        rig.at(4_000) { up(0) }
        assertWholeSequence(rig.run(30_000), 1_500L..1_540L, "key during the first try")
    }

    @Test
    fun `H-6 AC-93 never accepted, at 10 s it says so and stops trying, then keys work again`() {
        val tried = mutableListOf<Long>()
        rig.onAttempt = { _, _ -> tried += rig.looper.now() }
        rig.busyParar(20_000)
        rig.run(10_900)
        assertEquals(emptyList(), rig.notArrived, "still trying")
        assertTrue(tried.last() > 10_700, "still trying at 9.7 s: last try at ${tried.last()}")
        rig.run(20_500)
        assertEquals(listOf(true), rig.notArrived.map { it.second })
        assertInRange(11_000L..11_200L, rig.notArrived[0].first, "the message")
        assertEquals(emptyList(), tried.filter { it >= 11_000 }, "tried after it expired")
        assertFalse(rig.remote.pararPending, "expired")
        rig.at(21_000) { down(0, HEAD_UP) }
        rig.at(21_100) { up(0) }
        rig.run(30_000)
        assertEquals(listOf(21_000L to HEAD_UP.lower(), 21_100L to STOP_HEX), rig.sent)
        assertEquals(21_000L to false, rig.notArrived.last())
    }

    @Test
    fun `H-6 AC-93 busy and then disconnected, it says so and goes out on reconnecting`() {
        for (busyUntil in listOf(3_000L, 5_000L)) { // free again before, or only after, the reconnection
            val r = RemoteRig()
            r.busyParar(busyUntil)
            r.at(2_000) { drop() }
            r.at(4_000) { reconnect() }
            r.run(3_900)
            assertEquals(listOf(true), r.notArrived.map { it.second }, "busy until $busyUntil")
            assertInRange(2_000L..2_100L, r.notArrived[0].first, "the message")
            r.run(30_000)
            val from = maxOf(4_000L, busyUntil)
            assertWholeSequence(r, from..from + 40, "busy until $busyUntil")
            assertEquals(r.sent.last().first to false, r.notArrived.last(), "cleared when it arrived")
        }
    }

    // --- with a free link nothing changes ------------------------------------------------------------------------

    @Test
    fun `AC-93 control, free link, STOP and massage-off at the touch, STOP 105 ms later, no message`() {
        rig.parar(1_000)
        assertEquals(sequence(1_000), rig.run(30_000).sent)
        assertEquals(emptyList(), rig.notArrived)
        assertFalse(rig.remote.pararPending)
    }

    @Test
    fun `AC-93 AC-90 control, free link, a fresh key before the closing STOP works, STOP first`() {
        rig.parar(1_000)
        rig.at(1_060) { down(0, HEAD_UP) }
        rig.at(1_160) { up(0) }
        val expected = sequence(1_000).take(2) + listOf(1_060L to STOP_HEX, 1_060L to HEAD_UP.lower(), 1_160L to STOP_HEX)
        assertEquals(expected, rig.run(30_000).sent)
        assertEquals(emptyList(), rig.notArrived)
    }
}
