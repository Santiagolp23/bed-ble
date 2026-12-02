package bed.core

/**
 * What the app knows about massage from what it sent itself (no reply decoding).
 * Starts unknown on every connection: the remote or the timer may have changed it.
 */
class MassageModel {
    var on: Boolean? = null
        private set

    val knownOff: Boolean get() = on == false

    fun onSent(cmd: BedCommand) {
        when {
            cmd == BedCommand.MASSAGE_TOGGLE -> on = on?.not()
            cmd.name.startsWith("MASSAGE_") -> on = null // intensity/timer/mode keys may start it
        }
    }

    fun onMassageOff() {
        on = false
    }

    fun reset() {
        on = null
    }
}
