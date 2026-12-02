package bed.core

class HoldQueries(
    private val scheduler: Scheduler,
    private val holding: () -> Boolean,
    private val periodMs: Long = 1_000,
    private val offsetMs: Long = 150,
    private val sendQuery: () -> Unit,
) {
    fun onMotorFrame(): Unit = TODO()
}
