package bed.core

/**
 * INV-10's referee (spec 019), written from the spec; it never looks at BedRemote's state, only at what a person in the
 * room would see: fingers, the link, and each write tried. Where the exact moment is open it takes the choice that never
 * blames a correct app. Other stops (focus, cap, second finger...) are INV-9's business ([PararOracle]).
 */
class PararArrivesOracle(private val now: () -> Long, private val elapsed: () -> Long) {
    private class Finger(val key: BedCommand?, val seq: Long, val connected: Boolean, val dead: Boolean)
    private class Press(val cmd: BedCommand, val downSeq: Long)

    private var seq = 0L
    private var connected = true
    private val fingers = linkedMapOf<Int, Finger>()
    private val presses = mutableListOf<Press>()
    private var spent = 0L // a finger up to this one may not move the bed: PARAR, third finger, PARAR stuck
    private var massageSpent = 0L // nor press a massage key: PARAR, PARAR stuck

    // --- the last PARAR ---
    private var pararAt: Long? = null // elapsed clock
    private var offTaken = false // massage-off accepted since the touch (or since the link dropped half-way)
    private var stopsAfterOff = 0
    private var otherStop = false // something else may have sent a STOP of its own since massage-off
    private var credits = 0 // how many massage-off frames may still go out
    private var stuck = false // pending beyond its first try, or no connection: keys touched now are dropped
    private var stuckSince = 0L
    private var refused = 0 // PARAR's frames refused in a row
    private var insisting = false // a frame of PARAR was refused and not accepted yet: nothing else may be written
    private var everRefused = false

    // --- liveness (looper's clock) ---
    private var goodFrom = 0L // from here on, connected and Bluetooth takes writes

    /** A massage press is waiting in the BLE queue (the test counts them; only for the coverage check). */
    var massageQueued = 0

    val log = mutableListOf<String>()
    val seen = mutableSetOf<String>()
    var violation: String? = null
        private set

    val fingersDown: Set<Int> get() = fingers.keys

    private fun note(what: String) { log += "${now()}:$what" }

    private fun blame(inv: String, what: String) {
        if (violation == null) violation = "($inv) t=${now()} $what"
    }

    private fun expired() = pararAt?.let { elapsed() >= it + KEEP_MS } ?: true
    private fun arrived() = offTaken && stopsAfterOff > 0
    private fun pending() = pararAt != null && !expired() && !arrived()

    // --- fingers -----------------------------------------------------------------------------------------------------

    fun down(id: Int, key: BedCommand?) {
        note("down$id(${key ?: "empty"})")
        seen += "down:${kindOf(key)}"
        val third = fingers.size >= 2
        if (key == BedCommand.STOP) parar()
        // In the very ms of a PARAR with no connection the BLE thread may not have seen it yet: not judged.
        val dead = key != BedCommand.STOP && stuck && pending() && now() > stuckSince
        if (dead) seen += "key touched while pending"
        if (offTaken) otherStop = true
        val f = Finger(key, ++seq, connected, dead)
        fingers[id] = f
        if (third) {
            spent = seq
            seen += "third finger"
        }
        if (!dead && key != null && (isMassage(key) || key.kind == Kind.MOTOR && connected)) presses += Press(key, f.seq)
    }

    fun up(id: Int) {
        note("up$id")
        val f = fingers.remove(id) ?: return
        if (f.dead) seen += "key touched while pending, lifted"
        if (f.connected && !f.dead && f.key in PRESETS) presses += Press(f.key!!, f.seq)
    }

    fun cancelTouch() {
        note("CANCEL")
        seen += "cancel"
        fingers.clear()
        otherStop = true
    }

    fun stop(why: String) {
        note("stop($why)")
        seen += if (pending()) "stop while pending" else "stop"
        otherStop = true
    }

    private fun parar() {
        checkLiveness()
        if (massageQueued > 0) seen += "PARAR with a massage key waiting"
        if (pending()) seen += "PARAR again while pending" else insisting = false
        if (!connected) seen += "PARAR with no connection"
        spent = seq
        massageSpent = seq
        pararAt = elapsed()
        offTaken = false
        stopsAfterOff = 0
        otherStop = false
        credits++
        refused = 0
        everRefused = false
        stuck = !connected
        stuckSince = now()
        goodFrom = maxOf(goodFrom, now())
    }

    // --- link, Bluetooth, sleep --------------------------------------------------------------------------------------

    fun dropped() {
        checkLiveness()
        note("DROP")
        connected = false
        insisting = false
        if (pararAt == null || expired()) return
        if (arrived()) {
            if (otherStop) credits++ // perhaps that STOP was not PARAR's closing one
            return
        }
        seen += if (offTaken) "drop before the closing STOP" else "drop while insisting"
        if (offTaken) credits++ else massageSpent = seq
        spent = seq
        offTaken = false
        refused = 0
        stuck = true
        stuckSince = now()
    }

    /** Call it right before the app is told. */
    fun reconnected() {
        note("RECONNECT")
        connected = true
        goodFrom = maxOf(goodFrom, now())
        if (pararAt == null || arrived()) return
        seen += if (expired()) "expired at reconnect" else "pending at reconnect"
        if (pending() && stuck) insisting = true // the sequence is the first thing sent
    }

    /** Some or all writes are refused until [until]. */
    fun refuse(what: String, until: Long) {
        checkLiveness()
        note("refuse $what until $until")
        seen += "refuse:$what"
        if (until - now() > 1_000) seen += "refuse for seconds"
        goodFrom = maxOf(goodFrom, until)
    }

    /** The phone is about to sleep: the 10 s jump ahead of the looper's clock. */
    fun nap(ms: Long) {
        checkLiveness()
        note("nap $ms")
        seen += if (pending()) "phone sleep while pending" else "phone sleep"
        goodFrom = maxOf(goodFrom, now())
    }

    fun query() {
        note("query")
        if (insisting && pending()) seen += "status query while insisting"
    }

    /** (e) Connected and free for [ENOUGH_MS] within the 10 s: massage-off must have reached the bed. */
    fun checkLiveness() {
        val at = pararAt ?: return
        if (expired()) {
            if (!offTaken) seen += "expired"
            insisting = false
        }
        if (offTaken || !connected) return
        val deadline = now() + (at + KEEP_MS - elapsed()) // in the looper's clock
        if (minOf(now(), deadline) - goodFrom >= ENOUGH_MS) {
            blame("e", "connected and Bluetooth free since $goodFrom, yet massage-off never went out after PARAR")
        }
    }

    // --- writes ------------------------------------------------------------------------------------------------------

    fun attempt(hex: String, ok: Boolean) {
        val parars = hex == STOP_HEX || hex == OFF_HEX
        if (ok) {
            note("bed<$hex")
            if (insisting && pending() && !parars) blame("b", "the bed got $hex while PARAR was still trying")
            when {
                hex == STOP_HEX -> stopTaken()
                hex == OFF_HEX -> offTaken()
                else -> judge(hex)
            }
        } else if (parars && pending()) {
            pararRefused(hex)
        }
    }

    private fun pararRefused(hex: String) {
        everRefused = true
        if (hex == OFF_HEX && !offTaken) seen += "massage-off refused"
        if (!offTaken || !otherStop) insisting = true
        // A single try is 6; stops touched meanwhile bring their own STOPs. This many is beyond the first for sure.
        if (!offTaken && ++refused >= BEYOND_FIRST_TRY && !stuck) {
            seen += "stuck on a live link"
            stuck = true
            stuckSince = now()
            spent = seq
            massageSpent = seq
        }
    }

    private fun stopTaken() {
        refused = 0
        insisting = false // that STOP may belong to a key already on its way when PARAR was touched
        if (offTaken) stopsAfterOff++
    }

    private fun offTaken() {
        if (pararAt == null || expired()) blame("c", "massage-off went out with no PARAR in the last 10 s")
        if (--credits < 0) blame("c", "massage-off went out again for a PARAR that had arrived")
        if (everRefused) seen += "arrived after a refused try"
        if (stuck) seen += "arrived after being stuck"
        offTaken = true
        stopsAfterOff = 0
        otherStop = false
        insisting = false
        stuck = false
        refused = 0
    }

    private fun judge(hex: String) {
        val massage = MASSAGE_KEYS.firstOrNull { it.lower() == hex }
        if (massage != null) {
            val press = presses.firstOrNull { it.cmd == massage && it.downSeq > massageSpent }
            if (press == null) return blame("a", "the bed got $massage, not pressed since PARAR (or pressed while it was pending)")
            presses -= press
            if (massageSpent > 0) seen += "fresh massage after PARAR"
            return
        }
        if (!moves(hex)) return
        val fresh = presses.filter { it.downSeq > spent }.map { it.cmd }
        val ok = if (isMotorFrame(hex)) {
            val allowed = fresh.filter { it.kind == Kind.MOTOR }.fold(0) { a, c -> a or sentBits(c.lower())!! }
            sentBits(hex)!! and allowed.inv() == 0
        } else {
            fresh.any { it.lower() == hex }
        }
        if (!ok) blame(if (spent > massageSpent) "d" else "a", "the bed got $hex; fresh presses: $fresh")
        if (ok && massageSpent > 0) seen += if (isMotorFrame(hex)) "fresh motor after PARAR" else "fresh preset after PARAR"
    }

    private fun isMassage(key: BedCommand) = key in MASSAGE_KEYS

    private fun kindOf(key: BedCommand?) = when {
        key == null -> "empty"
        key == BedCommand.STOP -> "PARAR"
        key.kind == Kind.MOTOR -> "motor"
        key in PRESETS -> "preset"
        isMassage(key) -> "massage"
        else -> "light"
    }

    private companion object {
        const val KEEP_MS = 10_000L
        const val ENOUGH_MS = 600L
        const val BEYOND_FIRST_TRY = 30
    }
}
