package dev.santi.bed.ble

import android.content.Context
import android.os.Handler
import android.util.Log
import bed.core.FakeBed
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

    fun create(ctx: Context, handler: Handler, prefs: BedPrefs, cb: LinkCallbacks): BedLink {
        val fake = FakeBed(
            HandlerScheduler(handler),
            log = { Log.i(SIM_TAG, it) },
            notify = cb.onNotify, // FakeBed schedules replies on the BLE thread already
        )
        bed = fake
        fake.start()
        return SimLink(handler, cb, fake)
    }
}

const val SIM_TAG = "BedSim"
private const val CONNECT_MS = 300L

/** Behaves like BleLink seen from the app: connects in the foreground, lets go in the background. */
private class SimLink(private val handler: Handler, private val cb: LinkCallbacks, private val bed: FakeBed) : BedLink {
    private var foreground = false
    private val connect = Runnable {
        if (foreground) {
            isReady = true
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
            cb.onState(LinkState.PAUSED)
        }
    }

    override fun start() {
        if (foreground && isReady) cb.onState(LinkState.CONNECTED)
    }

    override fun send(frame: ByteArray) {
        if (!isReady) throw IOException("not connected")
        bed.receive(frame)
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
