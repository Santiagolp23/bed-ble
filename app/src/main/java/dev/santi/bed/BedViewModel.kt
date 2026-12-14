package dev.santi.bed

import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.PowerManager
import android.os.HandlerThread
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import bed.core.BedCommand
import bed.core.BedRemote
import bed.core.BleQueue
import bed.core.ControllerEvent
import bed.core.Frames
import bed.core.HoldQueries
import bed.core.KeyAreas
import bed.core.PositionPercent
import bed.core.MassageModel
import bed.core.MassageState
import bed.core.NotifyLog
import bed.core.PararPolicy
import bed.core.StatusDecoder
import bed.core.StatusPoller
import bed.core.TouchAction
import bed.core.MassageStatus
import dev.santi.bed.ble.BedLink
import dev.santi.bed.ble.LinkCallbacks
import dev.santi.bed.ble.Links
import dev.santi.bed.ble.FoundBed
import dev.santi.bed.ble.HandlerScheduler
import dev.santi.bed.ble.LinkState
import dev.santi.bed.ble.NOTIFY_TAG
import dev.santi.bed.ble.TrackingSink
import android.util.Log
import android.view.MotionEvent
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * Massage state for the panel: [fromBed] = the bed's report (or the instant prediction it is about to
 * confirm); [stale] = no reply for more than 5 s.
 */
data class MassageView(
    val status: MassageStatus = MassageStatus.UNKNOWN,
    val fromBed: Boolean = false,
    val stale: Boolean = false,
    /** A mode/intensity key waiting for the bed's answer: that field shows "…" (no guessed value, spec 006). */
    val pending: BedCommand? = null,
)

data class UiState(
    val link: LinkState = LinkState.SEARCHING,
    val found: List<FoundBed> = emptyList(),
    val active: BedCommand? = null,
    @param:StringRes val message: Int? = null,
    val massage: MassageView = MassageView(),
    /** Head/foot position from the bed's status reply (raw units; the screen shows percent, spec 013), null until known. */
    val positions: bed.core.BedPositions? = null,
    /** Motor keys held now (0, 1 or 2, spec 013): all of them are lit. */
    val held: Set<BedCommand> = emptySet(),
    /** The last PARAR did not reach the bed (spec 019). */
    val pararNotArrived: Boolean = false,
    /** A STOP that is not PARAR could not be sent in its 10 s (spec 024). */
    val stopNotSent: Boolean = false,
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

    /** Window bounds of a motor key, so a second finger on it keeps the first hold (spec 013 AC-57). */
    fun onMotorKeyBounds(cmd: BedCommand, l: Float, t: Float, r: Float, b: Float) {}
}

/**
 * Owns the BLE thread. Every call into [BleLink] and [BedController] is posted to that one
 * thread, so the safety logic in bed.core never sees two callers at once.
 */
private const val UI_TAG = "BedUi"
private const val QUERY_GAP_MS = 3_000L // more than one 2 s poll period without a query

class BedViewModel(app: Application) : AndroidViewModel(app), BedActions {
    private val thread = HandlerThread("bed-ble").apply { start() }
    private val handler = Handler(thread.looper)
    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui

    private val scheduler = HandlerScheduler(handler)
    private val link: BedLink = Links.create(
        app,
        handler,
        BedPrefs(app),
        LinkCallbacks(
            onState = ::onLinkState,
            onFound = { list -> _ui.update { it.copy(found = list) } },
            onLinkLost = { remote.linkLost() },
            onNotify = ::onNotify,
            mayMove = { remote.mayMove(it) },
        ),
    )
    private val tx = TrackingSink(link)
    private val power = app.getSystemService(PowerManager::class.java)

    /** False once the screen goes off (power button, timeout): a hold ends there (spec 011, AC-42). */
    private fun screenOn(): Boolean = power?.isInteractive != false

    private val queue = object : BleQueue {
        override fun post(block: () -> Unit) { handler.post(block) }
        override fun postFirst(block: () -> Unit) { handler.postAtFrontOfQueue(block) }
    }

    /** Fingers, presses and stops (core, so their ordering is tested). */
    private val remote: BedRemote = BedRemote(
        queue,
        scheduler,
        tx,
        ready = { link.isReady },
        screenOn = ::screenOn,
        onMotorFrame = { if (Links.HOLD_QUERIES) holdQueries.onMotorFrame() },
        onStopSent = { holdQueries.onStop() },
        onEvent = ::onEvent,
        massageOff = { PararPolicy.sendMassageOff(massage, shown.status, StatusDecoder.VERIFIED) },
        onPressed = ::onPressed,
        onAllOff = {
            massage.onMassageOff()
            shown.onAllOff()
            poller.afterMassageCommand()
        },
        elapsed = SystemClock::elapsedRealtime, // counts phone sleep, unlike the scheduler's uptime
        // message: an older "Se detuvo todo" must not come back once this one goes
        onNotArrived = { v -> _ui.update { it.copy(pararNotArrived = v, message = null) } },
        log = { Log.i(UI_TAG, it) },
        // same: "Se detuvo todo" would deny it
        onStopNotSent = { v -> _ui.update { it.copy(stopNotSent = v, message = if (v) null else it.message) } },
    )

    /** Positions keep updating during a hold: one query a second, between motor frames (spec 009). */
    private val holdQueries = HoldQueries(scheduler, holding = { remote.held.isNotEmpty() }, sendQuery = ::sendQuery)

    private val keyAreas = KeyAreas() // UI thread: a second finger on a motor key keeps the first hold (AC-57)

    override fun onMotorKeyBounds(cmd: BedCommand, l: Float, t: Float, r: Float, b: Float) = keyAreas.set(cmd, l, t, r, b)

    /** UI thread, every MotionEvent the window gets, before the views see it. */
    fun onRawTouch(ev: MotionEvent) {
        val action = when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> TouchAction.DOWN
            MotionEvent.ACTION_POINTER_DOWN -> TouchAction.POINTER_DOWN
            MotionEvent.ACTION_MOVE -> TouchAction.MOVE
            MotionEvent.ACTION_POINTER_UP -> TouchAction.POINTER_UP
            MotionEvent.ACTION_UP -> TouchAction.UP
            MotionEvent.ACTION_CANCEL -> TouchAction.CANCEL
            else -> TouchAction.OTHER
        }
        val id = ev.getPointerId(ev.actionIndex)
        val (x, y) = ev.getX(ev.actionIndex) to ev.getY(ev.actionIndex)
        val onKey = action == TouchAction.POINTER_DOWN && keyAreas.at(x, y) != null
        if (action != TouchAction.MOVE && remote.touchBound) {
            Log.i(UI_TAG, "touch=$action id=$id x=${x.toInt()} y=${y.toInt()} t=${ev.eventTime} key=$onKey")
        }
        remote.onTouch(action, id, onMotorKey = onKey, eventTime = ev.eventTime)
    }

    /** UI thread, once the screen has handled that event. */
    fun onRawTouchDone() = remote.onTouchDone()

    private val massage = MassageModel()
    private var shown = newMassageState()
    private val poller = StatusPoller(scheduler, busy = { remote.busy }, sendQuery = ::sendQuery)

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
            is ControllerEvent.Started -> _ui.update { it.copy(active = remote.active, held = remote.held, message = null) }
            is ControllerEvent.Released -> _ui.update { it.copy(active = remote.active, held = remote.held) }
            ControllerEvent.Stopped -> _ui.update { it.copy(active = null, held = emptySet()) }
            is ControllerEvent.CapReached -> _ui.update { it.copy(active = null, held = emptySet(), message = R.string.msg_cap) }
            // "Se detuvo todo" is not true while the STOP is still being retried (spec 024): then "No se pudo parar" or nothing.
            is ControllerEvent.SendFailed -> _ui.update {
                it.copy(active = null, held = emptySet(), message = if (remote.stopPending) it.message else R.string.msg_send_failed)
            }
        }
    }

    private fun onLinkState(s: LinkState) {
        _ui.update { it.copy(link = s) }
        remote.onConnected(s == LinkState.CONNECTED)
        if (s == LinkState.CONNECTED) {
            massage.reset() // a new connection: we no longer know what the bed is doing
            shown = newMassageState()
            publishMassage(shown.status, shown.source)
            poller.start()
        } else {
            poller.stop()
        }
    }

    private fun newMassageState() = MassageState(SystemClock::uptimeMillis, onChange = ::publishMassage)

    private var lastQueryAt = 0L

    private fun sendQuery() {
        val now = SystemClock.uptimeMillis()
        // The regular poller skips while busy (one-shots, holds without HoldQueries); that silence is ours (B4).
        if (now - lastQueryAt > QUERY_GAP_MS) shown.restartSilence()
        lastQueryAt = now
        shown.tick()
        if (link.isReady && runCatching { tx.send(Frames.bytes(Frames.STATUS_QUERY)) }.isSuccess) shown.onQuerySent()
    }

    /** Every notification goes to logcat (tag BedNotify) with its decoded state. */
    private fun onNotify(bytes: ByteArray) {
        val hex = bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val decoded = StatusDecoder.decode(bytes)
        val positions = StatusDecoder.positions(bytes)
        val summary = if (decoded == MassageStatus.UNKNOWN) null else decoded.summary() +
            (positions?.let { " hpos=${it.head} fpos=${it.foot}" } ?: "")
        Log.i(NOTIFY_TAG, NotifyLog.line(hex, tx.lastKey, tx.msSinceKey, summary))
        shown.onReply(decoded)
        if (positions != null && positions != _ui.value.positions) {
            val head = PositionPercent.head(positions.head)
            val foot = PositionPercent.foot(positions.foot)
            Log.i(UI_TAG, "pos head=${positions.head} foot=${positions.foot} pct=${head.value}/${foot.value}")
            // The maxima are the lower of two readings (spec 015 AC-65): a reading above one shows 100 % and is logged.
            if (head.overMax) Log.i(UI_TAG, "pos-over-max head=${positions.head} max=${PositionPercent.HEAD_MAX}")
            if (foot.overMax) Log.i(UI_TAG, "pos-over-max foot=${positions.foot} max=${PositionPercent.FOOT_MAX}")
            _ui.update { it.copy(positions = positions) }
        }
    }

    /** Called by [MassageState] whenever what the screen shows changes; logged as BedUi for latency checks. */
    private fun publishMassage(status: MassageStatus, source: MassageState.Source) {
        Log.i(UI_TAG, "state ${status.uiSummary()} src=$source")
        val view = MassageView(
            status = status,
            fromBed = source == MassageState.Source.BED || source == MassageState.Source.PREDICTED,
            stale = source == MassageState.Source.STALE,
            pending = shown.pending,
        )
        _ui.update { it.copy(massage = view) }
    }

    override fun press(cmd: BedCommand) = remote.press(cmd)

    /** BLE thread: a key went out. */
    private fun onPressed(cmd: BedCommand) {
        if (!cmd.massages) return
        massage.onSent(cmd)
        shown.onKey(cmd)
        poller.afterMassageCommand()
    }

    override fun stopAll() = remote.stopAll()

    override fun release(cmd: BedCommand) = remote.release(cmd)

    /** Compose's own gesture end that is not a lift (slid off, key gone, coroutine cancelled). */
    override fun stop() = stop("gesture")

    /** STOP now: [why] = gesture, pause, focus, screen-off. */
    fun stop(why: String) = remote.stop(why)

    fun onForeground() = post { link.setForeground(true) }

    fun onBackground() {
        remote.dropPresses()
        post {
            poller.stop()
            remote.stopMotion()
            link.setForeground(false)
        }
    }

    override fun onPermissionsChanged() = post { link.start() }

    override fun choose(bed: FoundBed) = post { link.choose(bed.address) }

    override fun changeBed() {
        remote.dropPresses()
        post {
            remote.stopMotion()
            link.forgetBed()
        }
    }

    override fun dismissMessage() = _ui.update { it.copy(message = null) }

    private fun post(block: () -> Unit) { handler.post(block) }

    override fun onCleared() {
        runCatching { getApplication<Application>().unregisterReceiver(btReceiver) }
        handler.post {
            poller.stop()
            if (link.isReady) runCatching { remote.stopMotion() }
            link.shutdown()
            thread.quitSafely()
        }
    }
}
