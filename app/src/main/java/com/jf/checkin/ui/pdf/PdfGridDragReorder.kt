package com.jf.checkin.ui.pdf

import androidx.compose.foundation.lazy.grid.LazyGridItemInfo
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.unit.IntSize

/**
 * 网格内可见页卡在视口坐标系中的矩形边界。
 */
internal data class GridSlotBounds(
    val index: Int,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    fun contains(x: Float, y: Float): Boolean = x in left..right && y in top..bottom
}

/**
 * 根据拖拽卡片的中心坐标，判断应换入哪个目标槽位索引。
 *
 * - 若中心落在其他可见卡片范围内，返回该目标槽位索引；
 * - 若中心落在自身当前槽位内，返回 null（避免相邻卡片反复抖动交换）；
 * - 若中心拖到末行最后一个元素之后的空白区，返回 `totalCount - 1`。
 */
internal fun findDropTargetIndex(
    draggedCenterX: Float,
    draggedCenterY: Float,
    draggingIndex: Int,
    totalCount: Int,
    visibleSlots: List<GridSlotBounds>,
): Int? {
    if (totalCount <= 1 || draggingIndex !in 0 until totalCount || visibleSlots.isEmpty()) {
        return null
    }
    val hit = visibleSlots.firstOrNull { it.contains(draggedCenterX, draggedCenterY) }
    if (hit != null) {
        return if (hit.index == draggingIndex) null else hit.index
    }
    val lastSlot = visibleSlots.maxByOrNull { it.index } ?: return null
    if (lastSlot.index == totalCount - 1 && draggingIndex != totalCount - 1) {
        val pastEndOnLastRow = draggedCenterY >= lastSlot.top && draggedCenterX > lastSlot.right
        val belowLastRow = draggedCenterY > lastSlot.bottom
        if (pastEndOnLastRow || belowLastRow) {
            return totalCount - 1
        }
    }
    return null
}

/**
 * 计算拖拽接近网格顶部/底部边缘时的自动滚动步长（像素/帧）。
 */
internal fun computeEdgeAutoScrollDelta(
    pointerY: Float,
    viewportHeight: Int,
    edgeThresholdPx: Float,
    maxSpeedPx: Float,
): Float {
    if (viewportHeight <= 0 || edgeThresholdPx <= 0f || maxSpeedPx <= 0f) return 0f
    val bottomEdgeStart = viewportHeight - edgeThresholdPx
    return when {
        pointerY < edgeThresholdPx -> {
            val ratio = ((edgeThresholdPx - pointerY) / edgeThresholdPx).coerceIn(0f, 1f)
            -(ratio * maxSpeedPx)
        }
        pointerY > bottomEdgeStart -> {
            val ratio = ((pointerY - bottomEdgeStart) / edgeThresholdPx).coerceIn(0f, 1f)
            ratio * maxSpeedPx
        }
        else -> 0f
    }
}

/**
 * PDF 缩略图网格的长按拖拽排序状态机。
 *
 * 约定：调用方将水平外边距放在 `LazyVerticalGrid` 的 `Modifier.padding(horizontal = ...)`，
 * 网格自身仅保留垂直 `contentPadding`（由 `layoutInfo.viewportStartOffset` 精确还原），
 * 因此 `item.offset.x` 与 `item.offset.y - viewportStartOffset` 与 `pointerInput` 坐标完全对齐。
 */
@Stable
internal class PdfGridDragState(
    val gridState: LazyGridState,
    private val getOnMovePage: () -> (Int, Int) -> Unit,
    private val getHaptic: () -> HapticFeedback,
) {
    var draggingKey by mutableStateOf<Any?>(null)
        private set

    var draggingOrigIndex by mutableStateOf<Int?>(null)
        private set

    var pointerInViewport by mutableStateOf(Offset.Zero)
        private set

    private var grabOffsetInItem by mutableStateOf(Offset.Zero)
    private var draggedItemSize by mutableStateOf(IntSize.Zero)
    private var lastKnownTranslation by mutableStateOf(Offset.Zero)

    val isDragging: Boolean
        get() = draggingKey != null

    private fun itemTopLeftInViewport(item: LazyGridItemInfo): Offset {
        val topPadding = -gridState.layoutInfo.viewportStartOffset
        return Offset(
            x = item.offset.x.toFloat(),
            y = item.offset.y.toFloat() + topPadding,
        )
    }

    /**
     * 计算正在拖拽卡片相对于其当前布局槽位的平移量，使卡片始终紧贴手指。
     */
    fun translationFor(key: Any): Offset {
        if (draggingKey != key) return Offset.Zero
        val desiredTopLeft = pointerInViewport - grabOffsetInItem
        val currentInfo = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
        if (currentInfo == null) {
            return lastKnownTranslation
        }
        val slotTopLeft = itemTopLeftInViewport(currentInfo)
        val translation = desiredTopLeft - slotTopLeft
        lastKnownTranslation = translation
        return translation
    }

    fun onDragStart(startOffset: Offset, pageOrder: List<Int>): Boolean {
        val hit = gridState.layoutInfo.visibleItemsInfo.firstOrNull { item ->
            val topLeft = itemTopLeftInViewport(item)
            startOffset.x in topLeft.x..(topLeft.x + item.size.width) &&
                startOffset.y in topLeft.y..(topLeft.y + item.size.height)
        } ?: return false

        val origIndex = pageOrder.getOrNull(hit.index) ?: return false
        val slotTopLeft = itemTopLeftInViewport(hit)
        draggingKey = hit.key
        draggingOrigIndex = origIndex
        pointerInViewport = startOffset
        grabOffsetInItem = startOffset - slotTopLeft
        draggedItemSize = hit.size
        lastKnownTranslation = Offset.Zero
        getHaptic().performHapticFeedback(HapticFeedbackType.LongPress)
        return true
    }

    fun onDragBy(dragAmount: Offset) {
        if (draggingKey == null) return
        pointerInViewport += dragAmount
        checkAndSwapIfNeeded()
    }

    fun checkAndSwapIfNeeded() {
        val key = draggingKey ?: return
        val layoutInfo = gridState.layoutInfo
        val visibleItems = layoutInfo.visibleItemsInfo
        val currentItem = visibleItems.firstOrNull { it.key == key } ?: return

        val desiredTopLeft = pointerInViewport - grabOffsetInItem
        val centerX = desiredTopLeft.x + draggedItemSize.width / 2f
        val centerY = desiredTopLeft.y + draggedItemSize.height / 2f

        val slots = visibleItems.map { item ->
            val tl = itemTopLeftInViewport(item)
            GridSlotBounds(
                index = item.index,
                left = tl.x,
                top = tl.y,
                right = tl.x + item.size.width,
                bottom = tl.y + item.size.height,
            )
        }

        val targetIndex = findDropTargetIndex(
            draggedCenterX = centerX,
            draggedCenterY = centerY,
            draggingIndex = currentItem.index,
            totalCount = layoutInfo.totalItemsCount,
            visibleSlots = slots,
        ) ?: return

        val firstIdx = gridState.firstVisibleItemIndex
        val firstOff = gridState.firstVisibleItemScrollOffset
        getOnMovePage().invoke(currentItem.index, targetIndex)
        if (currentItem.index == firstIdx || targetIndex == firstIdx) {
            gridState.requestScrollToItem(firstIdx, firstOff)
        }
        getHaptic().performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun onDragEndOrCancel() {
        draggingKey = null
        draggingOrigIndex = null
        pointerInViewport = Offset.Zero
        grabOffsetInItem = Offset.Zero
        draggedItemSize = IntSize.Zero
        lastKnownTranslation = Offset.Zero
    }
}

@Composable
internal fun rememberPdfGridDragState(
    gridState: LazyGridState,
    onMovePage: (Int, Int) -> Unit,
    haptic: HapticFeedback,
): PdfGridDragState {
    val latestOnMove by rememberUpdatedState(onMovePage)
    val latestHaptic by rememberUpdatedState(haptic)
    return remember(gridState) {
        PdfGridDragState(
            gridState = gridState,
            getOnMovePage = { latestOnMove },
            getHaptic = { latestHaptic },
        )
    }
}
