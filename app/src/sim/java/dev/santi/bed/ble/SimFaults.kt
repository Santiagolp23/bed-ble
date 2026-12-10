package dev.santi.bed.ble

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Link faults over adb (spec 019 AC-96), flavor sim only; checks/lib/sim-only.sh fails if the real APK has it.
 *   adb shell am broadcast -a dev.santi.bed.sim.FAULT -p dev.santi.bed.sim --el drop_ms 5000   no link for 5 s
 *   adb shell am broadcast -a dev.santi.bed.sim.FAULT -p dev.santi.bed.sim --el busy_ms 3000   writes refused for 3 s
 * Only senders holding DUMP (adb's shell does, apps do not) are heard.
 */
object SimFaults {
    private const val ACTION = "dev.santi.bed.sim.FAULT"
    private var listening = false

    fun listen(app: Context) {
        if (listening) return
        listening = true
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val drop = intent.getLongExtra("drop_ms", 0)
                val busy = intent.getLongExtra("busy_ms", 0)
                Log.i(SIM_TAG, "fault drop_ms=$drop busy_ms=$busy")
                if (busy > 0) Links.busyFor(busy)
                if (drop > 0) Links.dropLink(drop)
            }
        }
        ContextCompat.registerReceiver(
            app, receiver, IntentFilter(ACTION), android.Manifest.permission.DUMP, null, ContextCompat.RECEIVER_EXPORTED,
        )
    }
}
