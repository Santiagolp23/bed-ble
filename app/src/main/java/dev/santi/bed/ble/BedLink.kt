package dev.santi.bed.ble

import bed.core.FrameSink

/** What the app needs from "the bed": the real BLE link (flavor real) or a simulated bed (flavor sim). */
interface BedLink : FrameSink {
    val isReady: Boolean
    fun setForeground(value: Boolean)
    fun start()
    fun choose(address: String)
    fun forgetBed()
    fun onBluetoothOff()
    fun shutdown()
}

/** Callbacks a link delivers on the BLE thread. */
class LinkCallbacks(
    val onState: (LinkState) -> Unit,
    val onFound: (List<FoundBed>) -> Unit,
    val onLinkLost: () -> Unit,
    val onNotify: (ByteArray) -> Unit,
    /** Asked before every write try (spec 017): false = a stop came, this frame must not move the bed. */
    val mayMove: (ByteArray) -> Boolean,
)

