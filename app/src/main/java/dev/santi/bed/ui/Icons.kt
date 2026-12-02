package dev.santi.bed.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Bed silhouettes like the RF42 remote: which part rises, and the arrow direction. */
enum class BedPose { HEAD, TILT, FOOT, BOTH, FLAT }

/**
 * A reclining body on a bed frame, drawn in a 1×1 box. [pose] lifts the back, the head (tilt),
 * the legs or both; [up] null draws no arrow.
 */
@Composable
fun BedIcon(pose: BedPose, up: Boolean?, color: Color, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val stroke = Stroke(width = w * 0.07f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun p(x: Float, y: Float) = Offset(x * w, y * w)
        val frame = when (pose) {
            BedPose.HEAD -> listOf(p(0.08f, 0.40f), p(0.30f, 0.68f), p(0.92f, 0.68f))
            // Tilt: the body stays almost flat, only the head/neck bends up.
            BedPose.TILT -> listOf(p(0.06f, 0.56f), p(0.24f, 0.68f), p(0.92f, 0.68f))
            BedPose.FOOT -> listOf(p(0.08f, 0.68f), p(0.60f, 0.68f), p(0.80f, 0.52f), p(0.92f, 0.62f))
            BedPose.BOTH -> listOf(p(0.08f, 0.42f), p(0.30f, 0.68f), p(0.60f, 0.68f), p(0.80f, 0.52f), p(0.92f, 0.62f))
            BedPose.FLAT -> listOf(p(0.08f, 0.68f), p(0.92f, 0.68f))
        }
        drawPath(polyline(frame), color, style = stroke)
        val head = when (pose) {
            BedPose.HEAD, BedPose.BOTH -> p(0.13f, 0.28f)
            BedPose.TILT -> p(0.15f, 0.24f)
            BedPose.FOOT, BedPose.FLAT -> p(0.13f, 0.54f)
        }
        drawCircle(color, radius = w * 0.075f, center = head)
        if (pose == BedPose.TILT) {
            drawPath(polyline(listOf(p(0.06f, 0.56f), p(0.11f, 0.36f))), color, style = stroke) // neck
            drawArc(color, 200f, 140f, false, topLeft = p(0.02f, 0.10f), size = Size(w * 0.30f, w * 0.30f), style = stroke)
        }
        if (up != null) drawArrow(p(0.70f, 0.12f), p(0.70f, 0.42f), up, color, stroke)
    }
}

private fun polyline(points: List<Offset>) = Path().apply {
    moveTo(points[0].x, points[0].y)
    points.drop(1).forEach { lineTo(it.x, it.y) }
}

private fun DrawScope.drawArrow(top: Offset, bottom: Offset, up: Boolean, color: Color, stroke: Stroke) {
    val tip = if (up) top else bottom
    val dir = if (up) 1f else -1f
    val wing = size.width * 0.10f
    drawPath(polyline(listOf(top, bottom)), color, style = stroke)
    drawPath(
        polyline(listOf(Offset(tip.x - wing, tip.y + dir * wing), tip, Offset(tip.x + wing, tip.y + dir * wing))),
        color,
        style = stroke,
    )
}

/** The remote's flashlight key. */
@Composable
fun FlashlightIcon(color: Color, modifier: Modifier = Modifier, size: Dp = 34.dp) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val stroke = Stroke(width = w * 0.07f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(color, Offset(w * 0.05f, w * 0.42f), Size(w * 0.45f, w * 0.16f), style = stroke)
        drawPath(
            polyline(listOf(Offset(w * 0.50f, w * 0.40f), Offset(w * 0.62f, w * 0.30f), Offset(w * 0.62f, w * 0.70f), Offset(w * 0.50f, w * 0.60f))),
            color,
            style = stroke,
        )
        listOf(-0.22f, 0f, 0.22f).forEach { dy ->
            drawLine(color, Offset(w * 0.72f, w * (0.5f + dy * 0.6f)), Offset(w * 0.95f, w * (0.5f + dy)), w * 0.06f, StrokeCap.Round)
        }
    }
}
