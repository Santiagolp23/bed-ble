package bed.core

import bed.core.BedCommand.FOOT_DOWN
import bed.core.BedCommand.HEAD_UP
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Spec 013 AC-57: [KeyAreas] tells the touch guard whether a finger landed on a motor key (window px). */
class KeyAreasTest {
    private val areas = KeyAreas()

    @Test
    fun `AC-57 a point inside a motor key's area is that key, outside is null`() {
        areas.set(HEAD_UP, 10f, 100f, 200f, 300f)
        areas.set(FOOT_DOWN, 220f, 100f, 400f, 300f)
        assertEquals(HEAD_UP, areas.at(100f, 200f))
        assertEquals(FOOT_DOWN, areas.at(300f, 150f))
        assertNull(areas.at(210f, 200f), "the gap between keys")
        assertNull(areas.at(100f, 50f), "above")
        assertNull(areas.at(100f, 350f), "below")
        assertNull(areas.at(5f, 200f), "left")
        assertNull(areas.at(500f, 200f), "right")
    }

    @Test
    fun `AC-57 nothing set - no key anywhere`() {
        assertNull(areas.at(0f, 0f))
        assertNull(areas.at(100f, 100f))
    }

    @Test
    fun `AC-57 set again moves the area, remove forgets it`() {
        areas.set(HEAD_UP, 10f, 100f, 200f, 300f)
        areas.set(HEAD_UP, 500f, 500f, 600f, 600f)
        assertNull(areas.at(100f, 200f), "old area")
        assertEquals(HEAD_UP, areas.at(550f, 550f))
        areas.remove(HEAD_UP)
        assertNull(areas.at(550f, 550f))
    }
}
