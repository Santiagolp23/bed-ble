package dev.santi.bed.ble

import android.content.Context
import android.os.Handler
import dev.santi.bed.BedPrefs

/** Flavor "real": the bed over Bluetooth LE. */
object Links {
    const val SIMULATED = false

    fun create(ctx: Context, handler: Handler, prefs: BedPrefs, cb: LinkCallbacks): BedLink =
        BleLink(ctx, handler, prefs, cb.onState, cb.onFound, cb.onLinkLost, cb.onNotify)
}
