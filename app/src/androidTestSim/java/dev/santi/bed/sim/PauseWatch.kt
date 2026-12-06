package dev.santi.bed.sim

import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.atomic.AtomicLong

/**
 * Records when [activity] is first paused, through its own Lifecycle (which holds the observer strongly).
 * AC-45: the ActivityLifecycleMonitor used before keeps callbacks as weak references; a Kotlin lambda passed to it
 * was collected, so CancelTest reported "never paused" (hub v0.1.55) although the app was paused and sent STOP.
 */
class PauseWatch(private val activity: ComponentActivity) : AutoCloseable {
    private val pausedAt = AtomicLong(0) // written on the main thread, read by the test
    private val observer = LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_PAUSE) pausedAt.compareAndSet(0, now())
    }

    init {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { activity.lifecycle.addObserver(observer) }
    }

    /** Uptime of the first pause, or null. */
    val at: Long? get() = pausedAt.get().takeIf { it != 0L }

    override fun close() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync { activity.lifecycle.removeObserver(observer) }
    }
}
