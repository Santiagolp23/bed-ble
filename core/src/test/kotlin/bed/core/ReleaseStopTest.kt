package bed.core

import bed.core.BedCommand.FOOT_UP
import bed.core.BedCommand.HEAD_UP
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * H-12, AC-127, AC-128 (spec 024): the STOP after any end of a hold insists while Bluetooth is busy, like PARAR (spec 019),
 * and while it insists nothing moves. Scenes: [HOLD_ENDS] (every end of section 2 "In").
 */
class ReleaseStopTest {
    private val busyTimes = listOf(400L, 1_000L, 9_000L)

    @Test
    fun `H-12 AC-127 every end of a hold - STOP goes out once Bluetooth takes it, once, and nothing else`() {
        val wrong = HOLD_ENDS.flatMap { e ->
            busyTimes.mapNotNull { ms ->
                val r = RemoteRig().busyEnd(e, ms).run(e.end + 40_000)
                val sent = r.sentFrom(e.end)
                val ok = sent.map { it.second } == listOf(STOP_HEX) && sent[0].first in e.end + ms..e.end + ms + 40
                if (ok) null else "${e.name}, busy $ms ms: $sent"
            }
        }
        assertEquals(emptyList(), wrong)
    }

    @Test
    fun `H-12 AC-127 every end of a hold - accepted within the 10 s, no message, nothing pending`() {
        for (e in HOLD_ENDS) {
            val r = RemoteRig().busyEnd(e, 1_000).run(e.end + 40_000)
            r.assertNeverShown(e.name)
            assertEquals(emptyList(), r.notArrived, "${e.name}: 'PARAR no llegó' is PARAR's own message")
            assertFalse(r.remote.stopPending, e.name)
            assertFalse(r.remote.busy, e.name)
        }
    }

    @Test
    fun `H-12 AC-127 the finger watchdog's STOP insists too`() {
        for (ms in busyTimes) {
            val r = BusyWatchdogRig()
            r.at(0) { hold(HEAD_UP) }
            r.at(650) { endsLost = true }
            r.at(700) { lift() } // never reaches the controller: the tick at 900 sees the finger gone
            r.at(800) { refuseUntil = 800 + ms }
            r.run(30_000)
            val sent = r.sent.filter { it.first >= 800 }
            assertEquals(listOf(STOP_HEX), sent.map { it.second }, "busy $ms ms: $sent")
            assertInRange(800 + ms..840 + ms, sent[0].first, "busy $ms ms: the STOP")
            assertEquals(emptyList(), r.stopNotSent.filter { it.second }, "busy $ms ms")
        }
    }

    @Test
    fun `H-12 AC-127 while it insists it is pending and busy, not PARAR`() {
        val r = RemoteRig().busyRelease(5_000)
        r.run(3_000)
        assertTrue(r.remote.stopPending, "insisting")
        assertTrue(r.remote.busy, "busy while it insists")
        assertFalse(r.remote.pararPending, "pararPending keeps its meaning: PARAR only")
        r.run(6_000)
        assertFalse(r.remote.stopPending, "accepted")
        assertFalse(r.remote.busy, "accepted")
    }

    @Test
    fun `H-12 AC-127 it keeps trying until accepted, a try about every 90 ms`() {
        val r = RemoteRig()
        val tried = r.tries(STOP_HEX)
        r.busyRelease(4_000).run(10_000)
        val gaps = tried.zipWithNext { a, b -> b - a }.filter { it > 15 }
        assertTrue(tried.first() == 1_000L, "the first try at the release: $tried")
        assertTrue(gaps.all { it <= 40 }, "a pause longer than a retry gap between rounds: $gaps")
        assertInRange(4_000L..4_040L, tried.last(), "the last try")
        assertEquals(r.sent.last().first, tried.last(), "tried until accepted, then not repeated")
    }

    @Test
    fun `H-12 AC-127 control - free link, every end sends STOP at once, no message`() {
        for (e in HOLD_ENDS.filter { "refused" !in it.name && "preset" !in it.name }) {
            val r = RemoteRig()
            e.play(r)
            r.at(e.end + 19_000) { liftAll() }
            r.run(e.end + 40_000)
            val stops = r.sentFrom(e.end).filter { it.second == STOP_HEX }
            val due = if ("cap" in e.name) 60_000L else e.end
            assertTrue(stops.isNotEmpty(), "${e.name}: no STOP")
            assertInRange(due..due + 25, stops[0].first, "${e.name}: the STOP") // screen off: the 25 ms screen watch
            assertEquals(emptyList(), r.moving(due), "${e.name}: moved after the end")
            r.assertNeverShown(e.name)
            assertFalse(r.remote.stopPending, e.name)
        }
    }

    /** [BedController] alone (no [WriteRetry]): Bluetooth refuses STOP until [busyUntil]; release at 1000. */
    private fun controllerRelease(busyUntil: Long): Triple<FakeScheduler, RecordingSink, MutableList<Pair<Long, Boolean>>> {
        val sched = FakeScheduler()
        val sink = RecordingSink(sched::now)
        sink.failWhen = { _, hex -> hex == STOP_HEX && sched.now() in 1_000 until busyUntil }
        val shown = mutableListOf<Pair<Long, Boolean>>()
        val ctl = BedController(sink, sched, pararHooks = PararHooks(onStopNotSent = { shown += sched.now() to it }))
        ctl.press(HEAD_UP)
        sched.advanceTo(1_000)
        ctl.release(HEAD_UP)
        assertTrue(ctl.stopPending, "insisting after the refused release STOP")
        assertTrue(ctl.busy, "busy while it insists")
        assertFalse(ctl.pararPending, "not PARAR")
        sched.advanceTo(busyUntil - 1)
        assertTrue(ctl.stopPending || busyUntil > 11_000, "still insisting before Bluetooth is free")
        sched.advanceTo(40_000)
        assertFalse(ctl.stopPending, "accepted or expired")
        assertFalse(ctl.busy, "accepted or expired")
        return Triple(sched, sink, shown)
    }

    @Test
    fun `H-12 AC-127 BedController - the release STOP is retried until accepted, then never again`() {
        val (_, sink, shown) = controllerRelease(busyUntil = 3_000)
        val stops = sink.sentAfter(999)
        assertEquals(listOf(STOP_HEX), stops.map { it.second }, "$stops")
        assertInRange(3_000L..3_040L, stops[0].first, "the STOP")
        assertEquals(emptyList(), shown)
    }

    @Test
    fun `H-12 AC-129 BedController - after 10 s it stops and PararHooks onStopNotSent says so`() {
        val (_, sink, shown) = controllerRelease(busyUntil = 20_000)
        assertEquals(emptyList(), sink.sentAfter(999), "nothing accepted")
        assertEquals(emptyList(), sink.attempts.filter { it.t >= 11_000 }, "tried after 10 s")
        assertEquals(listOf(true), shown.map { it.second })
        assertInRange(11_000L..11_200L, shown[0].first, "the message")
    }

    // --- AC-128: nothing moves while it insists ------------------------------------------------------------------

    @Test
    fun `H-12 AC-128 keys touched while it insists do nothing, then or later`() {
        val wrong = TOUCHES.associate { touch ->
            val r = RemoteRig().busyRelease(3_000)
            touch.go(r, 1_500)
            touch.name to r.run(30_000).sentFrom(1_000).map { it.second }
        }.filterValues { it != listOf(STOP_HEX) }
        assertEquals(emptyMap(), wrong)
    }

    @Test
    fun `H-12 AC-128 a key touched just before the busy STOP goes out does nothing`() {
        for (key in listOf(HEAD_UP, BedCommand.FLAT, BedCommand.LIGHT, BedCommand.MASSAGE_TOGGLE)) {
            val r = RemoteRig().busyRelease(3_000)
            r.at(2_990) { down(0, key) }
            r.at(4_000) { up(0) }
            assertEquals(listOf(STOP_HEX), r.run(30_000).sentFrom(1_000).map { it.second }, "$key")
        }
    }

    @Test
    fun `H-12 AC-128 the finger still down after one of two lifts never moves the bed again`() {
        val e = HOLD_ENDS.first { it.name.startsWith("lift one of two") }
        val r = RemoteRig()
        e.play(r)
        r.at(1_000) { refuseUntil = 3_000 }
        r.at(1_500) { down(2, BedCommand.TILT_UP) } // and a key touched meanwhile
        r.at(8_000) { up(2) }
        r.at(9_000) { up(0) }
        r.run(30_000)
        assertEquals(emptyList(), r.moving(1_000), "moved after the end")
        assertEquals(listOf(STOP_HEX), r.sentFrom(1_000).map { it.second })
    }

    @Test
    fun `H-12 AC-128 a status query is never tried while it insists`() {
        val r = RemoteRig()
        val query = Frames.STATUS_QUERY
        val tried = r.tries(query)
        r.busyRelease(3_000)
        for (t in 1_100L..2_980L step 37) r.at(t) { query() }
        r.at(4_000) { query() }
        r.run(2_000)
        assertFalse(r.remote.mayMove(Frames.bytes(query)), "a status query asked between tries")
        assertFalse(r.remote.mayMove(HEAD_UP.frame), "a motor frame asked between tries")
        assertFalse(r.remote.mayMove(BedCommand.FLAT.frame), "a preset asked between tries")
        assertFalse(r.remote.mayMove(BedCommand.MASSAGE_TOGGLE.frame), "a massage frame asked between tries")
        r.run(30_000)
        assertEquals(listOf(4_000L), tried, "only the query after the STOP was accepted")
        assertEquals(listOf(STOP_HEX), r.sentFrom(1_000).filter { it.second != query }.map { it.second })
    }

    @Test
    fun `H-12 AC-128 a fresh touch after the STOP was accepted moves the bed`() {
        val r = RemoteRig().busyRelease(3_000)
        r.at(4_000) { down(0, HEAD_UP) }
        r.at(4_500) { up(0) }
        val sent = r.run(30_000).sentFrom(1_000)
        assertInRange(3_000L..3_040L, sent[0].first, "the release STOP")
        val expected = listOf(STOP_HEX, HEAD_UP.lower(), HEAD_UP.lower(), STOP_HEX)
        assertEquals(expected, sent.map { it.second }, "$sent")
        assertEquals(listOf(4_000L, 4_300L, 4_500L), sent.drop(1).map { it.first })
    }

    @Test
    fun `H-12 AC-128 a fresh finger after the STOP was accepted works with a spent finger still down`() {
        val e = HOLD_ENDS.first { it.name.startsWith("lift one of two") }
        val r = RemoteRig()
        e.play(r)
        r.at(1_000) { refuseUntil = 3_000 }
        r.at(4_000) { down(1, FOOT_UP) }
        r.at(4_500) { up(1) }
        r.at(6_000) { up(0) }
        r.run(30_000)
        assertEquals(setOf(FOOT_UP.lower()), r.hexesMoving(1_000), "only the fresh key moves")
        assertTrue(r.sentStop(4_500), "its own STOP on lift")
    }

    @Test
    fun `H-12 AC-128 PARAR touched while it insists takes over - its frames, its 10 s, its message`() {
        val r = RemoteRig().busyRelease(12_000) // the release STOP alone would expire at 11 000
        r.parar(5_000)
        r.run(11_500)
        assertTrue(r.remote.pararPending, "PARAR's 10 s count from its touch")
        assertTrue(r.remote.stopPending, "stopPending: PARAR or this STOP")
        r.run(40_000)
        val sent = r.sentFrom(1_000)
        assertEquals(listOf(STOP_HEX, OFF_HEX, STOP_HEX), sent.map { it.second }, "$sent")
        sent.take(2).forEach { assertInRange(12_000L..12_040L, it.first, it.second) }
        assertEquals(sent[1].first + 105, sent[2].first, "PARAR's closing STOP")
        r.assertNeverShown("PARAR took over")
        assertEquals(emptyList(), r.notArrived, "PARAR arrived")
    }

    @Test
    fun `H-12 AC-128 another stop while it insists does not restart the 10 s`() {
        val others = WHY_STOPS + TOUCHES + UiStop("ACTION_CANCEL") { t -> at(t) { down(0, null) }; at(t + 5) { cancelTouch() } }
        val wrong = others.mapNotNull { other ->
            val r = RemoteRig()
            val tried = r.tries()
            r.busyRelease(20_000)
            other.go(r, 6_000)
            r.run(40_000)
            val late = tried.filter { it >= 11_000 }
            val shown = r.shownTimes()
            val ok = late.isEmpty() && r.sent.none { it.first >= 1_000 } && shown.size == 1 && shown[0] in 11_000L..11_200L
            if (ok) null else "${other.name}: tries after 11 s at ${late.take(3)}, shown at $shown, sent ${r.sentFrom(1_000)}"
        }
        assertEquals(emptyList(), wrong)
    }
}
