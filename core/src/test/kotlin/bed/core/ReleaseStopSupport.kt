package bed.core

import bed.core.BedCommand.FLAT
import bed.core.BedCommand.FOOT_UP
import bed.core.BedCommand.HEAD_UP
import kotlin.test.assertEquals

/**
 * Spec 024 helpers: every end of a hold (section 2 "In"), each happening at [end] with finger 0 on Subir cabeza (and finger 1
 * on Subir pies for two keys). Bluetooth starts refusing at [end]; the fingers still down lift 19 s later.
 */
class HoldEnd(val name: String, val end: Long = 1_000, val play: RemoteRig.() -> Unit)

private fun RemoteRig.headUp() = at(0) { down(0, HEAD_UP) }

/** Two keys held: Subir cabeza from 0, Subir pies from 150 (combined frames at 150, 450, 750, 1050...). */
private fun RemoteRig.twoKeys() {
    headUp()
    at(150) { down(1, FOOT_UP) }
}

val HOLD_ENDS: List<HoldEnd> = listOf(
    HoldEnd("release") { headUp(); at(1_000) { up(0) } },
    HoldEnd("lift one of two, the other key's frame refused") { twoKeys(); at(1_000) { up(1) } },
    HoldEnd("lift the last of two") { twoKeys(); at(500) { up(1) }; at(1_000) { up(0) } },
    HoldEnd("third finger") { twoKeys(); at(1_000) { down(2, null) } },
    HoldEnd("second finger on empty space") { headUp(); at(1_000) { down(1, null) } },
    HoldEnd("ACTION_CANCEL") { headUp(); at(1_000) { cancelTouch() } },
    HoldEnd("screen goes off mid-hold") { headUp(); at(1_000) { screenOn = false } },
    HoldEnd("refused motor frame (the tick at 1200)") { headUp() },
    HoldEnd("a preset's closing STOP") { at(900) { down(0, FLAT) }; at(950) { up(0) } },
    HoldEnd("60 s cap", end = 59_800) { headUp() }, // last tick at 59 700, cap STOP at 60 000
) + WHY_STOPS.map { s -> HoldEnd(s.name) { headUp(); s.go(this, 1_000) } }

/** Lifts every finger still down, last one first. */
fun RemoteRig.liftAll() = fingersDown.toList().reversed().forEach { up(it) }

/** [e] with Bluetooth refusing every write from its end for [ms]; the fingers still down lift 19 s after the end. */
fun RemoteRig.busyEnd(e: HoldEnd, ms: Long): RemoteRig = apply {
    at(e.end) { refuseUntil = e.end + ms }
    e.play(this)
    at(e.end + 19_000) { liftAll() }
}

/** Every write tried, with its time. */
fun RemoteRig.tries(hex: String? = null): MutableList<Long> {
    val tried = mutableListOf<Long>()
    val before = onAttempt
    onAttempt = { h, ok -> before(h, ok); if (hex == null || h == hex) tried += looper.now() }
    return tried
}

/** Release of Subir cabeza at 1000 with Bluetooth refusing until [busyUntil]. */
fun RemoteRig.busyRelease(busyUntil: Long): RemoteRig = busyEnd(HOLD_ENDS[0], busyUntil - 1_000)

/** Since [from], exactly one frame reached the bed: STOP, within 40 ms after [freeAt]. */
fun RemoteRig.assertOnlyStop(from: Long, freeAt: Long, what: String) {
    val sent = sentFrom(from)
    assertEquals(listOf(STOP_HEX), sent.map { it.second }, "$what: $sent")
    assertInRange(freeAt..freeAt + 40, sent[0].first, "$what: the STOP")
}

fun RemoteRig.shownTimes(): List<Long> = stopNotSent.filter { it.second }.map { it.first }

/** "No se pudo parar" never shown. */
fun RemoteRig.assertNeverShown(what: String) = assertEquals(emptyList(), shownTimes(), "$what: 'No se pudo parar' shown")

/** The app leaves the screen and lets go of the link, as BedViewModel.onBackground does; back at [back]. */
fun RemoteRig.background(from: Long, back: Long) {
    at(from) {
        remote.stop("pause")
        remote.dropPresses()
        looper.post {
            remote.stopMotion()
            ready = false
            remote.onConnected(false)
        }
    }
    at(back) { reconnect() }
}

/**
 * [BedRemote] whose stops and lifts never reach the controller (like [SilentRig]), with the production [WriteRetry] and a
 * Bluetooth that refuses until [refuseUntil]: only the finger watchdog at the next 300 ms tick can end the hold (spec 018).
 */
class BusyWatchdogRig {
    val looper = FakeLooper()
    var refuseUntil = 0L
    var endsLost = false
    val sent = mutableListOf<Pair<Long, String>>()
    val stopNotSent = mutableListOf<Pair<Long, Boolean>>()
    private val retry = WriteRetry(mayMove = { remote.mayMove(it) }, sleep = looper::sleep)

    val remote: BedRemote = BedRemote(
        queue = object : BleQueue {
            override fun post(block: () -> Unit) = looper.post(block)
            override fun postFirst(block: () -> Unit) { if (!endsLost) looper.postFirst(block) }
        },
        scheduler = looper,
        sink = FrameSink { f -> retry.send(f) { write(it.toHex()) } },
        ready = { true },
        onStopNotSent = { stopNotSent += looper.now() to it },
    )

    init { remote.onConnected(true) }

    private fun write(hex: String): Boolean {
        if (looper.now() < refuseUntil) return false
        sent += looper.now() to hex
        return true
    }

    fun at(t: Long, block: BusyWatchdogRig.() -> Unit) = looper.ui(t) { block() }

    fun run(until: Long): BusyWatchdogRig = apply { looper.runTo(until) }

    /** Finger 0 down on [key] and the screen presses it. */
    fun hold(key: BedCommand) {
        remote.onTouch(TouchAction.DOWN, 0, eventTime = looper.now())
        remote.press(key)
        remote.onTouchDone()
    }

    /** Finger 0 lifts; with [endsLost] nothing tells the controller. */
    fun lift() {
        remote.onTouch(TouchAction.UP, 0, eventTime = looper.now())
        remote.onTouchDone()
    }
}
