package dev.santi.bed

import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.HandlerThread
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import bed.core.BedCommand
import bed.core.BedController
import bed.core.ControllerEvent
import bed.core.Frames
import bed.core.MassageModel
import bed.core.NotifyLog
import bed.core.PararPolicy
import bed.core.StatusDecoder
import bed.core.StatusPoller
import bed.core.MassageStatus
import dev.santi.bed.ble.BleLink
import dev.santi.bed.ble.FoundBed
import dev.santi.bed.ble.HandlerScheduler
import dev.santi.bed.ble.LinkState
import dev.santi.bed.ble.NOTIFY_TAG
import dev.santi.bed.ble.TrackingSink
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Massage state for the panel. [fromBed] false = only the app's record of what it sent. */
data class MassageView(val status: MassageStatus = MassageStatus.UNKNOWN, val fromBed: Boolean = false)

data class UiState(
    val link: LinkState = LinkState.SEARCHING,
    val found: List<FoundBed> = emptyList(),
    val active: BedCommand? = null,
    @param:StringRes val message: Int? = null,
    val massage: MassageView = MassageView(),
)

/** What the screen can ask for. [BedViewModel] is the real one; UI tests use a recorder. */
interface BedActions {
    fun press(cmd: BedCommand)
    fun release(cmd: BedCommand)
    /** Stop motion only (finger cancelled, app paused). Massage keeps running. */
    fun stop()

    /** PARAR: stop motion and turn massage off. */
    fun stopAll()
    fun onPermissionsChanged()
    fun choose(bed: FoundBed)
    fun changeBed()
    fun dismissMessage()
}

/**
 * Owns the BLE thread. Every call into [BleLink] and [BedController] is posted to that one
 * thread, so the safety logic in bed.core never sees two callers at once.
 */
class BedViewModel(app: Application) : AndroidViewModel(app), BedActions {
    private val thread = HandlerThread("bed-ble").apply { start() }
    private val handler = Handler(thread.looper)
    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui

    private val scheduler = HandlerScheduler(handler)
    private val link = BleLink(
        ctx = app,
        handler = handler,
        prefs = BedPrefs(app),
        onState = ::onLinkState,
        onFound = { list -> _ui.update { it.copy(found = list) } },
        onLinkLost = { controller.linkLost() },
        onNotify = ::onNotify,
    )
    private val tx = TrackingSink(link)
    private val controller: BedController = BedController(tx, scheduler, listener = ::onEvent)
    private val massage = MassageModel()
    private var bedStatus: MassageStatus? = null // only set once StatusDecoder.VERIFIED
    private val poller = StatusPoller(scheduler, busy = { controller.busy }, sendQuery = ::sendQuery)

    private val btReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> link.onBluetoothOff()
                BluetoothAdapter.STATE_ON -> link.start()
            }
        }
    }

    init {
        ContextCompat.registerReceiver(
            app, btReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), null, handler,
            ContextCompat.RECEIVER_EXPORTED, // protected system broadcast: only the Bluetooth stack can send it
        )
    }

    private fun onEvent(e: ControllerEvent) {
        when (e) {
            is ControllerEvent.Started -> _ui.update { it.copy(active = e.cmd, message = null) }
            ControllerEvent.Stopped -> _ui.update { it.copy(active = null) }
            is ControllerEvent.CapReached -> _ui.update { it.copy(active = null, message = R.string.msg_cap) }
            is ControllerEvent.SendFailed -> _ui.update { it.copy(active = null, message = R.string.msg_send_failed) }
        }
    }

    private fun onLinkState(s: LinkState) {
        _ui.update { it.copy(link = s) }
        if (s == LinkState.CONNECTED) {
            massage.reset() // a new connection: we no longer know what the bed is doing
            bedStatus = null
            publishMassage()
            poller.start()
        } else {
            poller.stop()
        }
    }

    private fun sendQuery() {
        if (link.isReady) runCatching { tx.send(hexToBytes(Frames.STATUS_QUERY)) }
    }

    /** Every notification goes to logcat (tag BedNotify) so the reply format can be decoded. */
    private fun onNotify(bytes: ByteArray) {
        val hex = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        Log.i(NOTIFY_TAG, NotifyLog.line(hex, tx.lastKey, tx.msSinceKey, StatusDecoder.candidate(bytes)))
        val decoded = StatusDecoder.decode(bytes)
        if (StatusDecoder.VERIFIED && decoded != MassageStatus.UNKNOWN) {
            bedStatus = decoded
            publishMassage()
        }
    }

    private fun publishMassage() {
        val view = bedStatus?.let { MassageView(it, fromBed = true) }
            ?: MassageView(MassageStatus(on = massage.on, timerMin = null, head = null, foot = null), fromBed = false)
        _ui.update { it.copy(massage = view) }
    }

    override fun press(cmd: BedCommand) = post {
        if (!link.isReady) return@post
        controller.press(cmd)
        if (cmd.name.startsWith("MASSAGE_")) {
            massage.onSent(cmd)
            poller.afterMassageCommand()
            publishMassage()
        }
    }

    /**
     * PARAR: STOP plus the absolute all-massage-off frame (see [PararPolicy]).
     * Never the on/off toggle: from an unknown state it could turn massage ON.
     */
    override fun stopAll() = post {
        if (!link.isReady) {
            controller.linkLost()
            return@post
        }
        val massageOff = PararPolicy.sendMassageOff(massage, bedStatus, StatusDecoder.VERIFIED)
        controller.stopAll(massageOff)
        if (massageOff) {
            massage.onMassageOff()
            poller.afterMassageCommand()
        }
        publishMassage()
    }

    override fun release(cmd: BedCommand) = post { controller.release(cmd) }

    /** STOP now: finger cancelled, app paused, STOP button. Never an error when not connected. */
    override fun stop() = post { if (link.isReady) controller.cancel() else controller.linkLost() }

    fun onForeground() = post { link.setForeground(true) }

    fun onBackground() = post {
        poller.stop()
        if (link.isReady) controller.cancel() else controller.linkLost()
        link.setForeground(false)
    }

    override fun onPermissionsChanged() = post { link.start() }

    override fun choose(bed: FoundBed) = post { link.choose(bed.address) }

    override fun changeBed() = post {
        if (link.isReady) controller.cancel()
        link.forgetBed()
    }

    override fun dismissMessage() = _ui.update { it.copy(message = null) }

    private fun hexToBytes(hex: String) = ByteArray(hex.length / 2) { i -> hex.substring(2 * i, 2 * i + 2).toInt(16).toByte() }

    private fun post(block: () -> Unit) {
        handler.post(block)
    }

    override fun onCleared() {
        runCatching { getApplication<Application>().unregisterReceiver(btReceiver) }
        handler.post {
            poller.stop()
            if (link.isReady) runCatching { controller.cancel() }
            link.shutdown()
            thread.quitSafely()
        }
    }
}
