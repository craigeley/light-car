package dev.jbrio.lightcar

import dev.jbrio.lightcar.car.ProjectionLayout
import kotlin.math.abs
import kotlin.math.hypot

/** Source sub-rectangle of a map image, in normalized image coordinates. */
data class MapSourceCrop(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

/** Light Organic Maps emits 960x540 JPEG frames. */
private const val MAP_FRAME_ASPECT = 16f / 9f

/**
 * Normalized visible map rectangle (0..1 of the projected video frame). An
 * older Maps build uses this as-is; new builds prefer [navMapFrameViewport].
 */
data class MapViewport(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
)

/**
 * The map image is center-cropped into Light Car's full content-width map
 * destination. This is the source crop that fills that destination without
 * stretching.
 */
fun mapSourceCrop(layout: ProjectionLayout): MapSourceCrop {
    val m = projectionMetrics(layout)
    val dstWidth = layout.contentWidth.toFloat().coerceAtLeast(1f)
    val dstHeight = (m.tabBottom - m.contentTop).coerceAtLeast(1f)
    val dstAspect = dstWidth / dstHeight
    val cropWidth = if (dstAspect > MAP_FRAME_ASPECT) 1f else dstAspect / MAP_FRAME_ASPECT
    val cropHeight = if (dstAspect > MAP_FRAME_ASPECT) MAP_FRAME_ASPECT / dstAspect else 1f
    return MapSourceCrop(
        left = (1f - cropWidth) / 2f,
        top = (1f - cropHeight) / 2f,
        right = (1f + cropWidth) / 2f,
        bottom = (1f + cropHeight) / 2f,
    )
}

fun navMapViewport(layout: ProjectionLayout): MapViewport {
    val m = projectionMetrics(layout)
    val width = layout.width.toFloat().coerceAtLeast(1f)
    val height = layout.height.toFloat().coerceAtLeast(1f)
    // The guidance band covers up to ~40.5% of content height (two-line title).
    // Use a slightly conservative value so the arrow stays below it.
    val band = m.contentHeight * 0.40f
    val left = (m.left / width).coerceIn(0f, 1f)
    val right = (m.right / width).coerceIn(left, 1f)
    val top = ((m.contentTop + band) / height).coerceIn(0f, 1f)
    val bottom = (m.tabTop / height).coerceIn(top, 1f)
    return MapViewport(left, top, right, bottom)
}

/**
 * Same visible rectangle as [navMapViewport], expressed in map-image
 * coordinates so it lines up with the source crop that [drawNavMap] renders.
 */
fun navMapFrameViewport(
    layout: ProjectionLayout,
    crop: MapSourceCrop = mapSourceCrop(layout),
): MapViewport {
    val m = projectionMetrics(layout)
    val dstLeft = layout.contentLeft.toFloat()
    val dstTop = m.contentTop
    val dstWidth = layout.contentWidth.toFloat().coerceAtLeast(1f)
    val dstHeight = (m.tabBottom - m.contentTop).coerceAtLeast(1f)

    fun mapX(videoX: Float): Float =
        (crop.left + ((videoX - dstLeft) / dstWidth) * crop.width).coerceIn(0f, 1f)

    fun mapY(videoY: Float): Float =
        (crop.top + ((videoY - dstTop) / dstHeight) * crop.height).coerceIn(0f, 1f)

    val band = m.contentHeight * 0.40f
    val left = mapX(m.left)
    val right = mapX(m.right).coerceAtLeast(left)
    val top = mapY(m.contentTop + band)
    val bottom = mapY(m.tabTop).coerceAtLeast(top)
    return MapViewport(left, top, right, bottom)
}

data class MapTouchPoint(val id: Int, val x: Float, val y: Float)

sealed interface MapGestureEvent {
    /** Normalized pan delta (fractions of the map frame). */
    data class Scroll(val dx: Float, val dy: Float) : MapGestureEvent

    /** Zoom factor (>1 = zoom in) and normalized focus point. */
    data class Scale(val factor: Float, val focusX: Float, val focusY: Float) : MapGestureEvent

    /** Double tap: recenter/follow the current position. */
    data object Locate : MapGestureEvent
}

/**
 * Light Car's map gesture recognizer, modelled on CoMaps/Organic Maps' car
 * SurfaceCallback (scroll/scale forwarded to the map engine). It works on
 * frame coordinates and only starts on the map page above the control bar.
 */
class ProjectedMapGesture {
    private data class Pointer(val x: Float, val y: Float)

    private val pointers = LinkedHashMap<Int, Pointer>()
    private var active = false
    private var moved = false
    private var accumX = 0f
    private var accumY = 0f
    private var lastTapAt = 0L
    private var lastTapX = 0f
    private var lastTapY = 0f

    fun reset() {
        pointers.clear()
        active = false
        moved = false
        accumX = 0f
        accumY = 0f
    }

    fun onPress(pointerId: Int, x: Float, y: Float, timestampMs: Long, m: ProjectedMetrics): MapGestureEvent? {
        if (pointers.isEmpty()) {
            active = inMapArea(x, y, m)
            moved = false
            accumX = 0f
            accumY = 0f
            if (!active) return null
        }
        if (!active) return null
        pointers[pointerId] = Pointer(x, y)
        if (pointers.size != 1) return null
        val slop = (m.unit * 0.09f).coerceAtLeast(24f)
        val isDoubleTap = timestampMs - lastTapAt in 1..DOUBLE_TAP_MS &&
            hypot(x - lastTapX, y - lastTapY) <= slop
        if (isDoubleTap) {
            lastTapAt = 0L
            pointers.clear()
            active = false
            return MapGestureEvent.Locate
        }
        lastTapAt = timestampMs
        lastTapX = x
        lastTapY = y
        return null
    }

    fun onMove(points: List<MapTouchPoint>, m: ProjectedMetrics): List<MapGestureEvent> {
        if (!active || pointers.isEmpty()) return emptyList()
        val current = LinkedHashMap<Int, Pointer>()
        points.forEach { point ->
            if (pointers.containsKey(point.id)) current[point.id] = Pointer(point.x, point.y)
        }
        if (current.isEmpty()) return emptyList()
        val events = mutableListOf<MapGestureEvent>()
        if (current.size >= 2) {
            val ids = current.keys.take(2)
            val prev0 = pointers[ids[0]]
            val prev1 = pointers[ids[1]]
            val cur0 = current[ids[0]]
            val cur1 = current[ids[1]]
            if (prev0 != null && prev1 != null && cur0 != null && cur1 != null) {
                val previousDistance = hypot(prev1.x - prev0.x, prev1.y - prev0.y)
                val currentDistance = hypot(cur1.x - cur0.x, cur1.y - cur0.y)
                if (previousDistance > 1f && currentDistance > 1f) {
                    val factor = currentDistance / previousDistance
                    if (abs(factor - 1f) > 0.004f) {
                        moved = true
                        accumX = 0f
                        accumY = 0f
                        events += MapGestureEvent.Scale(
                            factor = factor.coerceIn(0.25f, 4f),
                            focusX = normalizeX((cur0.x + cur1.x) / 2f, m),
                            focusY = normalizeY((cur0.y + cur1.y) / 2f, m),
                        )
                    }
                }
            }
        } else {
            val id = current.keys.first()
            val previous = pointers[id]
            val currentPoint = current.getValue(id)
            if (previous != null) {
                accumX += currentPoint.x - previous.x
                accumY += currentPoint.y - previous.y
                val threshold = (m.unit * 0.025f).coerceAtLeast(2f)
                if (hypot(accumX, accumY) >= threshold) {
                    moved = true
                    val mapHeight = (m.tabBottom - m.contentTop).coerceAtLeast(1f)
                    events += MapGestureEvent.Scroll(
                        dx = accumX / m.usableWidth.coerceAtLeast(1f),
                        dy = accumY / mapHeight,
                    )
                    accumX = 0f
                    accumY = 0f
                }
            }
        }
        pointers.clear()
        pointers.putAll(current)
        return events
    }

    fun onRelease(pointerId: Int) {
        pointers.remove(pointerId)
        if (pointers.isEmpty()) {
            if (moved) lastTapAt = 0L
            active = false
            moved = false
            accumX = 0f
            accumY = 0f
        }
    }

    private fun inMapArea(x: Float, y: Float, m: ProjectedMetrics): Boolean =
        x >= m.contentLeft && x <= m.contentLeft + m.contentWidth &&
            y >= m.contentTop && y <= m.tabTop

    private fun normalizeX(x: Float, m: ProjectedMetrics): Float =
        ((x - m.left) / m.usableWidth.coerceAtLeast(1f)).coerceIn(0f, 1f)

    private fun normalizeY(y: Float, m: ProjectedMetrics): Float {
        val mapHeight = (m.tabBottom - m.contentTop).coerceAtLeast(1f)
        return ((y - m.contentTop) / mapHeight).coerceIn(0f, 1f)
    }

    companion object {
        const val DOUBLE_TAP_MS = 340L
    }
}
