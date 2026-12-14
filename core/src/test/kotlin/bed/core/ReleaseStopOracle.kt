package bed.core

/**
 * INV-11's referee (spec 024), written from the spec; it never looks at BedRemote's state, only at fingers, the link and each
 * write tried. Every STOP here is not PARAR (the generator never touches PARAR). Where the exact moment is open it takes the
 * choice that never blames a correct app:
 * - a STOP is owed from its first refused try until a STOP is accepted (the end of a hold always tries a STOP at once);
 * - (a) a motor, preset or massage frame accepted while a STOP is owed;
 * - (b) a STOP tried more than 10 s after the first try of the owed one, with no touch or stop since it expired;
 * - (c) "No se pudo parar" shown while it must not be (checked when quiet), or at the end not matching
 *   "the last such STOP expired without being accepted and nothing was accepted since";
 * - (e) connected and Bluetooth free for [ENOUGH_MS] inside the 10 s, yet the STOP still not accepted.
 */
class ReleaseStopOracle(private val now: () -> Long, private val elapsed: () -> Long, private val capMs: Long) {
    private class Finger(val key: BedCommand?, val at: Long)

    private val fingers = linkedMapOf<Int, Finger>()
    private var owed = false
    private var firstTry = 0L // elapsed clock
    private var dead = false // the owed STOP expired and no touch or stop came since: nothing of it may be tried
    private var shouldShow = false
    private var unsure = false // a new STOP insists while the old message is still up: either answer is defensible
    private var lastAccept = Long.MIN_VALUE / 2
    private var lastExpiry = Long.MIN_VALUE / 2
    private var connected = true
    private var goodFrom = 0L // from here on (looper clock), connected and Bluetooth takes writes

    val log = mutableListOf<String>()
    val seen = mutableSetOf<String>()
    var violation: String? = null
        private set

    val fingersDown: Set<Int> get() = fingers.keys

    private fun note(what: String) { log += "${now()}:$what" }

    private fun blame(inv: String, what: String) {
        if (violation == null) violation = "($inv) t=${now()} $what"
    }

    /** The owed STOP's 10 s are over: it is dropped and the screen must say so. */
    private fun tick() {
        if (!owed || elapsed() < firstTry + KEEP_MS) return
        owed = false
        dead = true
        lastExpiry = now()
        if (!unsure) shouldShow = true
        unsure = false
        seen += "expired"
    }

    /** A touch or a stop from the screen: a later STOP is a new one. */
    private fun ui() {
        tick()
        checkLiveness()
        dead = false
    }

    // --- fingers and stops (UI thread) -------------------------------------------------------------------------------

    fun down(id: Int, key: BedCommand?) {
        ui()
        note("down$id(${key ?: "empty"})")
        if (key != null && owed) seen += "key touched while insisting"
        if (key != null && shouldShow) seen += "key touched while shown"
        val motors = fingers.values.count { it.key?.kind == Kind.MOTOR }
        if (fingers.size >= 2) seen += "third finger"
        if (key?.kind == Kind.MOTOR && motors == 1) seen += "two motor fingers"
        fingers[id] = Finger(key, now())
    }

    fun up(id: Int) {
        ui()
        note("up$id")
        val f = fingers.remove(id) ?: return
        if (f.key?.kind == Kind.MOTOR) seen += if (owed) "lift while insisting" else "lift of a motor key"
    }

    fun cancelTouch() {
        ui()
        note("CANCEL")
        seen += "cancel"
        fingers.clear()
    }

    fun stop(why: String) {
        ui()
        note("stop($why)")
        seen += if (owed) "stop while insisting" else "stop"
    }

    // --- link, Bluetooth, sleep --------------------------------------------------------------------------------------

    fun dropped() {
        tick()
        checkLiveness()
        note("DROP")
        if (owed) seen += "drop while insisting"
        connected = false
    }

    /** Call it right before the app is told. */
    fun reconnected() {
        tick()
        note("RECONNECT")
        if (owed) seen += "reconnect while insisting"
        connected = true
        goodFrom = maxOf(goodFrom, now())
    }

    fun refuse(what: String, until: Long) {
        tick()
        checkLiveness()
        note("refuse $what until $until")
        seen += "refuse:$what"
        goodFrom = maxOf(goodFrom, until)
    }

    fun nap(ms: Long) {
        tick()
        checkLiveness()
        note("nap $ms")
        if (owed) seen += "phone sleep while insisting"
        goodFrom = maxOf(goodFrom, now())
    }

    // --- writes ------------------------------------------------------------------------------------------------------

    fun attempt(hex: String, ok: Boolean) {
        tick()
        if (hex == STOP_HEX) return stopTried(ok)
        if (ok) {
            note("bed<$hex")
            if (owed && judged(hex)) blame("a", "the bed got $hex while a STOP was owed since ${firstTry}")
            accepted()
        } else if (isMotorFrame(hex)) {
            seen += "refused motor frame"
        }
    }

    private fun stopTried(ok: Boolean) {
        if (dead) blame("b", "STOP tried ${if (ok) "and accepted " else ""}after the 10 s of the one owed (first try $firstTry)")
        if (fingers.values.any { it.key?.kind == Kind.MOTOR && now() - it.at >= capMs }) seen += "STOP with a key held past the cap"
        if (ok) {
            note("bed<STOP")
            if (owed) seen += "accepted after refused"
            owed = false
            accepted()
            return
        }
        if (owed) return
        note("STOP refused: owed")
        seen += "insisting"
        owed = true
        dead = false
        firstTry = elapsed()
        goodFrom = maxOf(goodFrom, now())
        if (shouldShow) {
            unsure = true
            seen += "insisting while shown"
        }
    }

    private fun accepted() {
        if (shouldShow) seen += "hidden by an accepted frame"
        lastAccept = now()
        shouldShow = false
        unsure = false
        dead = false
    }

    private fun judged(hex: String) = moves(hex) || MASSAGE_KEYS.any { it.lower() == hex }

    // --- checks ------------------------------------------------------------------------------------------------------

    /** (e) Connected and free for [ENOUGH_MS] within the 10 s: the owed STOP must have been accepted. */
    fun checkLiveness() {
        tick()
        if (!owed || !connected) return
        val deadline = now() + (firstTry + KEEP_MS - elapsed()) // in the looper's clock
        if (minOf(now(), deadline) - goodFrom >= ENOUGH_MS) {
            blame("e", "connected and Bluetooth free since $goodFrom, yet the STOP owed since $firstTry never went out")
        }
    }

    /** (c) While it must not show, it does not (skipped right after an accept or an expiry, and when unsure). */
    fun checkShownNow(shown: Boolean) {
        tick()
        if (unsure || shouldShow || !shown) return
        if (now() - lastAccept < QUIET_MS || now() - lastExpiry < QUIET_MS) return
        if (owed && elapsed() >= firstTry + KEEP_MS - QUIET_MS) return // the app may count from the end, a few ms earlier
        blame("c", "'No se pudo parar' shown, but ${if (owed) "the STOP still has its 10 s" else "nothing expired since the last accept"}")
    }

    /** (c) At the end, everything settled: shown exactly when it must. */
    fun checkShownAtEnd(shown: Boolean) {
        tick()
        if (shouldShow) seen += "shown at the end"
        if (unsure || shown == shouldShow) return
        blame("c", "at the end 'No se pudo parar' is ${if (shown) "shown" else "not shown"}; must be the opposite")
    }

    private companion object {
        const val KEEP_MS = 10_000L
        const val ENOUGH_MS = 600L
        const val QUIET_MS = 300L
    }
}
