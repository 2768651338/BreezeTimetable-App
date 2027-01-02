package com.yunshu.time.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class SegmentedDragSelectionTest {
    @Test
    fun rightDragCrossesMidpointThenClampsAtLastTab() {
        assertEquals(0.49f, draggedSegmentVisualPosition(0f, 49f, 100f, 1), 0.0001f)
        assertEquals(0.51f, draggedSegmentVisualPosition(0f, 51f, 100f, 1), 0.0001f)
        assertEquals(1f, draggedSegmentVisualPosition(0f, 180f, 100f, 1), 0.0001f)
    }

    @Test
    fun leftDragFromSecondTabCrossesMidpointThenClampsAtFirst() {
        assertEquals(0.51f, draggedSegmentVisualPosition(1f, -49f, 100f, 1), 0.0001f)
        assertEquals(0.49f, draggedSegmentVisualPosition(1f, -51f, 100f, 1), 0.0001f)
        assertEquals(0f, draggedSegmentVisualPosition(1f, -180f, 100f, 1), 0.0001f)
    }

    @Test
    fun reverseDragReturnsToStartWithoutJumping() {
        assertEquals(0.2f, draggedSegmentVisualPosition(0f, 20f, 100f, 1), 0.0001f)
        assertEquals(0.6f, draggedSegmentVisualPosition(0f, 60f, 100f, 1), 0.0001f)
        assertEquals(0.3f, draggedSegmentVisualPosition(0f, 30f, 100f, 1), 0.0001f)
    }

    @Test
    fun invalidGeometryNeverProducesNaNOrMovement() {
        assertEquals(0f, draggedSegmentVisualPosition(1f, 80f, 0f, 1), 0.0001f)
        assertEquals(0f, draggedSegmentVisualPosition(1f, 80f, 100f, 0), 0.0001f)
    }
}
