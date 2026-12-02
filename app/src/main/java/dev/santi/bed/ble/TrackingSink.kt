package dev.santi.bed.ble

import android.os.SystemClock
import android.util.Log
import bed.core.BedCommand
import bed.core.FrameSink
import bed.core.Frames

const val NOTIFY_TAG = "BedNotify"

/**
 * Passes frames to the bed and remembers the last real key sent (not STOP, not the status
 * query), so each notification can be logged with the command that preceded it.
 * Logs each new frame as "tx=<name>" (motor repeats are logged once).
 */
class TrackingSink(private val inner: FrameSink, private val clock: () -> Long = SystemClock::uptimeMillis) : FrameSink {
    private val names = BedCommand.entries.associate { it.hex to it.name } +
        mapOf(Frames.ALL_MASSAGE_OFF to "ALL_MASSAGE_OFF", Frames.STATUS_QUERY to "STATUS_QUERY")
    private var lastLogged: String? = null
    private var lastKeyAt = 0L

    var lastKey: String? = null
        private set

    val msSinceKey: Long? get() = lastKey?.let { clock() - lastKeyAt }

    override fun send(frame: ByteArray) {
        inner.send(frame)
        val hex = frame.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val name = names[hex] ?: hex
        if (name != lastLogged) Log.i(NOTIFY_TAG, "tx=$name")
        lastLogged = name
        if (name != "STOP" && name != "STATUS_QUERY") {
            if (name != lastKey) lastKeyAt = clock()
            lastKey = name
        }
    }
}
