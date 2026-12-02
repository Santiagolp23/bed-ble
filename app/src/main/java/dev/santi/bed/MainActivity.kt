package dev.santi.bed

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import dev.santi.bed.ui.BedScreen
import dev.santi.bed.ui.BedTheme

/**
 * Safety hooks: STOP on pause and on losing window focus (shade pulled, dialog), and release the
 * Bluetooth link on stop (background) so the official OKIN app can connect.
 */
class MainActivity : ComponentActivity() {
    private val vm: BedViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { BedTheme { BedScreen(vm) } }
    }

    override fun onStart() {
        super.onStart()
        life("start")
        vm.onForeground()
    }

    override fun onPause() {
        life("pause")
        vm.stop()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        life("focus=$hasFocus")
        if (!hasFocus) vm.stop()
    }

    override fun onStop() {
        life("stop")
        vm.onBackground()
        super.onStop()
    }

    override fun onDestroy() {
        life("destroy finishing=$isFinishing")
        super.onDestroy()
    }

    /** Lifecycle on the BedUi log, so device runs show when and why STOPs come from the app leaving the screen. */
    private fun life(what: String) = Log.i("BedUi", "life=$what")
}
