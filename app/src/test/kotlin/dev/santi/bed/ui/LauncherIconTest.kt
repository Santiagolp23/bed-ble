package dev.santi.bed.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Spec 012: launcher icon. Runs for both flavors (testRealDebugUnitTest / testSimDebugUnitTest) and writes the
 * rendered icon to proof/icons/icon-<flavor>.png (512 px, circle mask) for the owner.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "xxxhdpi")
class LauncherIconTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val sim = ctx.packageName.endsWith(".sim")
    private val size = 512

    private fun icon(): AdaptiveIconDrawable = assertIs<AdaptiveIconDrawable>(ctx.getDrawable(ctx.applicationInfo.icon))

    private fun render(d: Drawable): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, size, size)
        d.draw(Canvas(bmp))
        return bmp
    }

    /** Pixel at a point of the 108-unit design grid, in a layer drawn alone (the whole grid fills the bitmap). */
    private fun Bitmap.at(x: Int, y: Int) = getPixel(x * size / 108, y * size / 108)

    /** Same in the full adaptive icon: Android shows only the middle 72 units (18..90), the rest is bleed. */
    private fun Bitmap.shown(x: Int, y: Int) = getPixel((x - 18) * size / 72, (y - 18) * size / 72)

    @Test
    fun `AC-46 the app has its own adaptive icon with a monochrome layer`() {
        assertEquals("mipmap/ic_launcher", ctx.resources.getResourceName(ctx.applicationInfo.icon).substringAfter(':'))
        val icon = icon()
        assertNotNull(icon.monochrome, "themed icons need a monochrome layer")
        val bmp = render(icon)
        assertEquals(0xFFFFFFFF.toInt(), bmp.shown(60, 60), "white mattress line")
        assertEquals(0xFFFFFFFF.toInt(), bmp.shown(36, 41), "white head")
        val out = File("${System.getProperty("user.dir")}/../proof/icons").apply { mkdirs() }
        File(out, "icon-${if (sim) "sim" else "real"}.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `AC-47 real icon is dark, sim icon is red and marked in themed mode too`() {
        val bmp = render(icon())
        val bg = bmp.shown(54, 82) // below the bed, inside the circle mask
        assertEquals(if (sim) 0xFFC62828.toInt() else 0xFF141218.toInt(), bg)
        val mono = render(assertNotNull(icon().monochrome))
        val dot = mono.at(74, 38)
        assertTrue(if (sim) (dot ushr 24) == 0xFF else (dot ushr 24) == 0, "sim-only dot in the monochrome layer")
    }
}
