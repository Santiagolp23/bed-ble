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
import dev.santi.bed.ble.BleLink
import dev.santi.bed.ble.FoundBed
import dev.santi.bed.ble.HandlerScheduler
import dev.santi.bed.ble.LinkState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

data class UiState(
    val link: LinkState = LinkState.SEARCHING,
    val found: List<FoundBed> = emptyList(),
    val active: BedCommand? = null,
    @param:StringRes val message: Int? = null,
)

/** What the screen can ask for. [BedViewModel] is the real one; UI tests use a recorder. */
interface BedActions {
    fun press(cmd: BedCommand)
    fun release(cmd: BedCommand)
    fun stop()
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

    private val link = BleLink(
        ctx = app,
        handler = handler,
        prefs = BedPrefs(app),
        onState = { s -> _ui.update { it.copy(link = s) } },
        onFound = { list -> _ui.update { it.copy(found = list) } },
        onLinkLost = { controller.linkLost() },
    )
    private val controller: BedController = BedController(link, HandlerScheduler(handler), listener = ::onEvent)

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

    override fun press(cmd: BedCommand) = post { if (link.isReady) controller.press(cmd) }

    override fun release(cmd: BedCommand) = post { controller.release(cmd) }

    /** STOP now: finger cancelled, app paused, STOP button. Never an error when not connected. */
    override fun stop() = post { if (link.isReady) controller.cancel() else controller.linkLost() }

    fun onForeground() = post { link.setForeground(true) }

    fun onBackground() = post {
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

    private fun post(block: () -> Unit) {
        handler.post(block)
    }

    override fun onCleared() {
        runCatching { getApplication<Application>().unregisterReceiver(btReceiver) }
        handler.post {
            if (link.isReady) runCatching { controller.cancel() }
            link.shutdown()
            thread.quitSafely()
        }
    }
}
