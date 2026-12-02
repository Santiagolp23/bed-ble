package bed.core

object MassagePredict {
    fun after(status: MassageStatus, cmd: BedCommand): MassageStatus = TODO()
    fun allOff(status: MassageStatus): MassageStatus = TODO()
}

class MassageState(
    private val clock: () -> Long,
    private val onChange: (MassageStatus, Source) -> Unit = { _, _ -> },
) {
    enum class Source { NONE, PREDICTED, BED, STALE }

    val status: MassageStatus get() = TODO()
    val source: Source get() = TODO()
    fun onKey(cmd: BedCommand): Unit = TODO()
    fun onAllOff(): Unit = TODO()
    fun onQuerySent(): Unit = TODO()
    fun onReply(status: MassageStatus): Unit = TODO()
    fun tick(): Unit = TODO()
}
