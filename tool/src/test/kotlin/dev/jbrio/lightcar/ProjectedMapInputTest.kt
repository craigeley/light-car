package dev.jbrio.lightcar

import dev.jbrio.lightcar.car.ProjectionLayout
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProjectedMapInputTest {
    private val layout = ProjectionLayout.full(1280, 720)
    private val m = projectionMetrics(layout)
    private val mapX = m.left + m.usableWidth * 0.5f
    private val mapY = m.contentTop + m.contentHeight * 0.6f

    @Test
    fun `view port excludes guidance band and control bar`() {
        val viewport = navMapViewport(layout)
        assertTrue(viewport.left > 0f && viewport.left < 0.1f)
        assertTrue(viewport.right > 0.9f && viewport.right < 1f)
        assertTrue(viewport.top > 0.35f && viewport.top < 0.5f)
        assertTrue(viewport.bottom > 0.75f && viewport.bottom < 0.95f)
        assertTrue(viewport.bottom > viewport.top)

        val inset = ProjectionLayout.full(1280, 720).copy(insetTop = 40, insetBottom = 30)
        val inner = navMapViewport(inset)
        assertTrue(inner.left in 0f..1f && inner.top in 0f..1f)
        assertTrue(inner.right in 0.9f..1f && inner.bottom in 0.7f..1f)
    }

    @Test
    fun `map frame viewport accounts for the center crop of the map image`() {
        val layout = ProjectionLayout.full(1280, 720)
        val crop = mapSourceCrop(layout)
        assertEquals(0f, crop.left, 0.001f)
        assertEquals(1f, crop.right, 0.001f)
        assertEquals(0.0275f, crop.top, 0.002f)
        assertEquals(0.9725f, crop.bottom, 0.002f)

        val viewport = navMapFrameViewport(layout)
        assertEquals(0.0309f, viewport.left, 0.002f)
        assertEquals(0.9691f, viewport.right, 0.002f)
        assertEquals(0.4275f, viewport.top, 0.002f)
        assertEquals(0.8375f, viewport.bottom, 0.002f)
    }

    @Test
    fun `map frame viewport stays inside the source crop for wide tall and inset layouts`() {
        val layouts = listOf(
            ProjectionLayout.full(1280, 720),
            ProjectionLayout.full(800, 1200),
            ProjectionLayout.full(1920, 720).copy(insetLeft = 40, insetTop = 20, insetRight = 40, insetBottom = 70),
            ProjectionLayout.full(1280, 720).copy(marginLeft = 15, marginTop = 10, insetLeft = 30, insetBottom = 40),
        )
        for (layout in layouts) {
            val m = projectionMetrics(layout)
            val crop = mapSourceCrop(layout)
            val viewport = navMapFrameViewport(layout)
            val dstAspect = layout.contentWidth.toFloat() / (m.tabBottom - m.contentTop)
            val cropAspect = (crop.width * 16f / 9f) / crop.height
            assertEquals(dstAspect, cropAspect, 0.01f, "crop should fill the map destination without stretch")
            assertTrue(viewport.left >= crop.left - 0.001f && viewport.right <= crop.right + 0.001f)
            assertTrue(viewport.top >= crop.top - 0.001f && viewport.bottom <= crop.bottom + 0.001f)
            assertTrue(viewport.right > viewport.left && viewport.bottom > viewport.top)
        }
    }

    @Test
    fun `single finger drag emits normalized scroll deltas`() {
        val gesture = ProjectedMapGesture()
        assertNull(gesture.onPress(1, mapX, mapY, 1_000L, m))
        val events = gesture.onMove(listOf(MapTouchPoint(1, mapX + 60f, mapY + 30f)), m)
        val scroll = assertIs<MapGestureEvent.Scroll>(events.single())
        assertEquals(60f / m.usableWidth, scroll.dx, 0.001f)
        assertEquals(30f / (m.tabBottom - m.contentTop), scroll.dy, 0.001f)
        gesture.onRelease(1)
        assertTrue(gesture.onMove(listOf(MapTouchPoint(1, mapX + 120f, mapY + 60f)), m).isEmpty())
    }

    @Test
    fun `pinch emits scale factor and midpoint focus`() {
        val gesture = ProjectedMapGesture()
        val y = m.contentTop + m.contentHeight * 0.45f
        assertNull(gesture.onPress(1, mapX - 100f, y, 1_000L, m))
        assertNull(gesture.onPress(2, mapX + 100f, y, 1_010L, m))
        val events = gesture.onMove(
            listOf(
                MapTouchPoint(1, mapX - 150f, y),
                MapTouchPoint(2, mapX + 150f, y),
            ),
            m,
        )
        val scale = assertIs<MapGestureEvent.Scale>(events.single())
        assertEquals(1.5f, scale.factor, 0.01f)
        assertTrue(abs(scale.focusX - 0.5f) < 0.02f)
        assertTrue(scale.focusY in 0f..1f)
    }

    @Test
    fun `map gestures work across the full content width including side padding`() {
        val gesture = ProjectedMapGesture()
        val x = m.left - m.unit * 0.02f
        assertNull(gesture.onPress(1, x, mapY, 1_000L, m))
        val events = gesture.onMove(listOf(MapTouchPoint(1, x + 60f, mapY + 20f)), m)
        assertIs<MapGestureEvent.Scroll>(events.single())
        gesture.onRelease(1)
        // Outside the content rectangle still ignores the touch.
        assertNull(gesture.onPress(1, m.contentLeft - 5f, mapY, 1_000L, m))
    }

    @Test
    fun `control bar touches are not map gestures`() {
        val gesture = ProjectedMapGesture()
        val barY = (m.tabTop + m.tabBottom) / 2f
        assertNull(gesture.onPress(1, mapX, barY, 1_000L, m))
        assertTrue(gesture.onMove(listOf(MapTouchPoint(1, mapX + 100f, barY)), m).isEmpty())
    }

    @Test
    fun `double tap requests recenter`() {
        val gesture = ProjectedMapGesture()
        assertNull(gesture.onPress(1, mapX, mapY, 1_000L, m))
        gesture.onRelease(1)
        assertEquals(
            MapGestureEvent.Locate,
            gesture.onPress(1, mapX + 8f, mapY + 8f, 1_300L, m),
        )
    }

    @Test
    fun `drag between taps cancels double tap`() {
        val gesture = ProjectedMapGesture()
        assertNull(gesture.onPress(1, mapX, mapY, 1_000L, m))
        gesture.onMove(listOf(MapTouchPoint(1, mapX + 80f, mapY)), m)
        gesture.onRelease(1)
        assertNull(gesture.onPress(1, mapX, mapY, 1_300L, m))
    }
}
