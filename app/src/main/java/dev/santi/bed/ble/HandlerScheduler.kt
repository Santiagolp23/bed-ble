package dev.santi.bed.ble

import android.os.Handler
import android.os.SystemClock
import bed.core.Cancellable
import bed.core.Scheduler

/** Real-time [Scheduler] on the BLE thread; tests use a fake clock instead. */
class HandlerScheduler(private val handler: Handler) : Scheduler {
    override fun now(): Long = SystemClock.uptimeMillis()

    override fun schedule(delayMs: Long, task: () -> Unit): Cancellable {
        val r = Runnable(task)
        handler.postDelayed(r, delayMs.coerceAtLeast(0))
        return Cancellable { handler.removeCallbacks(r) }
    }
}
