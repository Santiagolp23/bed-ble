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
import bed.core.BedController
import bed.core.ControllerEvent
import bed.core.Frames
import bed.core.HoldQueries
import bed.core.HoldWatch
import bed.core.KeyAreas
import bed.core.PositionPercent
import bed.core.Kind
import bed.core.MassageModel
import bed.core.MassageState
import bed.core.NotifyLog
import bed.core.PararPolicy
import bed.core.StatusDecoder
import bed.core.StatusPoller
import bed.core.TouchAction
import bed.core.TouchGuard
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
            onLinkLost = { controller.linkLost() },
            onNotify = ::onNotify,
        ),
    )
    private val tx = TrackingSink(link)
    private val power = app.getSystemService(PowerManager::class.java)

    /** False once the screen goes off (power button, timeout): a hold ends there (spec 011, AC-42). */
    private fun screenOn(): Boolean = power?.isInteractive != false

    private val controller: BedController =
        BedController(
            tx,
            scheduler,
            mayContinue = ::mayContinue, // checked before every motor frame (the 300 ms tick)
            onMotorFrame = { if (Links.HOLD_QUERIES) holdQueries.onMotorFrame() },
            onStopSent = { holdQueries.onStop() },
            listener = ::onEvent,
        )

    /** Positions keep updating during a hold: one query a second, between motor frames (spec 009). */
    private val holdQueries = HoldQueries(scheduler, holding = { controller.held.isNotEmpty() }, sendQuery = ::sendQuery)

    /** Between frames: the screen is checked every 25 ms while a motor is held; off -> STOP at once (spec 011). */
    private val holdWatch = HoldWatch(
        scheduler,
        holding = { controller.held.isNotEmpty() },
        screenOn = ::screenOn,
        onScreenOff = {
            Log.i(UI_TAG, "cancel=${heldNames()} why=screen-off (screen off mid-hold: STOP)")
            controller.cancel()
        },
    )

    /**
     * The raw window touch stream, fed by [MainActivity] before Compose (spec 011 round 2, hub v0.1.59 c1b: a cut
     * gesture left HEAD_UP running 58 s). A cancel, a new touch or the held finger's lift ends the hold at once.
     */
    val touchGuard = TouchGuard(::onTouchEnd)
    private var rawAt = 0L // event time of the raw event being fed (UI thread), for the cancel log line
    private var rawSeq = 0L // raw events fed so far (UI thread)
    private var cancelSeq = -1L // the raw event whose cut already posted a cancel: two holds cut at once, one STOP
    private val keyAreas = KeyAreas() // UI thread: a second finger on a motor key keeps the first hold (AC-57)

    override fun onMotorKeyBounds(cmd: BedCommand, l: Float, t: Float, r: Float, b: Float) = keyAreas.set(cmd, l, t, r, b)

    private fun heldNames() = controller.held.joinToString("+") { it.name }.ifEmpty { controller.active?.name ?: "null" }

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
        rawAt = ev.eventTime
        rawSeq++
        val (x, y) = ev.getX(ev.actionIndex) to ev.getY(ev.actionIndex)
        val onKey = action == TouchAction.POINTER_DOWN && keyAreas.at(x, y) != null
        if (action != TouchAction.MOVE && touchGuard.bound) {
            Log.i(UI_TAG, "touch=$action id=$id x=${x.toInt()} y=${y.toInt()} t=${ev.eventTime} key=$onKey")
        }
        touchGuard.onTouch(action, id, onMotorKey = onKey)
    }

    /** UI thread, from [touchGuard]: the held finger lifted (release) or the gesture was cut (STOP first in the queue). */
    private fun onTouchEnd(cmd: BedCommand, why: String) {
        if (why == "up") {
            Log.i(UI_TAG, "release=${cmd.name} src=window t=$rawAt")
            postFirst { controller.release(cmd) }
        } else {
            Log.i(UI_TAG, "cancel=${cmd.name} why=$why t=$rawAt seen=${SystemClock.uptimeMillis()}")
            if (cancelSeq == rawSeq) return // the other hold of the same cut: its STOP is already first in the queue
            cancelSeq = rawSeq
            postFirst { if (link.isReady) controller.cancel() else controller.linkLost() }
        }
    }

    /** Before every motor frame: the screen is on and the finger that pressed is still down (AC-49 watchdog). */
    private fun mayContinue(): Boolean {
        val held = controller.held
        if (!screenOn()) {
            Log.i(UI_TAG, "cancel=${heldNames()} why=screen-off")
            return false
        }
        // Every held key's own finger must still be down; one gone without its lift reaching us: stop all (AC-59).
        if (held.isEmpty() || !held.all(touchGuard::stillHeld)) {
            Log.i(UI_TAG, "cancel=${heldNames()} why=watchdog")
            return false
        }
        return true
    }
    private val massage = MassageModel()
    private var shown = newMassageState()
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
            is ControllerEvent.Started -> _ui.update { it.copy(active = controller.active, held = controller.held, message = null) }
            is ControllerEvent.Released -> _ui.update { it.copy(active = controller.active, held = controller.held) }
            ControllerEvent.Stopped -> _ui.update { it.copy(active = null, held = emptySet()) }
            is ControllerEvent.CapReached -> _ui.update { it.copy(active = null, held = emptySet(), message = R.string.msg_cap) }
            is ControllerEvent.SendFailed -> _ui.update { it.copy(active = null, held = emptySet(), message = R.string.msg_send_failed) }
        }
        when {
            e is ControllerEvent.Released -> touchGuard.unbind(e.cmd)
            e !is ControllerEvent.Started || e.cmd.kind != Kind.MOTOR -> touchGuard.unbind()
        }
    }

    private fun onLinkState(s: LinkState) {
        _ui.update { it.copy(link = s) }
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

    override fun press(cmd: BedCommand) {
        Log.i(UI_TAG, "tap=${cmd.name}") // UI thread, on touch down: start of the latency measurement
        val finger = touchGuard.current() // the finger pressing now (UI thread, same event)
        post {
            if (!link.isReady) return@post
            // A second motor key while the first one's finger is still down: hold both (spec 013, AC-54).
            val alongside = cmd.kind == Kind.MOTOR && controller.held.isNotEmpty() && cmd !in controller.held &&
                touchGuard.held().isNotEmpty()
            if (cmd.kind == Kind.MOTOR && !touchGuard.bind(cmd, finger, alongside)) {
                // That finger was already gone, or a third finger: no motor frame, everything stops (AC-58).
                Log.i(UI_TAG, "cancel=${cmd.name} why=no-finger held=${heldNames()}")
                controller.cancel()
                return@post
            }
            if (alongside) Log.i(UI_TAG, "add=${cmd.name} held=${heldNames()}")
            if (alongside) controller.add(cmd) else controller.press(cmd) // the frame goes out first; the screen follows
            if (cmd.kind == Kind.MOTOR) holdWatch.onHoldStart()
            if (cmd.name.startsWith("MASSAGE_")) {
                massage.onSent(cmd)
                shown.onKey(cmd)
                poller.afterMassageCommand()
            }
        }
    }

    /**
     * PARAR: STOP plus the absolute all-massage-off frame (see [PararPolicy]).
     * Never the on/off toggle: from an unknown state it could turn massage ON.
     */
    override fun stopAll() {
        Log.i(UI_TAG, "tap=STOP")
        postFirst { stopAllNow() }
    }

    private fun stopAllNow() {
        if (!link.isReady) {
            controller.linkLost()
            return
        }
        val massageOff = PararPolicy.sendMassageOff(massage, shown.status, StatusDecoder.VERIFIED)
        controller.stopAll(massageOff)
        if (massageOff) {
            massage.onMassageOff()
            shown.onAllOff()
            poller.afterMassageCommand()
        }
    }

    /** STOP goes out inside release(), at once (spec 011: <= 100 ms after the finger lifts). */
    override fun release(cmd: BedCommand) {
        Log.i(UI_TAG, "release=${cmd.name}")
        post { controller.release(cmd) }
    }

    /** Compose's own gesture end that is not a lift (slid off, key gone, coroutine cancelled). */
    override fun stop() = stop("gesture")

    /** STOP now: [why] = gesture, pause, focus, screen-off. Logged as `cancel=<KEY>` when a key was held. */
    fun stop(why: String) = postFirst {
        controller.active?.let { Log.i(UI_TAG, "cancel=${heldNames()} why=$why") }
        if (link.isReady) controller.cancel() else controller.linkLost()
    }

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

    /**
     * STOP and PARAR jump the queue: anything already waiting on the BLE thread (a key's frame, a status query)
     * runs after them (spec 008).
     */
    private fun postFirst(block: () -> Unit) { handler.postAtFrontOfQueue(block) }

    private fun post(block: () -> Unit) { handler.post(block) }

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
