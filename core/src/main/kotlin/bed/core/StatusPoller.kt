package bed.core

class StatusPoller(
    private val scheduler: Scheduler,
    private val busy: () -> Boolean,
    private val sendQuery: () -> Unit,
    private val periodMs: Long = 2_000,
    private val afterCmdMs: Long = 300,
) {
    fun start(): Unit = TODO()
    fun stop(): Unit = TODO()
    fun afterMassageCommand(): Unit = TODO()
}
