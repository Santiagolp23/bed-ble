package bed.core

/**
 * Where the motor keys are on screen (window px), so the touch guard can tell at a second finger's DOWN whether it
 * landed on a motor key (spec 013 AC-57) before Compose sees it. Written and read on the UI thread.
 */
class KeyAreas {
    private class Area(val l: Float, val t: Float, val r: Float, val b: Float)

    private val areas = linkedMapOf<BedCommand, Area>()

    @Synchronized
    fun set(cmd: BedCommand, left: Float, top: Float, right: Float, bottom: Float) {
        areas[cmd] = Area(left, top, right, bottom)
    }

    @Synchronized
    fun remove(cmd: BedCommand) {
        areas.remove(cmd)
    }

    @Synchronized
    fun at(x: Float, y: Float): BedCommand? =
        areas.entries.firstOrNull { (_, a) -> x >= a.l && x < a.r && y >= a.t && y < a.b }?.key
}
