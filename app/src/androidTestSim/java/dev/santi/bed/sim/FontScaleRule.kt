package dev.santi.bed.sim

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.rules.ExternalResource

/** Sets Android's font size (`settings put system font_scale`) for one test and restores the phone's own value. */
class FontScaleRule(private val scale: String) : ExternalResource() {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private var was = "1.0"

    override fun before() {
        was = device.executeShellCommand("settings get system font_scale").trim().ifEmpty { "1.0" }
        device.executeShellCommand("settings put system font_scale $scale")
        Thread.sleep(500)
    }

    override fun after() {
        device.executeShellCommand("settings put system font_scale $was")
    }
}
