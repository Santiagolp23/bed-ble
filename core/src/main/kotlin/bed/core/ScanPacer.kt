package bed.core

class ScanPacer(private val scheduler: Scheduler, private val minGapMs: Long = 6_500) {
    fun begin(timeoutMs: Long?, start: () -> Unit, onTimeout: () -> Unit = {}): Unit = TODO()
    fun found(): Unit = TODO()
    fun cancel(): Unit = TODO()
}
