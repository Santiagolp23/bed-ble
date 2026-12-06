package bed.core

import java.io.IOException

/**
 * Writes one frame, trying again while the Bluetooth stack's queue is briefly busy (e.g. STOP right before a new
 * frame). Blocks the BLE thread meanwhile.
 */
class WriteRetry(@Suppress("UNUSED_PARAMETER") mayMove: (ByteArray) -> Boolean = { true }, private val sleep: (Long) -> Unit = Thread::sleep) {
    fun send(frame: ByteArray, write: (ByteArray) -> Boolean) {
        repeat(TRIES) {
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
