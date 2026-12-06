package dev.santi.bed.ble

import android.content.Context
import android.os.Handler
import dev.santi.bed.BedPrefs

/** Flavor "real": the bed over Bluetooth LE. */
object Links {
    const val SIMULATED = false

    /** Status queries between motor frames during a hold (spec 009). Real bed: on, pending the hub's check (A-25);
     *  set to false here if the bed stutters while a key is held. */
    const val HOLD_QUERIES = true

    fun create(ctx: Context, handler: Handler, prefs: BedPrefs, cb: LinkCallbacks): BedLink =
        BleLink(ctx, handler, prefs, cb.onState, cb.onFound, cb.onLinkLost, cb.onNotify, cb.mayMove)
}
