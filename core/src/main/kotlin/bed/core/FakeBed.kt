package bed.core

/** Simulated CB2442 control box (spec 006). Stub: the test-writer writes the contract tests first. */
class FakeBed(
    private val scheduler: Scheduler,
    private val replyLatencyMs: Long = 200,
    private val log: (String) -> Unit = {},
    private val notify: (ByteArray) -> Unit = {},
) {
    data class Frame(val t: Long, val name: String, val hex: String)

    val frames: List<Frame> get() = TODO()
    val head: Double get() = TODO()
    val foot: Double get() = TODO()
    val tilt: Double get() = TODO()
    val massageOn: Boolean get() = TODO()
    val secondsLeft: Int get() = TODO()
    val mode: Int get() = TODO()
    val headLevel: Int get() = TODO()
    val footLevel: Int get() = TODO()
    val light: Boolean get() = TODO()

    fun start(): Unit = TODO()
    fun receive(frame: ByteArray): Unit = TODO()
}
