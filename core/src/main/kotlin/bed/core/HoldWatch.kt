package bed.core

/**
 * Ends a hold when the screen goes off (power button, timeout), without waiting for Android to pause the app
 * (hub v0.1.55: ~0.6 s and 2 motor frames after the power button). While [holding], asks [screenOn] every [periodMs]
 * [assumption: 25 ms keeps the end -> STOP within the 100 ms limit with room for Android's own delay]; the first
 * check that sees it off calls [onScreenOff] once (the app cancels: STOP) and stops. Never checks while idle.
 * Not thread-safe: run it on the controller's thread.
 */
class HoldWatch(
    private val scheduler: Scheduler,
    private val holding: () -> Boolean,
    private val screenOn: () -> Boolean,
    private val onScreenOff: () -> Unit,
    private val periodMs: Long = 25,
) {
    private var timer: Cancellable? = null

    /** Call after a motor press: (re)starts the checks; a second call restarts, never doubles them. */
    fun onHoldStart() {
        timer?.cancel()
        schedule()
    }

    private fun schedule() {
        timer = scheduler.schedule(periodMs) { check() }
    }

    private fun check() {
        timer = null
        if (!holding()) return
        if (!screenOn()) return onScreenOff()
        schedule()
    }
}
