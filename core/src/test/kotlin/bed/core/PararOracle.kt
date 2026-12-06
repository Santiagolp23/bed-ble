package bed.core

/**
 * INV-9's referee (spec 017), written from the spec with its own sequence numbers; it never looks at BedRemote's state.
 * It only sees what a person in the room would: fingers, stops, the link, and the frames written. When the exact moment
 * of a stop is open (cap, write failure) it takes the earliest, so a correct app is never blamed.
 */
class PararOracle(private val now: () -> Long) {
    private class Finger(val key: BedCommand?, val seq: Long, val connected: Boolean)
    private class Press(val cmd: BedCommand, val downSeq: Long)

    private var seq = 0L
    private var lastStop = 0L
    private var connected = true
    private val fingers = linkedMapOf<Int, Finger>()
    private val presses = mutableListOf<Press>() // motor keys on touch, presets on lift; only fingers that went down connected

    // the write being tried now
    private var tryHex = ""
    private var tries = 0
    private var trySeq = 0L

    val log = mutableListOf<String>()
    val seen = mutableSetOf<String>()
    var violation: String? = null
        private set

    val fingersDown: Set<Int> get() = fingers.keys

    /** A press is waiting in the BLE queue (the test counts them; only for the coverage check). */
    var queued = 0

    private fun note(what: String) {
        log += "${now()}:$what"
    }

    private fun fresh(f: Finger) = f.connected && f.seq > lastStop

    fun stop(what: String, at: Long = ++seq) {
        if (at > lastStop) lastStop = at
        note("STOP[$what]")
        seen += "stop:$what"
        if (tries > 0 && moves(tryHex)) seen += "stop during a moving retry"
        if (queued > 0) seen += "stop with a queued press"
    }

    fun down(id: Int, key: BedCommand?) {
        note("down$id(${key ?: "empty"})")
        seen += "down:${kindOf(key)}"
        val onMotor = fingers.values.any { it.key?.kind == Kind.MOTOR && fresh(it) }
        when {
            key == BedCommand.STOP -> stop("PARAR")
            onMotor && fingers.size >= 2 -> stop("third finger")
            onMotor && key?.kind != Kind.MOTOR -> stop("second finger")
        }
        val f = Finger(key, ++seq, connected)
        fingers[id] = f
        if (connected && key?.kind == Kind.MOTOR) presses += Press(key, f.seq)
    }

    fun up(id: Int) {
        note("up$id")
        seen += "up"
        val f = fingers.remove(id) ?: return
        if (f.connected && f.key in PRESETS) presses += Press(f.key!!, f.seq)
    }

    fun cancelTouch() {
        fingers.clear()
        stop("ACTION_CANCEL")
    }

    fun dropped() {
        connected = false
        stop("drop")
    }

    fun reconnected() {
        connected = true
        note("reconnected")
        seen += "reconnect"
        if (fingers.isNotEmpty()) seen += "reconnect with a finger down"
    }

    /** The app reported the cap: that stop began, at the earliest, with the first try of its STOP. */
    fun capReached() = stop("cap", at = trySeq)

    fun refuse(ms: Long) {
        note("refuse($ms)")
        seen += "refuse"
    }

    fun attempt(hex: String, ok: Boolean) {
        if (tries == 0 || hex != tryHex) {
            tryHex = hex
            tries = 0
            trySeq = ++seq
        }
        tries++
        if (ok) {
            tries = 0
            written(hex)
        } else if (tries == WriteRetry.TRIES) {
            stop("write failure")
            tries = 0
        }
    }

    private fun written(hex: String) {
        note("bed<$hex")
        if (!moves(hex)) return
        val freshCmds = presses.filter { it.downSeq > lastStop }.map { it.cmd }
        val bits = sentBits(hex)
        val ok = if (isMotorFrame(hex)) {
            val allowed = freshCmds.filter { it.kind == Kind.MOTOR }.fold(0) { a, c -> a or sentBits(c.lower())!! }
            bits!! and allowed.inv() == 0
        } else {
            freshCmds.any { it.lower() == hex }
        }
        if (!ok && violation == null) {
            violation = "t=${now()} the bed got $hex, but since the last stop the only fresh presses are $freshCmds"
        }
        if (ok && lastStop > 0) seen += if (isMotorFrame(hex)) "fresh motor after a stop" else "fresh preset after a stop"
    }

    private fun kindOf(key: BedCommand?) = when {
        key == null -> "empty"
        key == BedCommand.STOP -> "PARAR"
        key.kind == Kind.MOTOR -> "motor"
        key in PRESETS -> "preset"
        else -> "massage"
    }
}
