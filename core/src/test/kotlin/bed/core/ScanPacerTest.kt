package bed.core

import org.junit.Test
import kotlin.test.assertEquals

/** B-1 (review round 2): scans are spaced out and every find-timeout counts from the scan's real start. */
class ScanPacerTest {
    private val sched = FakeScheduler()
    private val pacer = ScanPacer(sched, minGapMs = 6_500)
    private val log = mutableListOf<Pair<Long, String>>()

    private fun find(timeoutMs: Long = 6_000) =
        pacer.begin(timeoutMs, start = { log += sched.now() to "start" }, onTimeout = { log += sched.now() to "timeout" })

    @Test
    fun `B-1 first scan starts now and times out 6 s later`() {
        find()
        sched.advanceTo(20_000)
        assertEquals(listOf(0L to "start", 6_000L to "timeout"), log)
    }

    @Test
    fun `B-1 a deferred scan times out 6 s after it really starts`() {
        find()
        sched.advanceTo(1_000)
        pacer.cancel() // app to background
        sched.advanceTo(2_000)
        find() // back to foreground: too soon, deferred to 6.5 s
        sched.advanceTo(30_000)
        assertEquals(listOf(0L to "start", 6_500L to "start", 12_500L to "timeout"), log)
    }

    @Test
    fun `B-1 begin replaces a pending scan and its timeout`() {
        find()
        sched.advanceTo(1_000)
        find() // deferred to 6.5 s; the first scan's timeout at 6 s must not fire
        sched.advanceTo(30_000)
        assertEquals(listOf(0L to "start", 6_500L to "start", 12_500L to "timeout"), log)
    }

    @Test
    fun `B-1 found cancels the timeout`() {
        find()
        sched.advanceTo(2_000)
        pacer.found()
        sched.advanceTo(30_000)
        assertEquals(listOf(0L to "start"), log)
    }

    @Test
    fun `B-1 cancel drops a deferred start`() {
        find()
        sched.advanceTo(1_000)
        find()
        pacer.cancel()
        sched.advanceTo(30_000)
        assertEquals(listOf(0L to "start"), log)
    }

    @Test
    fun `B-1 scan without timeout never times out and starts are at least the gap apart`() {
        repeat(5) {
            pacer.begin(null, start = { log += sched.now() to "start" })
            sched.advanceBy(1_000)
        }
        sched.advanceTo(60_000)
        val starts = log.map { it.first }
        assertEquals(listOf(0L, 6_500L), starts)
    }
}
