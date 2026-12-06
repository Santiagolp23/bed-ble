package bed.core

import org.junit.Test
import kotlin.random.Random
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * INV-6 (spec 011 round 2): random raw touch streams (DOWN, second finger, moves, lifts, CANCEL, same-id re-DOWN as in
 * hub c1b), presses and time steps, 400 fixed seeds, wired as the app wires it (end -> release or cancel; watchdog
 * as the controller's mayContinue). Sometimes the end callback is "lost" (nobody listens), so only the watchdog is left.
 * No motor frame ever goes out while the held finger of that gesture is not down, and each bind ends at most once.
 */
class TouchGuardPropertyTest {
    private val motorHexes = MOTORS.map { it.hex.lowercase() }.toSet()

    private inner class Run(seed: Int) {
        val rnd = Random(seed)
        val sched = FakeScheduler()
        var heldBy: TouchToken? = null // the reference model's view of which finger holds the motor
        val down = mutableMapOf<Int, Long>() // reference model: pointer id -> gesture
        var gesture = 0L
        var listening = true
        var endsThisBind = 0
        val trace = mutableListOf<String>()
        val sink = FrameSink { frame ->
            val hex = frame.toHex()
            if (hex in motorHexes) {
                val t = heldBy
                if (t == null || down[t.id] != t.gesture) fail("motor frame at ${sched.now()} with its finger up; trace: $trace")
            }
        }
        lateinit var ctl: BedController
        val guard = TouchGuard { cmd, why ->
            endsThisBind++
            if (endsThisBind > 1) fail("end reported twice; trace: $trace")
            if (!listening) return@TouchGuard
            if (why == "up") ctl.release(cmd) else ctl.cancel()
        }

        init {
            ctl = BedController(sink, sched, mayContinue = { ctl.active?.let(guard::stillHeld) ?: false }, listener = {
                if (it !is ControllerEvent.Started) guard.unbind()
            })
        }

        fun raw(action: TouchAction, id: Int) {
            trace += "${sched.now()} $action $id"
            when (action) {
                TouchAction.DOWN -> { gesture++; down.clear(); down[id] = gesture }
                TouchAction.POINTER_DOWN -> if (down.isNotEmpty() && id !in down) down[id] = gesture else return
                TouchAction.POINTER_UP -> if (id in down && down.size > 1) down.remove(id) else return
                TouchAction.UP -> if (down.size == 1 && id in down) down.clear() else return
                TouchAction.CANCEL -> down.clear()
                else -> if (down.isEmpty()) return
            }
            guard.onTouch(action, id)
        }

        fun press() {
            val cmd = MOTORS[rnd.nextInt(MOTORS.size)]
            val token = guard.current()
            trace += "${sched.now()} press $cmd token=$token"
            endsThisBind = 0
            heldBy = token
            if (guard.bind(cmd, token)) ctl.press(cmd) else ctl.cancel()
        }

        fun step() {
            when (rnd.nextInt(10)) {
                0, 1 -> raw(TouchAction.DOWN, rnd.nextInt(3))
                2 -> raw(TouchAction.POINTER_DOWN, rnd.nextInt(3))
                3 -> raw(TouchAction.MOVE, down.keys.firstOrNull() ?: 0)
                4 -> raw(TouchAction.POINTER_UP, rnd.nextInt(3))
                5 -> raw(TouchAction.UP, down.keys.firstOrNull() ?: 0)
                6 -> raw(TouchAction.CANCEL, 0)
                7 -> press()
                8 -> listening = rnd.nextInt(4) != 0
                else -> sched.advanceBy(rnd.nextLong(1, 700))
            }
        }
    }

    @Test
    fun `INV-6 no motor frame while the held finger is up, ends reported once - 400 seeds`() {
        repeat(400) { seed ->
            val run = Run(seed)
            repeat(200) { run.step() }
            run.sched.advanceBy(61_000)
        }
        assertTrue(true)
    }
}
