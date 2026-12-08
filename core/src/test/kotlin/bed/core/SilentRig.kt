package bed.core

/**
 * [BedRemote] fed only by the raw touch stream (spec 018): the screen presses keys but never calls `release` or `stop`,
 * as when Compose loses a gesture. [RemoteRig] cannot show this: its fingers release the key themselves.
 * The sink has no [WriteRetry], so only the controller's own checks can end a hold.
 */
class SilentRig {
    val looper = FakeLooper()
    var screenOn = true

    /** True = what jumps the BLE queue is lost: a finger's end never gets to the controller. */
    var endsLost = false

    /** Frames that reached the bed. */
    val sent = mutableListOf<Pair<Long, String>>()

    /** When each timer ran; a cancelled one never does. */
    val timersRun = mutableListOf<Long>()

    val remote = BedRemote(
        queue = object : BleQueue {
            override fun post(block: () -> Unit) = looper.post(block)
            override fun postFirst(block: () -> Unit) { if (!endsLost) looper.postFirst(block) }
        },
        scheduler = object : Scheduler {
            override fun now() = looper.now()
            override fun schedule(delayMs: Long, task: () -> Unit) = looper.schedule(delayMs) {
                timersRun += looper.now()
                task()
            }
        },
        sink = { sent += looper.now() to it.toHex() },
        ready = { true },
        screenOn = { screenOn },
    )

    init { remote.onConnected(true) }

    fun at(t: Long, block: SilentRig.() -> Unit) = looper.ui(t) { block() }

    fun run(until: Long): SilentRig = apply { looper.runTo(until) }

    fun touch(action: TouchAction, id: Int, onMotorKey: Boolean = false) {
        remote.onTouch(action, id, onMotorKey, looper.now())
        remote.onTouchDone()
    }

    /** Finger [id] goes down on [key] (finger 0 starts the gesture) and the screen presses it. */
    fun hold(id: Int, key: BedCommand) {
        remote.onTouch(if (id == 0) TouchAction.DOWN else TouchAction.POINTER_DOWN, id, onMotorKey = true, looper.now())
        remote.press(key)
        remote.onTouchDone()
    }
}
