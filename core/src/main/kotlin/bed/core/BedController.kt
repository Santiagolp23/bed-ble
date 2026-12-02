package bed.core

fun interface FrameSink { fun send(frame: ByteArray) }

fun interface Cancellable { fun cancel() }

interface Scheduler {
    fun now(): Long
    fun schedule(delayMs: Long, task: () -> Unit): Cancellable
}

data class Timing(
    val repeatMs: Long = 300,
    val releaseStopMs: Long = 200,
    val oneshotStopMs: Long = 105,
    val maxHoldMs: Long = 30_000,
)

sealed interface ControllerEvent {
    data class Started(val cmd: BedCommand) : ControllerEvent
    data object Stopped : ControllerEvent
    data class CapReached(val cmd: BedCommand) : ControllerEvent
    data class SendFailed(val error: Throwable) : ControllerEvent
}

class BedController(
    private val sink: FrameSink,
    private val scheduler: Scheduler,
    private val timing: Timing = Timing(),
    private val listener: (ControllerEvent) -> Unit = {},
) {
    val active: BedCommand? get() = TODO()
    fun press(cmd: BedCommand): Unit = TODO()
    fun release(cmd: BedCommand): Unit = TODO()
    fun cancel(): Unit = TODO()
    fun linkLost(): Unit = TODO()
}
