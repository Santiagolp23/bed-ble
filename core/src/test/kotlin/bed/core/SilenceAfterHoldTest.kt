package bed.core

import org.junit.Test
import kotlin.test.assertEquals

/**
 * B4 (A06 sim run of v0.1.40, BOTH_DOWN 35 s): status queries are skipped while a motor is held, so after a long
 * hold the screen flashed "Sin respuesta de la cama" (STALE) although the bed was fine. Silence the app caused
 * itself must not count; real silence after polling resumes still does.
 */
class SilenceAfterHoldTest {
    private var now = 0L
    private val state = MassageState(clock = { now })
    private val on = MassageStatus(true, 10, 0, 1, 599, 1)

    @Test
    fun `B4 resuming polling after a long hold does not show STALE`() {
        state.onReply(on)
        now = 31_000
        state.restartSilence() // polling resumes after a 30 s hold with no queries
        state.tick()
        assertEquals(MassageState.Source.BED, state.source)
        now = 33_000; state.tick()
        assertEquals(MassageState.Source.BED, state.source)
    }

    @Test
    fun `B4 real silence after polling resumes still shows STALE`() {
        state.onReply(on)
        now = 31_000
        state.restartSilence()
        now = 36_100; state.tick()
        assertEquals(MassageState.Source.STALE, state.source)
    }
}
