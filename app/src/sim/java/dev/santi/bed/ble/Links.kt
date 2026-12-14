package dev.santi.bed.ble

import android.content.Context
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import bed.core.FakeBed
import bed.core.WriteRetry
import dev.santi.bed.BedPrefs
import java.io.IOException

/** Flavor "sim": no Bluetooth at all; a [FakeBed] answers inside the app (tag BedSim logs every frame). */
object Links {
    const val SIMULATED = true

    /** Status queries between motor frames during a hold (spec 009). Real bed: on, pending the hub's check (A-25);
     *  set to false here if the bed stutters while a key is held. */
    const val HOLD_QUERIES = true

    /** The running simulated bed, for on-device tests (same process). */
    @Volatile
    var bed: FakeBed? = null
        private set

    /** Test fault (spec 017): the next write blocks the BLE thread this long, like a busy Bluetooth stack (only longer). */
    @Volatile
    var stallNextWriteMs = 0L

    /** Test fault (spec 017): drops the link now; it comes back [ms] later. */
    @Volatile
    var dropLink: (ms: Long) -> Unit = {}
        private set

    /** Test fault (spec 019): until this uptime the link refuses every write, like a busy Bluetooth stack (0 = not busy). */
    @Volatile
    var busyUntil = 0L
        private set

    /** Uptime when the link last became usable, 0 while it is not (spec 024: STOP is measured from here or busy's end). */
    @Volatile
    var readyAt = 0L
        internal set

    fun busyFor(ms: Long) {
        busyUntil = if (ms > 0) SystemClock.uptimeMillis() + ms else 0
    }

    fun create(ctx: Context, handler: Handler, prefs: BedPrefs, cb: LinkCallbacks): BedLink {
        val fake = FakeBed(
            HandlerScheduler(handler),
            log = { Log.i(SIM_TAG, it) },
            notify = cb.onNotify, // FakeBed schedules replies on the BLE thread already
        )
        bed = fake
        SimFaults.listen(ctx.applicationContext)
        fake.start()
        return SimLink(handler, cb, fake).also { link -> dropLink = { ms -> handler.post { link.drop(ms) } } }
    }
}

const val SIM_TAG = "BedSim"
private const val CONNECT_MS = 300L

/** Behaves like BleLink seen from the app: connects in the foreground, lets go in the background. */
private class SimLink(private val handler: Handler, private val cb: LinkCallbacks, private val bed: FakeBed) : BedLink {
    private var foreground = false
    private val writes = WriteRetry(cb.mayMove)
    private val connect = Runnable {
        if (foreground) {
            isReady = true
            Links.readyAt = SystemClock.uptimeMillis()
            cb.onState(LinkState.CONNECTED)
        }
    }

    override var isReady = false
        private set

    override fun setForeground(value: Boolean) {
        foreground = value
        handler.removeCallbacks(connect)
        if (value) {
            cb.onState(LinkState.CONNECTING)
            handler.postDelayed(connect, CONNECT_MS)
        } else {
            isReady = false
            Links.readyAt = 0
            cb.onState(LinkState.PAUSED)
        }
    }

    override fun start() {
        if (foreground && isReady) cb.onState(LinkState.CONNECTED)
    }

    override fun send(frame: ByteArray) {
        if (!isReady) throw IOException("not connected")
        writes.send(frame) {
            val stall = Links.stallNextWriteMs
            Links.stallNextWriteMs = 0
            if (stall > 0) Thread.sleep(stall)
            val free = SystemClock.uptimeMillis() >= Links.busyUntil
            if (free) bed.receive(it)
            free
        }
    }

    fun drop(ms: Long) {
        isReady = false
        Links.readyAt = 0
        handler.removeCallbacks(connect)
        cb.onLinkLost()
        cb.onState(LinkState.SEARCHING)
        handler.postDelayed(connect, ms)
    }

    override fun choose(address: String) = start()
    override fun forgetBed() = start()
    override fun onBluetoothOff() = Unit
    override fun shutdown() {
        foreground = false
        isReady = false
        handler.removeCallbacks(connect)
    }
}
