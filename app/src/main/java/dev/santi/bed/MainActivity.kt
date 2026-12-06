package dev.santi.bed

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import dev.santi.bed.ui.BedScreen
import dev.santi.bed.ui.BedTheme

/**
 * Safety hooks: STOP on pause, on losing window focus (shade pulled, dialog) and on the screen going off (power
 * button; spec 011: Android pauses the app ~0.6 s later), and release the Bluetooth link on stop (background) so the
 * official OKIN app can connect. During a hold the view model also checks the screen itself (HoldWatch).
 */
class MainActivity : ComponentActivity() {
    private val vm: BedViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark (BedTheme). The default style follows the phone's theme: in light theme it drew dark
        // icons on our dark screen (owner, 2026-12-06).
        val lightIcons = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = lightIcons, navigationBarStyle = lightIcons)
        setContent { BedTheme { BedScreen(vm) } }
        // ACTION_SCREEN_OFF is a protected system broadcast: only the system can send it.
        ContextCompat.registerReceiver(this, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            life("screen-off")
            vm.stop("screen-off")
        }
    }

    override fun onStart() {
        super.onStart()
        life("start")
        vm.onForeground()
    }

    override fun onPause() {
        life("pause")
        vm.stop("pause")
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        life("focus=$hasFocus")
        if (!hasFocus) vm.stop("focus")
    }

    /** Every touch goes to the hold guard before Compose sees it (spec 011 round 2, AC-48). */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        vm.onRawTouch(ev)
        try {
            return super.dispatchTouchEvent(ev)
        } finally {
            vm.onRawTouchDone()
        }
    }

    override fun onStop() {
        life("stop")
        vm.onBackground()
        super.onStop()
    }

    override fun onDestroy() {
        life("destroy finishing=$isFinishing")
        unregisterReceiver(screenOff)
        super.onDestroy()
    }

    /** Lifecycle on the BedUi log, so device runs show when and why STOPs come from the app leaving the screen. */
    /** `at=` (uptime ms) lets the phone test measure STOP from Android's screen-off signal (AC-42, owner 2026-12-02). */
    private fun life(what: String) = Log.i("BedUi", "life=$what at=${android.os.SystemClock.uptimeMillis()}")
}
