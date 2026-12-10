package dev.santi.bed

import android.os.Looper
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import dev.santi.bed.ble.Links
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Spec 019 through the whole app (screen, view model, Handler queue, simulated link and bed), on the JVM, in virtual time. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h780dp-xxhdpi")
class PararArrivesAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private lateinit var ble: Looper
    private var mark = 0

    @Before
    fun connect() {
        ble = ShadowLooper.getAllLoopers().last { it.thread.name == "bed-ble" && it.thread.isAlive }
        shadowOf(ble).pause()
        runBle(1_000)
        mark = bed.frames.size
    }

    @After
    fun tearDown() {
        Links.busyFor(0)
        shadowOf(ble).unPause()
    }

    private val bed get() = Links.bed!!

    private fun runBle(ms: Long) {
        shadowOf(ble).idleFor(Duration.ofMillis(ms))
        rule.waitForIdle()
    }

    private fun tap(tag: String) {
        rule.onNodeWithTag(tag).performTouchInput { down(center); up() }
        runBle(1)
    }

    private fun drop(ms: Long) {
        Links.dropLink(ms)
        runBle(1)
    }

    private fun assertNotice(shown: Boolean) =
        rule.onAllNodesWithTag("parar_not_arrived", useUnmergedTree = true).assertCountEquals(if (shown) 1 else 0)

    private fun names() = bed.frames.drop(mark).map { it.name }

    private fun names(n: Int) = names().take(n)

    @Test
    fun `H-5 AC-89 PARAR with no link, told at once, goes out first on reconnecting and stops the preset`() {
        tap("key_ZERO_G")
        runBle(1_000)
        drop(3_000)
        mark = bed.frames.size
        tap("key_STOP_ALL")
        assertNotice(true)
        runBle(3_300)
        assertEquals(listOf("STOP", "ALL_MASSAGE_OFF", "STOP"), names(3))
        assertNotice(false)
        val at = bed.head
        assertTrue(at > 0 && at < 30, "the preset was half-way: $at")
        runBle(5_000)
        assertEquals(at, bed.head)
    }

    @Test
    fun `H-9 AC-91 after 10 s it is never sent, and the message stays until a key is sent`() {
        drop(10_500)
        mark = bed.frames.size
        tap("key_STOP_ALL")
        runBle(15_000)
        assertTrue("ALL_MASSAGE_OFF" !in names() && "STOP" !in names(), "${names()}")
        assertNotice(true)
        tap("key_LIGHT")
        runBle(500)
        assertNotice(false)
    }

    @Test
    fun `H-6 AC-93 with Bluetooth busy it insists, and nothing else goes out first`() {
        tap("key_ZERO_G")
        runBle(1_000)
        mark = bed.frames.size
        Links.busyFor(5_000)
        tap("key_STOP_ALL")
        runBle(4_000)
        assertNotice(false)
        runBle(2_000)
        assertEquals(listOf("STOP", "ALL_MASSAGE_OFF", "STOP"), names(3))
        val at = bed.head
        runBle(5_000)
        assertEquals(at, bed.head)
    }

    @Test
    fun `H-6 AC-93 busy for more than 10 s, the screen says it did not arrive`() {
        Links.busyFor(12_000)
        tap("key_STOP_ALL")
        runBle(9_500)
        assertNotice(false)
        runBle(1_000)
        assertNotice(true)
        runBle(6_000)
        assertTrue("ALL_MASSAGE_OFF" !in names(), "${names()}")
        tap("key_STOP_ALL")
        runBle(500)
        assertNotice(false)
    }

    @Test
    fun `AC-91 leaving the app and coming back within 10 s sends it`() {
        drop(60_000)
        mark = bed.frames.size
        tap("key_STOP_ALL")
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED) // Home or screen off: onPause + onStop
        runBle(3_000)
        assertEquals(emptyList(), names(), "nothing goes out in the background")
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        runBle(1_000)
        assertEquals(listOf("STOP", "ALL_MASSAGE_OFF", "STOP"), names(3))
    }

    @Test
    fun `AC-91 coming back after 10 s sends nothing`() {
        drop(60_000)
        mark = bed.frames.size
        tap("key_STOP_ALL")
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        runBle(10_100)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        runBle(3_000)
        assertTrue("ALL_MASSAGE_OFF" !in names() && "STOP" !in names(), "${names()}")
        assertNotice(true)
    }
}
