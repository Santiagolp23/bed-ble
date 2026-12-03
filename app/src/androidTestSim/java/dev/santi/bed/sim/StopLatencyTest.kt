package dev.santi.bed.sim

import android.os.PowerManager
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import bed.core.BedCommand
import dev.santi.bed.MainActivity
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import kotlin.random.Random
import kotlin.test.fail

/**
 * Spec 011, owner threshold: STOP <= 100 ms after any end of a motor hold and no motor frame after it
 * [source: https://github.com/kristofferR/ha-adjustable-bed/blob/main/docs/beds/smartbed.md , "Release" = 100 ms].
 * Simulated bed only. Each test logs one `BedProof MEASURE` line with the worst case (AC-44).
 */
class StopLatencyTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val instr = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instr)
    private val seed = System.currentTimeMillis()
    private val rnd = Random(seed)

    @Before
    fun setUp() {
        rule.connected()
        rule.resetBed()
    }

    /**
     * 24 holds of random length (0.4-2.0 s, so the release falls at a random phase of the 300 ms frame tick),
     * alternating Subir/Bajar cabeza. Latency from just before the UP is injected to the STOP the bed received.
     */
    @Test
    fun `AC-41 AC-44 release to STOP over 24 random holds`() {
        val latencies = mutableListOf<Long>()
        var after = 0
        var inDelivery = 0
        repeat(HOLDS) { i ->
            val cmd = if (i % 2 == 0) BedCommand.HEAD_UP else BedCommand.HEAD_DOWN
            val touch = SystemTouch(rule)
            touch.down("key_${cmd.name}")
            touch.keep(400 + rnd.nextLong(0, 1_600))
            val (upAt, knownAt) = touch.upTimed()
            waitFor("STOP after release #$i", 1_000) { framesBetween(upAt, now()).any { it.name == "STOP" } }
            Thread.sleep(500)
            val frames = framesBetween(upAt, now())
            latencies += frames.first { it.name == "STOP" }.t - upAt
            after += frames.count { it.name == cmd.name && it.t > knownAt }
            inDelivery += frames.count { it.name == cmd.name && it.t in upAt..knownAt }
            Thread.sleep(rnd.nextLong(100, 400))
        }
        Proof.measure("release->STOP", latencies, after, LIMIT_MS, "seed=$seed motor_frames_while_UP_was_delivered=$inDelivery")
    }

    /**
     * 6 power-button presses mid-hold (random 0.5-1.4 s into a Subir cabeza hold). Latency from just before the power
     * key to the STOP; any HEAD_UP frame after the key counts. Also logs when the screen stopped being interactive
     * (Android's share of the delay). Then wakes the phone and dismisses the keyguard (the A06 has Extend Unlock).
     */
    @Test
    fun `AC-42 AC-44 power button mid-hold stops at once`() {
        val pm = instr.targetContext.getSystemService(PowerManager::class.java)
        val latencies = mutableListOf<Long>()
        val offDelays = mutableListOf<Long>()
        var after = 0
        try {
            repeat(PRESSES) { i ->
                if (i > 0) rule.connected()
                val touch = SystemTouch(rule)
                touch.down("key_HEAD_UP")
                touch.keep(500 + rnd.nextLong(0, 900))
                val keyAt = touch.pressPower()
                var offAt = -1L
                while (now() < keyAt + 2_000) {
                    if (!pm.isInteractive) { offAt = now(); break }
                    Thread.sleep(2)
                }
                Thread.sleep(1_200)
                touch.abandon()
                val frames = framesBetween(keyAt, now())
                val stop = frames.firstOrNull { it.name == "STOP" } ?: fail("power press #$i: no STOP at all")
                latencies += stop.t - keyAt
                if (offAt > 0) offDelays += offAt - keyAt
                after += frames.count { it.name == "HEAD_UP" && it.t > keyAt }
                wake()
            }
        } finally {
            wake()
        }
        Proof.note("MEASURE power->screen-not-interactive n=${offDelays.size} worst=${offDelays.maxOrNull()} all=$offDelays " +
            "[measured: n=${offDelays.size}, PowerManager.isInteractive polled every 2 ms]")
        Proof.measure("power->STOP", latencies, after, LIMIT_MS, "seed=$seed")
    }

    private fun wake() {
        val pm = instr.targetContext.getSystemService(PowerManager::class.java)
        if (!pm.isInteractive) device.executeShellCommand("input keyevent KEYCODE_WAKEUP")
        device.executeShellCommand("wm dismiss-keyguard")
        waitFor("screen on and unlocked (A06 Extend Unlock; a PIN prompt means the phone must be unlocked by hand)", 5_000) {
            pm.isInteractive && rule.activity.hasWindowFocus()
        }
        device.waitForIdle(2_000)
    }

    private companion object {
        const val HOLDS = 24 // owner: n >= 20
        const val PRESSES = 6 // owner: n >= 5
        const val LIMIT_MS = 100L // owner decision 2026-12-02, sourced above
    }
}
