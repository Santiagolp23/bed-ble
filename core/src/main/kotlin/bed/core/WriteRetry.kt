package bed.core

import java.io.IOException

/**
 * Writes one frame, trying again while the Bluetooth stack's queue is briefly busy (e.g. STOP right before a new
 * frame). Blocks the BLE thread meanwhile, so [mayMove] is asked before every try: a stop touched during the wait ends
 * it with [StopRequested] instead of writing a frame that moves the bed after the stop (spec 017 AC-76).
 */
class WriteRetry(
    private val mayMove: (ByteArray) -> Boolean,
    private val sleep: (Long) -> Unit = Thread::sleep,
) {
    fun send(frame: ByteArray, write: (ByteArray) -> Boolean) {
        repeat(TRIES) {
            if (!mayMove(frame)) throw StopRequested()
            if (write(frame)) return
            sleep(GAP_MS)
        }
        throw IOException("write failed")
    }

    companion object {
        const val TRIES = 6
        const val GAP_MS = 15L
    }
}

/** A frame that moves the bed was dropped because a stop came after the press it belongs to (spec 017). */
class StopRequested : IOException("stopped")
