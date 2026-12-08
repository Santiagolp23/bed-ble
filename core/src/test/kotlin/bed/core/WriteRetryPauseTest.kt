package bed.core

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** AC-84 (spec 018): the default pause between write tries is real time; other tests replace it with a fake one. */
class WriteRetryPauseTest {
    /** Only a lower bound: a busy machine may take longer, never less. */
    @Test
    fun `AC-84 the default pause really waits 15 ms between tries`() {
        val triedAt = mutableListOf<Long>()
        WriteRetry(mayMove = { true }).send(BedCommand.STOP.frame) {
            triedAt += System.nanoTime()
            triedAt.size == WriteRetry.TRIES // accepted at the last try
        }
        val gaps = triedAt.zipWithNext { a, b -> b - a }
        assertEquals(WriteRetry.TRIES - 1, gaps.size)
        assertTrue(gaps.all { it >= 15_000_000 }, "nanoseconds between tries: $gaps")
    }
}
