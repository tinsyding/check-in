package com.jf.checkin.ui.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfGridDragReorderTest {

    // 2 列 5 页的网格布局：
    // [0] [1]
    // [2] [3]
    // [4] (空)
    private val sampleSlots = listOf(
        GridSlotBounds(index = 0, left = 0f, top = 0f, right = 100f, bottom = 140f),
        GridSlotBounds(index = 1, left = 110f, top = 0f, right = 210f, bottom = 140f),
        GridSlotBounds(index = 2, left = 0f, top = 150f, right = 100f, bottom = 290f),
        GridSlotBounds(index = 3, left = 110f, top = 150f, right = 210f, bottom = 290f),
        GridSlotBounds(index = 4, left = 0f, top = 300f, right = 100f, bottom = 440f),
    )

    @Test
    fun findDropTargetIndexReturnsTargetWhenEnteringAnotherSlot() {
        val target = findDropTargetIndex(
            draggedCenterX = 150f,
            draggedCenterY = 200f,
            draggingIndex = 0,
            totalCount = 5,
            visibleSlots = sampleSlots,
        )
        assertEquals(3, target)
    }

    @Test
    fun findDropTargetIndexReturnsNullWhenStayingInOwnSlot() {
        val target = findDropTargetIndex(
            draggedCenterX = 50f,
            draggedCenterY = 70f,
            draggingIndex = 0,
            totalCount = 5,
            visibleSlots = sampleSlots,
        )
        assertNull(target)
    }

    @Test
    fun findDropTargetIndexMovesToEndWhenDraggedIntoTrailingEmptySpace() {
        val targetRightOfLast = findDropTargetIndex(
            draggedCenterX = 160f,
            draggedCenterY = 360f,
            draggingIndex = 1,
            totalCount = 5,
            visibleSlots = sampleSlots,
        )
        assertEquals(4, targetRightOfLast)

        val targetBelowLast = findDropTargetIndex(
            draggedCenterX = 40f,
            draggedCenterY = 470f,
            draggingIndex = 0,
            totalCount = 5,
            visibleSlots = sampleSlots,
        )
        assertEquals(4, targetBelowLast)
    }

    @Test
    fun findDropTargetIndexReturnsNullWhenAlreadyLastOrSinglePage() {
        assertNull(
            findDropTargetIndex(
                draggedCenterX = 160f,
                draggedCenterY = 360f,
                draggingIndex = 4,
                totalCount = 5,
                visibleSlots = sampleSlots,
            )
        )
        assertNull(
            findDropTargetIndex(
                draggedCenterX = 50f,
                draggedCenterY = 70f,
                draggingIndex = 0,
                totalCount = 1,
                visibleSlots = listOf(sampleSlots.first()),
            )
        )
    }

    @Test
    fun computeEdgeAutoScrollDeltaScalesAndClampsAtEdges() {
        // 中间区域不触发滚动
        assertEquals(
            0f,
            computeEdgeAutoScrollDelta(
                pointerY = 500f,
                viewportHeight = 1000,
                edgeThresholdPx = 100f,
                maxSpeedPx = 20f,
            ),
            0.001f,
        )

        // 顶部边缘向上滚动（负值）
        val topMid = computeEdgeAutoScrollDelta(
            pointerY = 50f,
            viewportHeight = 1000,
            edgeThresholdPx = 100f,
            maxSpeedPx = 20f,
        )
        assertEquals(-10f, topMid, 0.001f)

        // 超出顶部边界时限幅到 -maxSpeedPx
        val topClamped = computeEdgeAutoScrollDelta(
            pointerY = -30f,
            viewportHeight = 1000,
            edgeThresholdPx = 100f,
            maxSpeedPx = 20f,
        )
        assertEquals(-20f, topClamped, 0.001f)

        // 底部边缘向下滚动（正值）
        val bottomNear = computeEdgeAutoScrollDelta(
            pointerY = 950f,
            viewportHeight = 1000,
            edgeThresholdPx = 100f,
            maxSpeedPx = 20f,
        )
        assertTrue(bottomNear > 0f)
        assertEquals(10f, bottomNear, 0.001f)
    }
}
