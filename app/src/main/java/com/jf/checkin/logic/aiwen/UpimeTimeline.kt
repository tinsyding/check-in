package com.jf.checkin.logic.aiwen

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 爱问云 / Plaso 录制微课（Upime `info.plist`）协议解析与时间轴状态机。
 *
 * 本文件不依赖 Android 图形或 `org.json` 存根类，便于在 JVM 单元测试中直接验证解析、
 * 事件回放、橡皮擦、编辑变换、翻页与分辨率对齐逻辑。
 */
object UpimeTimeline {

    // 常用指令码（与 Plaso Upime v6-v8 协议对齐）
    const val CMD_INPUT_IMG = 1
    const val CMD_UPDATE_IMG = 2
    const val CMD_POSITION = 5
    const val CMD_SCROLL_POS = 6
    const val CMD_CLEAR = 7
    const val CMD_LINE = 8
    const val CMD_DELETE = 10
    const val CMD_UPDATE_TEXT = 11
    const val CMD_SIZE = 12
    const val CMD_ERASER = 16
    const val CMD_FRAME = 20
    const val CMD_LASER_POINTER = 21
    const val CMD_BK_PAPER = 22
    const val CMD_ROTATE = 31
    const val CMD_CREATE_CONTAINER = 34
    const val CMD_SYNC_PAGE = 35
    const val CMD_SHOW_PAGE = 36
    const val CMD_CONTAINER_CHANGE = 50
    const val CMD_CANVAS_SIZE = 52
    const val CMD_IMG_INDEX = 53
    const val CMD_VIEW_ZOOM = 58
    const val CMD_OBJECT_ERASER = 66
    const val CMD_EDIT_ELEMENT = 68
    const val CMD_BATCH_DELETE = 69
    const val CMD_BATCH_CREATE = 70
    const val CMD_VIEW_RECT = 76

    const val CMD_TRIANGLE = 100
    const val CMD_RECT = 101
    const val CMD_ELLIPSE = 102
    const val CMD_LINE_GRAPH = 103
    const val CMD_SQUARE = 104
    const val CMD_CIRCLE = 105
    const val CMD_DASHED_LINE_GRAPH = 106
    const val CMD_ARROW_LINE = 107
    const val CMD_PARALLELOGRAM = 108
    const val CMD_SECTOR = 109
    const val CMD_ARC = 110

    // 元素类型（oP）
    const val ELE_IMG = 0
    const val ELE_TEXT = 1
    const val ELE_LINE = 5

    // EDIT_ELEMENT 属性类型（mQ）
    const val EDIT_POSITION = 0
    const val EDIT_COLOR = 1
    const val EDIT_FONT_SIZE = 2
    const val EDIT_LINE_WIDTH = 3
    const val EDIT_LINE_STYLE = 4
    const val EDIT_SIZE = 5
    const val EDIT_POSITION_SIZE = 6
    const val EDIT_ROTATE = 7
    const val EDIT_PROPERTIES = 8

    const val DEFAULT_BG_COLOR = 0xFFF5F8FA.toInt()
    const val DEFAULT_VIEWPORT_WIDTH = 1280f
    const val DEFAULT_VIEWPORT_HEIGHT = 853.33f
    const val DEFAULT_CANVAS_WIDTH = 1280f
    const val DEFAULT_CANVAS_HEIGHT = 3600f

    private val POINT_SHAPE_TYPES = setOf(
        CMD_TRIANGLE, CMD_LINE_GRAPH, CMD_DASHED_LINE_GRAPH, CMD_ARROW_LINE, CMD_SECTOR, CMD_ARC
    )
    private val BOX_SHAPE_TYPES = setOf(
        CMD_RECT, CMD_ELLIPSE, CMD_SQUARE, CMD_CIRCLE, CMD_PARALLELOGRAM
    )

    data class ElementKey(
        val eleType: Int,
        val id: Int
    )

    sealed class BoardElement {
        abstract val id: Int
        abstract val eleType: Int
        abstract var zIndex: Int
        abstract var rotateDeg: Float
    }

    data class ImageElement(
        override val id: Int,
        var addr: String,
        var x: Float,
        var y: Float,
        var width: Float,
        var height: Float,
        override var rotateDeg: Float = 0f,
        override var zIndex: Int = 0
    ) : BoardElement() {
        override val eleType: Int get() = ELE_IMG
    }

    data class StrokeElement(
        override val id: Int,
        val points: MutableList<Float>,
        var strokeWidth: Float,
        var argb: Int,
        var strokeStyle: Int = 0,
        val isEraser: Boolean = false,
        var offsetX: Float = 0f,
        var offsetY: Float = 0f,
        override var rotateDeg: Float = 0f,
        override var zIndex: Int = 0
    ) : BoardElement() {
        override val eleType: Int get() = ELE_LINE
    }

    data class ShapeElement(
        override val id: Int,
        val shapeType: Int,
        val points: MutableList<Float> = ArrayList(),
        var x: Float = 0f,
        var y: Float = 0f,
        var width: Float = 0f,
        var height: Float = 0f,
        var strokeWidth: Float = 3f,
        var argb: Int = 0xFF1A1A1A.toInt(),
        var strokeStyle: Int = 0,
        override var rotateDeg: Float = 0f,
        override var zIndex: Int = 0
    ) : BoardElement() {
        override val eleType: Int get() = shapeType
    }

    data class TextElement(
        override val id: Int,
        var text: String,
        var fontSize: Float,
        var argb: Int,
        var x: Float,
        var y: Float,
        var width: Float,
        var height: Float,
        override var rotateDeg: Float = 0f,
        override var zIndex: Int = 0
    ) : BoardElement() {
        override val eleType: Int get() = ELE_TEXT
    }

    data class ViewRect(
        val left: Float,
        val top: Float,
        val width: Float,
        val height: Float
    )

    data class LaserCursor(
        val x: Float,
        val y: Float
    )

    data class RawTimelineEvent(
        val timeMs: Long,
        val order: Int,
        val containerId: Int,
        val pageNo: Int,
        val cmdType: Int,
        val raw: List<Any?>
    )

    data class UpimeDocument(
        val version: Double,
        val durationMs: Long,
        val viewportWidth: Float,
        val viewportHeight: Float,
        val audioPath: String?,
        val referencedImages: Set<String>,
        val events: List<RawTimelineEvent>
    )

    class PageState {
        var bgColorArgb: Int = DEFAULT_BG_COLOR
        var bgPaper: String = "paper_bg_blank.png"
        var scrollY: Float = 0f
        var viewRect: ViewRect? = null
        var activeLaser: LaserCursor? = null
        val elements: LinkedHashMap<ElementKey, BoardElement> = LinkedHashMap()
    }

    class ContainerState(val containerId: Int) {
        var canvasWidth: Float = DEFAULT_CANVAS_WIDTH
        var canvasHeight: Float = DEFAULT_CANVAS_HEIGHT
        var activePageNo: Int = 1
        val pages: HashMap<Int, PageState> = HashMap()

        fun page(pageNo: Int): PageState {
            val safe = if (pageNo <= 0) 1 else pageNo
            return pages.getOrPut(safe) { PageState() }
        }
    }

    /**
     * 解析 `info.plist` JSON 字符串为可回放的 [UpimeDocument]。
     */
    fun parse(jsonText: String, fallbackDurationSec: Long = 0L): UpimeDocument {
        val root = SimpleJsonParser(jsonText).parseValue() as? Map<*, *>
            ?: throw IllegalArgumentException("微课板书数据格式异常")
        val version = root.asDouble("version", 0.0)
        val layers = root["layers"] as? List<*>
            ?: throw IllegalArgumentException("该微课格式暂不支持离线合成（缺少板书图层数据）")

        val startRecordTime = root.asLong("startRecordTime", 0L)
        val recordTime = root.asLong("recordTime", 0L)
        val vtOffset = if (startRecordTime > 0L && recordTime > 0L && startRecordTime > recordTime) {
            startRecordTime - recordTime
        } else {
            0L
        }

        var durationMs = root.asLong("duration", 0L)
        if (durationMs <= 0L) {
            durationMs = root.asLong("originalDuration", 0L)
        }
        if (durationMs <= 0L && root.containsKey("recordPeriod")) {
            durationMs = (root.asDouble("recordPeriod", 0.0) * 1000.0).toLong()
        }
        if (vtOffset > 0L && durationMs > vtOffset) {
            durationMs -= vtOffset
        }

        val (vpW, vpH) = parseDimension(root.asString("d"))
            ?: (DEFAULT_VIEWPORT_WIDTH to DEFAULT_VIEWPORT_HEIGHT)

        val audioPath = extractAudioPath(root)
        val referencedImages = LinkedHashSet<String>()
        val events = ArrayList<RawTimelineEvent>()
        var seq = 0

        fun collectCmd(containerId: Int, pageNo: Int, arr: List<Any?>) {
            if (arr.size < 2) return
            val rawTime = arr.longAt(0, 0L)
            val adjTime = max(0L, rawTime - vtOffset)
            val cmdType = arr.intAt(1, -1)
            when (cmdType) {
                CMD_BATCH_CREATE -> {
                    val innerList = arr.listAt(2) ?: return
                    for (item in innerList) {
                        val inner = item as? List<*> ?: continue
                        val expanded = ArrayList<Any?>(inner.size + 1)
                        expanded.add(rawTime)
                        expanded.addAll(inner)
                        collectCmd(containerId, pageNo, expanded)
                    }
                }
                CMD_FRAME -> {
                    val innerList = arr.listAt(3) ?: return
                    for (item in innerList) {
                        val inner = item as? List<*> ?: continue
                        collectCmd(containerId, pageNo, inner)
                    }
                }
                else -> {
                    if (cmdType == CMD_INPUT_IMG || cmdType == CMD_UPDATE_IMG) {
                        val addr = arr.stringAt(3).trim()
                        if (addr.isNotEmpty() && !isBuiltinPaper(addr)) {
                            referencedImages.add(addr)
                        }
                    }
                    events.add(
                        RawTimelineEvent(
                            timeMs = adjTime,
                            order = seq++,
                            containerId = containerId,
                            pageNo = pageNo,
                            cmdType = cmdType,
                            raw = arr
                        )
                    )
                }
            }
        }

        for (cIdx in layers.indices) {
            val containerArr = layers[cIdx] as? List<*> ?: continue
            for (pIdx in containerArr.indices) {
                val pageCmds = containerArr[pIdx] as? List<*> ?: continue
                for (entry in pageCmds) {
                    val cmd = entry as? List<*> ?: continue
                    collectCmd(containerId = cIdx, pageNo = pIdx, arr = cmd)
                }
            }
        }

        events.sortWith(compareBy<RawTimelineEvent>({ it.timeMs }, { it.order }))

        val lastEventMs = events.lastOrNull()?.timeMs ?: 0L
        if (durationMs <= 0L) {
            durationMs = max(fallbackDurationSec * 1000L, lastEventMs + 1000L)
        } else if (durationMs < 500L && fallbackDurationSec > 0L) {
            durationMs = fallbackDurationSec * 1000L
        }

        return UpimeDocument(
            version = version,
            durationMs = max(1000L, durationMs),
            viewportWidth = vpW,
            viewportHeight = vpH,
            audioPath = audioPath,
            referencedImages = referencedImages,
            events = events
        )
    }

    /**
     * 计算与视频硬件编码器高度兼容的 16 像素对齐输出尺寸，尽量保持原始画布宽高比。
     */
    fun computeOutputDimensions(
        viewportWidth: Float,
        viewportHeight: Float,
        maxWidth: Int = 1280,
        maxHeight: Int = 864
    ): Pair<Int, Int> {
        val safeW = if (viewportWidth > 16f) viewportWidth else DEFAULT_VIEWPORT_WIDTH
        val safeH = if (viewportHeight > 16f) viewportHeight else DEFAULT_VIEWPORT_HEIGHT
        val targetAspect = safeW / safeH

        val upperW = ((min(maxWidth.toFloat(), safeW) / 16f).roundToInt() * 16).coerceIn(320, maxWidth)
        val lowerW = (((upperW * 0.78f) / 16f).roundToInt() * 16).coerceAtLeast(320)

        var bestW = upperW
        var bestH = ((upperW / targetAspect) / 16f).roundToInt() * 16
        bestH = bestH.coerceIn(240, maxHeight)
        var bestErr = Float.MAX_VALUE

        var w = upperW
        while (w >= lowerW) {
            val h = (((w / targetAspect) / 16f).roundToInt() * 16).coerceIn(240, maxHeight)
            val err = abs((w.toFloat() / h.toFloat()) - targetAspect)
            if (err < bestErr - 0.0005f) {
                bestErr = err
                bestW = w
                bestH = h
            }
            w -= 16
        }
        return bestW to bestH
    }

    /**
     * 顺序时间轴播放器状态机，按时间戳增量推进白板状态。
     */
    class PlaybackState(private val doc: UpimeDocument) {
        var viewportWidth: Float = doc.viewportWidth
            private set
        var viewportHeight: Float = doc.viewportHeight
            private set
        var activeContainerId: Int = 1
            private set
        private val containers: HashMap<Int, ContainerState> = HashMap()
        private var cursor: Int = 0
        private var zCounter: Int = 1

        init {
            containers[1] = ContainerState(1)
        }

        fun currentContainer(): ContainerState =
            containers.getOrPut(activeContainerId) { ContainerState(activeContainerId) }

        fun currentPage(): PageState {
            val container = currentContainer()
            return container.page(container.activePageNo)
        }

        /**
         * 推进到 [timeMs]（毫秒），返回本步是否产生画面状态变化。
         */
        fun advanceTo(timeMs: Long): Boolean {
            var changed = false
            val events = doc.events
            while (cursor < events.size && events[cursor].timeMs <= timeMs) {
                if (applyEvent(events[cursor])) {
                    changed = true
                }
                cursor++
            }
            return changed
        }

        private fun applyEvent(ev: RawTimelineEvent): Boolean {
            val raw = ev.raw
            when (ev.cmdType) {
                CMD_CREATE_CONTAINER -> {
                    val containerId = raw.intAt(3, 1)
                    val size = raw.listAt(7)
                    if (size != null && size.size >= 2) {
                        val w = size.floatAt(0, 0f)
                        val h = size.floatAt(1, 0f)
                        if (w > 64f && h > 64f && containerId == 1) {
                            viewportWidth = w
                            viewportHeight = h
                        }
                    }
                    if (containerId > 0) {
                        containers.getOrPut(containerId) { ContainerState(containerId) }
                        if (containerId == 1) activeContainerId = 1
                    }
                    return true
                }

                CMD_CONTAINER_CHANGE -> {
                    val cid = raw.intAt(2, 1)
                    if (cid > 0 && containers.containsKey(cid)) {
                        activeContainerId = cid
                        return true
                    }
                    return false
                }

                CMD_CANVAS_SIZE -> {
                    val container = containers.getOrPut(max(1, ev.containerId)) {
                        ContainerState(max(1, ev.containerId))
                    }
                    val size = raw.listAt(2) ?: return false
                    val w = size.floatAt(0, 0f)
                    val h = size.floatAt(1, 0f)
                    if (w > 64f && h > 64f) {
                        container.canvasWidth = w
                        container.canvasHeight = h
                        return true
                    }
                    return false
                }

                CMD_SHOW_PAGE, CMD_SYNC_PAGE -> {
                    val container = containers.getOrPut(max(1, ev.containerId)) {
                        ContainerState(max(1, ev.containerId))
                    }
                    val pageNo = raw.intAt(2, 1)
                    if (pageNo > 0) {
                        container.activePageNo = pageNo
                        container.page(pageNo)
                        return true
                    }
                    return false
                }
            }

            val cid = max(1, ev.containerId)
            val container = containers.getOrPut(cid) { ContainerState(cid) }
            val pageNo = if (ev.pageNo > 0) ev.pageNo else container.activePageNo
            val page = container.page(pageNo)

            return when (ev.cmdType) {
                CMD_SCROLL_POS -> {
                    page.scrollY = raw.floatAt(2, 0f).coerceAtLeast(0f)
                    true
                }

                CMD_CLEAR -> {
                    val iter = page.elements.entries.iterator()
                    while (iter.hasNext()) {
                        val ele = iter.next().value
                        if (ele !is ImageElement) iter.remove()
                    }
                    page.activeLaser = null
                    true
                }

                CMD_BK_PAPER -> {
                    val addr = raw.stringAt(3).trim()
                    if (addr.isNotEmpty()) page.bgPaper = addr
                    val bgHex = raw.stringAt(6).trim()
                    val parsedColor = parseHexColor(bgHex)
                    if (parsedColor != null) {
                        page.bgColorArgb = parsedColor
                    } else if (addr.contains("blackboard")) {
                        page.bgColorArgb = 0xFF315A55.toInt()
                    } else if (addr.contains("-black")) {
                        page.bgColorArgb = 0xFF2E3038.toInt()
                    }
                    true
                }

                CMD_INPUT_IMG -> {
                    val id = raw.intAt(2, 0)
                    val addr = raw.stringAt(3).trim()
                    val pos = raw.listAt(4)
                    val size = raw.listAt(5)
                    val rotate = raw.floatAt(7, 0f)
                    val zIndex = if (raw.size > 8 && raw[8] != null) raw.intAt(8, nextZ()) else nextZ()
                    val ele = ImageElement(
                        id = id,
                        addr = addr,
                        x = pos?.floatAt(0, 0f) ?: 0f,
                        y = pos?.floatAt(1, 0f) ?: 0f,
                        width = size?.floatAt(0, 0f) ?: 0f,
                        height = size?.floatAt(1, 0f) ?: 0f,
                        rotateDeg = rotate,
                        zIndex = zIndex
                    )
                    page.elements[ElementKey(ELE_IMG, id)] = ele
                    true
                }

                CMD_UPDATE_IMG -> {
                    val id = raw.intAt(2, 0)
                    val addr = raw.stringAt(3).trim()
                    val existing = page.elements[ElementKey(ELE_IMG, id)] as? ImageElement ?: return false
                    if (addr.isNotEmpty()) existing.addr = addr
                    true
                }

                CMD_LINE -> applyLine(page, raw, isEraser = false)

                CMD_ERASER -> applyLine(page, raw, isEraser = true)

                CMD_LASER_POINTER -> {
                    val isEnd = raw.intAt(3, 0) == 0
                    if (isEnd) {
                        page.activeLaser = null
                    } else {
                        val pts = raw.listAt(4)
                        if (pts != null && pts.size >= 2) {
                            val lx = pts.floatAt(pts.size - 2, 0f)
                            val ly = pts.floatAt(pts.size - 1, 0f)
                            page.activeLaser = LaserCursor(lx, ly)
                        }
                    }
                    true
                }

                CMD_UPDATE_TEXT -> applyText(page, raw)

                CMD_DELETE -> {
                    val id = raw.intAt(2, 0)
                    val eleType = raw.intAt(3, ELE_LINE)
                    page.elements.remove(ElementKey(eleType, id)) != null
                }

                CMD_OBJECT_ERASER -> {
                    val actions = raw.listAt(6) ?: return false
                    var removed = false
                    for (entry in actions) {
                        val pair = entry as? List<*> ?: continue
                        val id = pair.intAt(0, 0)
                        val eleType = pair.intAt(1, ELE_LINE)
                        if (page.elements.remove(ElementKey(eleType, id)) != null) {
                            removed = true
                        }
                    }
                    removed
                }

                CMD_BATCH_DELETE -> {
                    val actions = raw.listAt(2) ?: return false
                    var removed = false
                    for (entry in actions) {
                        val pair = entry as? List<*> ?: continue
                        val id = pair.intAt(0, 0)
                        val eleType = pair.intAt(1, ELE_LINE)
                        if (page.elements.remove(ElementKey(eleType, id)) != null) {
                            removed = true
                        }
                    }
                    removed
                }

                CMD_POSITION -> {
                    val id = raw.intAt(2, 0)
                    val eleType = raw.intAt(3, 0)
                    updateElementPosSize(page, ElementKey(eleType, id), raw.listAt(4), raw.listAt(5))
                }

                CMD_SIZE -> {
                    val id = raw.intAt(2, 0)
                    val eleType = raw.intAt(3, 0)
                    updateElementPosSize(page, ElementKey(eleType, id), null, raw.listAt(4))
                }

                CMD_ROTATE -> {
                    val id = raw.intAt(2, 0)
                    val eleType = raw.intAt(3, 0)
                    val deg = raw.floatAt(4, 0f)
                    val ele = page.elements[ElementKey(eleType, id)] ?: return false
                    ele.rotateDeg = deg
                    true
                }

                CMD_IMG_INDEX -> {
                    val id = raw.intAt(2, 0)
                    val eleType = raw.intAt(3, 0)
                    val z = raw.intAt(4, nextZ())
                    val ele = page.elements[ElementKey(eleType, id)] ?: return false
                    ele.zIndex = z
                    true
                }

                CMD_EDIT_ELEMENT -> applyEditElement(page, raw)

                CMD_VIEW_ZOOM -> {
                    val pos = raw.listAt(3)
                    val size = raw.listAt(4)
                    if (pos != null && size != null && pos.size >= 2 && size.size >= 2) {
                        val w = size.floatAt(0, 0f)
                        val h = size.floatAt(1, 0f)
                        page.viewRect = if (w > 10f && h > 10f) {
                            ViewRect(
                                left = pos.floatAt(0, 0f),
                                top = pos.floatAt(1, 0f),
                                width = w,
                                height = h
                            )
                        } else {
                            null
                        }
                        true
                    } else {
                        page.viewRect = null
                        true
                    }
                }

                CMD_VIEW_RECT -> {
                    val list = raw.listAt(2)
                    val first = list?.firstOrNull() as? List<*>
                    val pos = first?.listAt(0)
                    val size = first?.listAt(1)
                    if (pos != null && size != null && pos.size >= 2 && size.size >= 2) {
                        val w = size.floatAt(0, 0f)
                        val h = size.floatAt(1, 0f)
                        if (w > 10f && h > 10f) {
                            page.viewRect = ViewRect(
                                left = pos.floatAt(0, 0f),
                                top = pos.floatAt(1, 0f),
                                width = w,
                                height = h
                            )
                            return true
                        }
                    }
                    false
                }

                in POINT_SHAPE_TYPES -> applyPointShape(page, ev.cmdType, raw)

                in BOX_SHAPE_TYPES -> applyBoxShape(page, ev.cmdType, raw)

                else -> false
            }
        }

        private fun applyLine(page: PageState, raw: List<Any?>, isEraser: Boolean): Boolean {
            val id = raw.intAt(2, 0)
            val ptsArr = raw.listAt(4)
            val key = ElementKey(ELE_LINE, id)
            var stroke = page.elements[key] as? StrokeElement
            val hasCreateFields = raw.size > 5 && raw[5] != null

            if (stroke == null || hasCreateFields) {
                val width = if (raw.size > 5 && raw[5] != null) {
                    raw.floatAt(5, if (isEraser) 20f else 3f)
                } else {
                    if (isEraser) 20f else 3f
                }
                val argb = if (isEraser) {
                    page.bgColorArgb
                } else {
                    parseRgbList(raw.listAt(6)) ?: 0xFF1A1A1A.toInt()
                }
                val zIndex = if (!isEraser && raw.size > 8 && raw[8] != null) {
                    raw.intAt(8, nextZ())
                } else {
                    nextZ()
                }
                val strokeStyle = if (!isEraser && raw.size > 9 && raw[9] != null) {
                    raw.intAt(9, 0)
                } else {
                    0
                }
                val rotateDeg = if (!isEraser && raw.size > 11 && raw[11] != null) {
                    raw.floatAt(11, 0f)
                } else {
                    0f
                }
                stroke = StrokeElement(
                    id = id,
                    points = ArrayList(),
                    strokeWidth = width.coerceAtLeast(1f),
                    argb = argb,
                    strokeStyle = strokeStyle,
                    isEraser = isEraser,
                    rotateDeg = rotateDeg,
                    zIndex = zIndex
                )
                page.elements[key] = stroke
            }

            if (ptsArr != null && ptsArr.size >= 2) {
                var i = 0
                while (i + 1 < ptsArr.size) {
                    stroke.points.add(ptsArr.floatAt(i, 0f))
                    stroke.points.add(ptsArr.floatAt(i + 1, 0f))
                    i += 2
                }
                return true
            }
            return hasCreateFields
        }

        private fun applyText(page: PageState, raw: List<Any?>): Boolean {
            val id = raw.intAt(2, 0)
            val text = raw.stringAt(3)
            val key = ElementKey(ELE_TEXT, id)
            val fontPair = raw.listAt(4)
            val fontSize = fontPair?.floatAt(0, 0f) ?: 0f
            val existing = page.elements[key] as? TextElement
            if (existing != null && fontSize <= 0f) {
                existing.text = text
                return true
            }
            val rgb = parseRgbList(raw.listAt(5)) ?: existing?.argb ?: 0xFF1A1A1A.toInt()
            val pos = raw.listAt(6)
            val size = raw.listAt(7)
            val zIndex = if (raw.size > 9 && raw[9] != null) raw.intAt(9, nextZ()) else existing?.zIndex ?: nextZ()
            val rotate = if (raw.size > 10 && raw[10] != null) raw.floatAt(10, 0f) else existing?.rotateDeg ?: 0f
            val ele = TextElement(
                id = id,
                text = text,
                fontSize = if (fontSize > 0f) fontSize else existing?.fontSize ?: 24f,
                argb = rgb,
                x = pos?.floatAt(0, existing?.x ?: 0f) ?: existing?.x ?: 0f,
                y = pos?.floatAt(1, existing?.y ?: 0f) ?: existing?.y ?: 0f,
                width = size?.floatAt(0, existing?.width ?: 240f) ?: existing?.width ?: 240f,
                height = size?.floatAt(1, existing?.height ?: 40f) ?: existing?.height ?: 40f,
                rotateDeg = rotate,
                zIndex = zIndex
            )
            page.elements[key] = ele
            return true
        }

        private fun applyPointShape(page: PageState, shapeType: Int, raw: List<Any?>): Boolean {
            val id = raw.intAt(2, 0)
            val ptsArr = raw.listAt(3)
            val key = ElementKey(shapeType, id)
            val existing = page.elements[key] as? ShapeElement
            val points = ArrayList<Float>()
            if (ptsArr != null) {
                var i = 0
                while (i + 1 < ptsArr.size) {
                    points.add(ptsArr.floatAt(i, 0f))
                    points.add(ptsArr.floatAt(i + 1, 0f))
                    i += 2
                }
            }
            if (existing != null && (raw.size <= 4 || raw[4] == null)) {
                existing.points.clear()
                existing.points.addAll(points)
                return true
            }
            val width = if (raw.size > 4 && raw[4] != null) raw.floatAt(4, 3f) else existing?.strokeWidth ?: 3f
            val argb = parseRgbList(raw.listAt(5)) ?: existing?.argb ?: 0xFF1A1A1A.toInt()
            val zIndex = if (raw.size > 7 && raw[7] != null) raw.intAt(7, nextZ()) else existing?.zIndex ?: nextZ()
            val style = if (raw.size > 8 && raw[8] != null) raw.intAt(8, 0) else existing?.strokeStyle ?: 0
            val rotate = if (raw.size > 9 && raw[9] != null) raw.floatAt(9, 0f) else existing?.rotateDeg ?: 0f
            page.elements[key] = ShapeElement(
                id = id,
                shapeType = shapeType,
                points = points,
                strokeWidth = width.coerceAtLeast(1f),
                argb = argb,
                strokeStyle = style,
                rotateDeg = rotate,
                zIndex = zIndex
            )
            return true
        }

        private fun applyBoxShape(page: PageState, shapeType: Int, raw: List<Any?>): Boolean {
            val id = raw.intAt(2, 0)
            val pos = raw.listAt(3)
            val size = raw.listAt(4)
            val key = ElementKey(shapeType, id)
            val existing = page.elements[key] as? ShapeElement
            if (existing != null && (raw.size <= 5 || raw[5] == null)) {
                if (pos != null && pos.size >= 2) {
                    existing.x = pos.floatAt(0, existing.x)
                    existing.y = pos.floatAt(1, existing.y)
                }
                if (size != null && size.size >= 2) {
                    existing.width = size.floatAt(0, existing.width)
                    existing.height = size.floatAt(1, existing.height)
                }
                return true
            }
            val width = if (raw.size > 5 && raw[5] != null) raw.floatAt(5, 3f) else existing?.strokeWidth ?: 3f
            val argb = parseRgbList(raw.listAt(6)) ?: existing?.argb ?: 0xFF1A1A1A.toInt()
            val zIndex = if (raw.size > 8 && raw[8] != null) raw.intAt(8, nextZ()) else existing?.zIndex ?: nextZ()
            val style = if (raw.size > 9 && raw[9] != null) raw.intAt(9, 0) else existing?.strokeStyle ?: 0
            val rotate = if (raw.size > 10 && raw[10] != null) raw.floatAt(10, 0f) else existing?.rotateDeg ?: 0f
            page.elements[key] = ShapeElement(
                id = id,
                shapeType = shapeType,
                x = pos?.floatAt(0, existing?.x ?: 0f) ?: existing?.x ?: 0f,
                y = pos?.floatAt(1, existing?.y ?: 0f) ?: existing?.y ?: 0f,
                width = size?.floatAt(0, existing?.width ?: 0f) ?: existing?.width ?: 0f,
                height = size?.floatAt(1, existing?.height ?: 0f) ?: existing?.height ?: 0f,
                strokeWidth = width.coerceAtLeast(1f),
                argb = argb,
                strokeStyle = style,
                rotateDeg = rotate,
                zIndex = zIndex
            )
            return true
        }

        private fun applyEditElement(page: PageState, raw: List<Any?>): Boolean {
            val propType = raw.intAt(4, -1)
            val items = raw.listAt(5) ?: return false
            var changed = false
            for (item in items) {
                val entry = item as? List<*> ?: continue
                val id = entry.intAt(0, 0)
                val eleType = entry.intAt(1, 0)
                val key = ElementKey(eleType, id)
                val ele = page.elements[key] ?: continue
                when (propType) {
                    EDIT_POSITION -> {
                        if (ele is StrokeElement) {
                            val offset = entry.listAt(3)
                            if (offset != null && offset.size >= 2) {
                                ele.offsetX = offset.floatAt(0, 0f)
                                ele.offsetY = offset.floatAt(1, 0f)
                                changed = true
                            }
                        } else if (ele is ShapeElement && ele.shapeType in POINT_SHAPE_TYPES) {
                            replacePoints(ele.points, entry.listAt(2))
                            changed = true
                        } else {
                            if (updateElementPosSize(page, key, entry.listAt(2), null)) changed = true
                        }
                    }
                    EDIT_SIZE -> {
                        if (ele is ShapeElement && ele.shapeType in POINT_SHAPE_TYPES) {
                            replacePoints(ele.points, entry.listAt(2))
                            changed = true
                        } else {
                            if (updateElementPosSize(page, key, null, entry.listAt(2))) changed = true
                        }
                    }
                    EDIT_POSITION_SIZE -> {
                        if (ele is ShapeElement && ele.shapeType in POINT_SHAPE_TYPES) {
                            replacePoints(ele.points, entry.listAt(2))
                            changed = true
                        } else {
                            if (updateElementPosSize(page, key, entry.listAt(2), entry.listAt(3))) {
                                changed = true
                            }
                        }
                    }
                    EDIT_COLOR -> {
                        val color = parseRgbList(entry.listAt(2))
                        if (color != null) {
                            when (ele) {
                                is StrokeElement -> ele.argb = color
                                is ShapeElement -> ele.argb = color
                                is TextElement -> ele.argb = color
                                is ImageElement -> Unit
                            }
                            changed = true
                        }
                    }
                    EDIT_LINE_WIDTH -> {
                        val lw = entry.floatAt(2, 0f)
                        if (lw > 0f) {
                            when (ele) {
                                is StrokeElement -> ele.strokeWidth = lw
                                is ShapeElement -> ele.strokeWidth = lw
                                else -> Unit
                            }
                            changed = true
                        }
                    }
                    EDIT_LINE_STYLE -> {
                        val ls = entry.intAt(2, 0)
                        when (ele) {
                            is StrokeElement -> ele.strokeStyle = ls
                            is ShapeElement -> ele.strokeStyle = ls
                            else -> Unit
                        }
                        changed = true
                    }
                    EDIT_FONT_SIZE -> {
                        if (ele is TextElement) {
                            val fs = entry.floatAt(2, 0f)
                            if (fs > 0f) ele.fontSize = fs
                            updateElementPosSize(page, key, null, entry.listAt(3))
                            changed = true
                        }
                    }
                    EDIT_ROTATE -> {
                        ele.rotateDeg = entry.floatAt(2, 0f)
                        changed = true
                    }
                    EDIT_PROPERTIES -> {
                        val props = entry.getOrNull(2) as? Map<*, *> ?: continue
                        if (ele is ShapeElement && ele.shapeType in POINT_SHAPE_TYPES) {
                            (props["pos"] as? List<*>)?.let { replacePoints(ele.points, it) }
                        } else {
                            updateElementPosSize(
                                page,
                                key,
                                props["pos"] as? List<*>,
                                props["size"] as? List<*>
                            )
                        }
                        parseRgbList(props["rgb"] as? List<*>)?.let { c ->
                            when (ele) {
                                is StrokeElement -> ele.argb = c
                                is ShapeElement -> ele.argb = c
                                is TextElement -> ele.argb = c
                                is ImageElement -> Unit
                            }
                        }
                        if (props.containsKey("lw")) {
                            val lw = props.asDouble("lw", 0.0).toFloat()
                            if (lw > 0f) {
                                if (ele is StrokeElement) ele.strokeWidth = lw
                                if (ele is ShapeElement) ele.strokeWidth = lw
                            }
                        }
                        if (props.containsKey("ls")) {
                            val ls = props.asLong("ls", 0L).toInt()
                            if (ele is StrokeElement) ele.strokeStyle = ls
                            if (ele is ShapeElement) ele.strokeStyle = ls
                        }
                        if (props.containsKey("fontSize") && ele is TextElement) {
                            val fs = props.asDouble("fontSize", 0.0).toFloat()
                            if (fs > 0f) ele.fontSize = fs
                        }
                        if (props.containsKey("angle")) {
                            ele.rotateDeg = props.asDouble("angle", 0.0).toFloat()
                        }
                        changed = true
                    }
                }
            }
            return changed
        }

        private fun updateElementPosSize(
            page: PageState,
            key: ElementKey,
            pos: List<Any?>?,
            size: List<Any?>?
        ): Boolean {
            val ele = page.elements[key] ?: return false
            var changed = false
            when (ele) {
                is ImageElement -> {
                    if (pos != null && pos.size >= 2) {
                        ele.x = pos.floatAt(0, ele.x)
                        ele.y = pos.floatAt(1, ele.y)
                        changed = true
                    }
                    if (size != null && size.size >= 2) {
                        ele.width = size.floatAt(0, ele.width)
                        ele.height = size.floatAt(1, ele.height)
                        changed = true
                    }
                }
                is ShapeElement -> {
                    if (pos != null && pos.size >= 2) {
                        ele.x = pos.floatAt(0, ele.x)
                        ele.y = pos.floatAt(1, ele.y)
                        changed = true
                    }
                    if (size != null && size.size >= 2) {
                        ele.width = size.floatAt(0, ele.width)
                        ele.height = size.floatAt(1, ele.height)
                        changed = true
                    }
                }
                is TextElement -> {
                    if (pos != null && pos.size >= 2) {
                        ele.x = pos.floatAt(0, ele.x)
                        ele.y = pos.floatAt(1, ele.y)
                        changed = true
                    }
                    if (size != null && size.size >= 2) {
                        ele.width = size.floatAt(0, ele.width)
                        ele.height = size.floatAt(1, ele.height)
                        changed = true
                    }
                }
                is StrokeElement -> Unit
            }
            return changed
        }

        private fun replacePoints(target: MutableList<Float>, arr: List<Any?>?) {
            if (arr == null) return
            target.clear()
            var i = 0
            while (i + 1 < arr.size) {
                target.add(arr.floatAt(i, 0f))
                target.add(arr.floatAt(i + 1, 0f))
                i += 2
            }
        }

        private fun nextZ(): Int = zCounter++
    }

    private fun extractAudioPath(root: Map<*, *>): String? {
        val direct = root.asString("audioPath").trim()
        if (direct.isNotEmpty() && direct != "null") return direct
        val media = root["media"] as? List<*> ?: return null
        for (item in media) {
            val entry = item as? List<*> ?: continue
            if (entry.size >= 4) {
                val url = entry.stringAt(3).trim()
                if (url.isNotEmpty() && url != "null") return url
            }
        }
        return null
    }

    private fun parseDimension(raw: String): Pair<Float, Float>? {
        val parts = raw.trim().lowercase().split("x")
        if (parts.size != 2) return null
        val w = parts[0].toFloatOrNull() ?: return null
        val h = parts[1].toFloatOrNull() ?: return null
        if (w <= 64f || h <= 64f) return null
        return w to h
    }

    private fun isBuiltinPaper(addr: String): Boolean {
        val name = addr.substringAfterLast('/')
        return name.startsWith("paper_bg_") || name.startsWith("border_bg_")
    }

    internal fun parseRgbList(arr: List<Any?>?): Int? {
        if (arr == null || arr.size < 3) return null
        val r = arr.intAt(0, 0).coerceIn(0, 255)
        val g = arr.intAt(1, 0).coerceIn(0, 255)
        val b = arr.intAt(2, 0).coerceIn(0, 255)
        val a = if (arr.size >= 4 && arr[3] != null) {
            val rawA = arr.doubleAt(3, 1.0)
            val norm = if (rawA <= 1.0) (rawA * 255.0).roundToInt() else rawA.roundToInt()
            norm.coerceIn(0, 255)
        } else {
            255
        }
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    internal fun parseHexColor(hex: String): Int? {
        val clean = hex.trim().removePrefix("#")
        return when (clean.length) {
            6 -> clean.toLongOrNull(16)?.let { (0xFF000000L or it).toInt() }
            8 -> clean.toLongOrNull(16)?.toInt()
            else -> null
        }
    }

    private fun Map<*, *>.asString(key: String): String = (this[key] as? String).orEmpty()

    private fun Map<*, *>.asLong(key: String, default: Long): Long = when (val v = this[key]) {
        is Number -> v.toLong()
        is String -> v.toLongOrNull() ?: default
        else -> default
    }

    private fun Map<*, *>.asDouble(key: String, default: Double): Double = when (val v = this[key]) {
        is Number -> v.toDouble()
        is String -> v.toDoubleOrNull() ?: default
        else -> default
    }

    private fun List<*>.intAt(index: Int, default: Int): Int = when (val v = getOrNull(index)) {
        is Number -> v.toInt()
        is String -> v.toIntOrNull() ?: default
        else -> default
    }

    private fun List<*>.longAt(index: Int, default: Long): Long = when (val v = getOrNull(index)) {
        is Number -> v.toLong()
        is String -> v.toLongOrNull() ?: default
        else -> default
    }

    private fun List<*>.doubleAt(index: Int, default: Double): Double = when (val v = getOrNull(index)) {
        is Number -> v.toDouble()
        is String -> v.toDoubleOrNull() ?: default
        else -> default
    }

    private fun List<*>.floatAt(index: Int, default: Float): Float = doubleAt(index, default.toDouble()).toFloat()

    private fun List<*>.stringAt(index: Int): String = (getOrNull(index) as? String).orEmpty()

    private fun List<*>.listAt(index: Int): List<Any?>? = getOrNull(index) as? List<Any?>

    /**
     * 轻量纯 Kotlin JSON 解析器，无任何 Android 依赖，适用于 `info.plist` 完整解析与 JVM 单测。
     */
    private class SimpleJsonParser(private val src: String) {
        private var pos = 0
        private val len = src.length

        fun parseValue(): Any? {
            skipWs()
            if (pos >= len) throw IllegalArgumentException("JSON 内容为空")
            return when (src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> expectLiteral("true", true)
                'f' -> expectLiteral("false", false)
                'n' -> expectLiteral("null", null)
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("JSON 格式非法（位置 $pos）")
            }
        }

        private fun parseObject(): LinkedHashMap<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < len && src[pos] == '}') {
                pos++
                return map
            }
            while (pos < len) {
                skipWs()
                if (pos >= len || src[pos] != '"') throw IllegalArgumentException("JSON 对象键非法（位置 $pos）")
                val key = parseString()
                skipWs()
                if (pos >= len || src[pos] != ':') throw IllegalArgumentException("JSON 缺少冒号（位置 $pos）")
                pos++
                map[key] = parseValue()
                skipWs()
                when {
                    pos < len && src[pos] == ',' -> pos++
                    pos < len && src[pos] == '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("JSON 对象未闭合（位置 $pos）")
                }
            }
            throw IllegalArgumentException("JSON 对象意外结束")
        }

        private fun parseArray(): ArrayList<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWs()
            if (pos < len && src[pos] == ']') {
                pos++
                return list
            }
            while (pos < len) {
                list.add(parseValue())
                skipWs()
                when {
                    pos < len && src[pos] == ',' -> pos++
                    pos < len && src[pos] == ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("JSON 数组未闭合（位置 $pos）")
                }
            }
            throw IllegalArgumentException("JSON 数组意外结束")
        }

        private fun parseString(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < len) {
                val ch = src[pos++]
                if (ch == '"') return sb.toString()
                if (ch == '\\') {
                    if (pos >= len) throw IllegalArgumentException("JSON 字符串转义不完整")
                    when (val esc = src[pos++]) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 > len) throw IllegalArgumentException("JSON unicode 转义不完整")
                            val code = src.substring(pos, pos + 4).toInt(16)
                            sb.append(code.toChar())
                            pos += 4
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(ch)
                }
            }
            throw IllegalArgumentException("JSON 字符串未闭合")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (pos < len && src[pos] == '-') pos++
            while (pos < len && src[pos] in '0'..'9') pos++
            var isFloat = false
            if (pos < len && src[pos] == '.') {
                isFloat = true
                pos++
                while (pos < len && src[pos] in '0'..'9') pos++
            }
            if (pos < len && (src[pos] == 'e' || src[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < len && (src[pos] == '+' || src[pos] == '-')) pos++
                while (pos < len && src[pos] in '0'..'9') pos++
            }
            val token = src.substring(start, pos)
            return if (isFloat) {
                token.toDouble()
            } else {
                token.toLongOrNull() ?: token.toDouble()
            }
        }

        private fun <T> expectLiteral(literal: String, value: T): T {
            if (!src.startsWith(literal, pos)) {
                throw IllegalArgumentException("JSON 字面量非法（位置 $pos）")
            }
            pos += literal.length
            return value
        }

        private fun skipWs() {
            while (pos < len) {
                when (src[pos]) {
                    ' ', '\t', '\r', '\n' -> pos++
                    else -> return
                }
            }
        }
    }
}
