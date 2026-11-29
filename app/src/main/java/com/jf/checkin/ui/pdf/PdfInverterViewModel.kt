package com.jf.checkin.ui.pdf

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.IntentCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jf.checkin.logic.pdf.CompatQuality
import com.jf.checkin.logic.pdf.PdfBackgroundAnalyzer
import com.jf.checkin.logic.pdf.PdfDocumentMerger
import com.jf.checkin.logic.pdf.PdfInverterEngine
import com.jf.checkin.logic.pdf.PdfPageRangeParser
import com.jf.checkin.logic.pdf.PdfThumbnailRenderer
import com.jf.checkin.logic.pdf.Rgb255
import com.jf.checkin.logic.pdf.WhitenColor
import com.jf.checkin.logic.pdf.buildInvertedPdfFileName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val WORK_DIR = "pdf_inverter_work"
private const val EXPORT_DIR = "pdf_inverter_exports"

data class ReadyPdf(
    val file: File,
    val fileName: String,
    val size: Long,
    val invertedCount: Int,
    val reordered: Boolean,
    val compatMode: Boolean = false,
)

sealed interface PdfExportState {
    data object Idle : PdfExportState
    data class Exporting(val done: Int, val total: Int) : PdfExportState
    data class Ready(val pdf: ReadyPdf) : PdfExportState
}

data class PdfInverterUiState(
    val documentSessionId: Int = 0,
    val isLoadingDocument: Boolean = false,
    val fileName: String = "",
    val fileSize: Long = 0L,
    val totalPages: Int = 0,
    val pageOrder: List<Int> = emptyList(),
    val selectedPages: Set<Int> = emptySet(),
    val isAnalyzing: Boolean = false,
    val analyzeScanned: Int = 0,
    val manualWhiten: Float = 0f,
    val autoWhitenColor: WhitenColor? = null,
    val detectedBgHex: String? = null,
    val compatMode: Boolean = false,
    val compatQuality: CompatQuality = CompatQuality.HD,
    val reorderMode: Boolean = false,
    val rangeInput: String = "",
    val rangeError: String? = null,
    val exportState: PdfExportState = PdfExportState.Idle,
    val message: String? = null,
) {
    val hasDocument: Boolean
        get() = totalPages > 0

    val activeWhitenColor: WhitenColor?
        get() = autoWhitenColor ?: WhitenColor.uniform(manualWhiten)

    val isOrderModified: Boolean
        get() = pageOrder.indices.any { pageOrder[it] != it }
}

class PdfInverterViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val cacheRoot = application.cacheDir

    private val _state = MutableStateFlow(PdfInverterUiState())
    val state: StateFlow<PdfInverterUiState> = _state.asStateFlow()

    private var renderer: PdfThumbnailRenderer? = null
    private var sourceFile: File? = null
    private var sessionCounter = 0

    private var detectedDarkPages: List<Int>? = null
    private var detectedBgColor: Rgb255? = null
    private var userTouchedSelection = false
    private var userTouchedWhiten = false

    private var loadJob: Job? = null
    private var analyzeJob: Job? = null
    private var exportJob: Job? = null

    init {
        clearDirectory(WORK_DIR)
        clearDirectory(EXPORT_DIR)
    }

    fun handleIncomingIntent(intent: Intent?) {
        val uris = extractIncomingUris(intent)
        if (uris.isEmpty()) return
        openFiles(uris)
    }

    fun openFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        loadJob?.cancel()
        analyzeJob?.cancel()
        exportJob?.cancel()

        val nextSession = ++sessionCounter
        val prevCompatMode = _state.value.compatMode
        val prevCompatQuality = _state.value.compatQuality

        loadJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isLoadingDocument = true,
                    exportState = PdfExportState.Idle,
                    message = null,
                )
            }

            try {
                val merged = withContext(Dispatchers.IO) {
                    val workDir = File(cacheRoot, WORK_DIR).apply { mkdirs() }
                    workDir.listFiles()?.forEach { it.delete() }
                    val target = File(workDir, "source_$nextSession.pdf")
                    PdfDocumentMerger.buildWorkingPdf(
                        context = appContext,
                        uris = uris,
                        outputFile = target,
                    )
                }

                val newRenderer = withContext(Dispatchers.IO) {
                    PdfThumbnailRenderer.open(merged.file)
                }

                if (!isActive) {
                    newRenderer.close()
                    return@launch
                }

                val pageCount = newRenderer.pageCount
                if (pageCount <= 0) {
                    newRenderer.close()
                    throw IllegalStateException("该文件不包含任何有效页面")
                }

                renderer?.close()
                renderer = newRenderer
                sourceFile = merged.file
                detectedDarkPages = null
                detectedBgColor = null
                userTouchedSelection = false
                userTouchedWhiten = false
                clearDirectory(EXPORT_DIR)

                val initialOrder = List(pageCount) { it }
                val initialSelected = initialOrder.toSet()

                _state.value = PdfInverterUiState(
                    documentSessionId = nextSession,
                    isLoadingDocument = false,
                    fileName = merged.displayName,
                    fileSize = merged.size,
                    totalPages = pageCount,
                    pageOrder = initialOrder,
                    selectedPages = initialSelected,
                    compatMode = prevCompatMode,
                    compatQuality = prevCompatQuality,
                )

                startAutoAnalyze(nextSession, force = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                val errText = if (error is IllegalArgumentException && !error.message.isNullOrBlank()) {
                    error.message!!
                } else {
                    "无法解析所选文件，请确认 PDF 未损坏/未加密或图片格式有效"
                }
                _state.update {
                    it.copy(
                        isLoadingDocument = false,
                        message = errText,
                    )
                }
            }
        }
    }

    suspend fun loadThumbnail(pageIndex: Int): Bitmap? {
        return renderer?.getThumbnail(pageIndex, maxWidth = 360)
    }

    fun togglePageSelection(origIndex: Int) {
        userTouchedSelection = true
        _state.update { current ->
            val next = current.selectedPages.toMutableSet()
            if (!next.add(origIndex)) {
                next.remove(origIndex)
            }
            current.copy(
                selectedPages = next,
                exportState = resetReadyState(current.exportState),
            )
        }
    }

    fun selectAll() {
        val total = _state.value.totalPages
        if (total <= 0) return
        userTouchedSelection = true
        _state.update { current ->
            current.copy(
                selectedPages = (0 until total).toSet(),
                exportState = resetReadyState(current.exportState),
            )
        }
    }

    fun selectNone() {
        userTouchedSelection = true
        _state.update { current ->
            current.copy(
                selectedPages = emptySet(),
                exportState = resetReadyState(current.exportState),
            )
        }
    }

    fun invertSelection() {
        val total = _state.value.totalPages
        if (total <= 0) return
        userTouchedSelection = true
        _state.update { current ->
            val next = (0 until total).filterTo(linkedSetOf()) { it !in current.selectedPages }
            current.copy(
                selectedPages = next,
                exportState = resetReadyState(current.exportState),
            )
        }
    }

    fun selectOddPages() {
        userTouchedSelection = true
        _state.update { current ->
            // 按当前展示顺序的第 1、3、5... 页选择（pos 0, 2, 4...）
            val next = current.pageOrder.filterIndexedTo(linkedSetOf()) { pos, _ -> pos % 2 == 0 }
            current.copy(
                selectedPages = next,
                exportState = resetReadyState(current.exportState),
            )
        }
    }

    fun selectEvenPages() {
        userTouchedSelection = true
        _state.update { current ->
            val next = current.pageOrder.filterIndexedTo(linkedSetOf()) { pos, _ -> pos % 2 == 1 }
            current.copy(
                selectedPages = next,
                exportState = resetReadyState(current.exportState),
            )
        }
    }

    fun smartSelect() {
        val snapshot = _state.value
        if (!snapshot.hasDocument) return
        userTouchedSelection = false
        userTouchedWhiten = false
        startAutoAnalyze(snapshot.documentSessionId, force = true)
    }

    fun setRangeInput(value: String) {
        _state.update { it.copy(rangeInput = value, rangeError = null) }
    }

    fun applyPageRange() {
        val snapshot = _state.value
        if (!snapshot.hasDocument) return
        val parsed = PdfPageRangeParser.parse(snapshot.rangeInput, snapshot.totalPages)
        if (parsed.error != null) {
            _state.update { it.copy(rangeError = parsed.error) }
            return
        }
        userTouchedSelection = true
        // 范围输入对应当前展示页码（1-based），映射回原页码
        val mapped = parsed.pages.mapNotNullTo(linkedSetOf()) { displayPos ->
            snapshot.pageOrder.getOrNull(displayPos)
        }
        _state.update { current ->
            current.copy(
                selectedPages = mapped,
                rangeError = null,
                exportState = resetReadyState(current.exportState),
                message = "已按页码范围选中 ${mapped.size} 页",
            )
        }
    }

    fun setReorderMode(enabled: Boolean) {
        _state.update { it.copy(reorderMode = enabled) }
    }

    fun movePage(fromPos: Int, toPos: Int) {
        _state.update { current ->
            val size = current.pageOrder.size
            if (fromPos !in 0 until size || toPos !in 0 until size || fromPos == toPos) {
                return@update current
            }
            val nextOrder = current.pageOrder.toMutableList()
            val item = nextOrder.removeAt(fromPos)
            nextOrder.add(toPos, item)
            current.copy(
                pageOrder = nextOrder,
                exportState = resetReadyState(current.exportState),
            )
        }
    }

    fun resetPageOrder() {
        _state.update { current ->
            if (!current.isOrderModified) return@update current
            current.copy(
                pageOrder = List(current.totalPages) { it },
                exportState = resetReadyState(current.exportState),
                message = "已恢复原始页面顺序",
            )
        }
    }

    fun setManualWhiten(strength: Float) {
        userTouchedWhiten = true
        val clamped = strength.coerceIn(0f, 0.45f)
        _state.update { current ->
            current.copy(
                manualWhiten = clamped,
                autoWhitenColor = null,
                detectedBgHex = null,
                exportState = resetReadyState(current.exportState),
            )
        }
    }

    fun resetWhiten() {
        userTouchedWhiten = true
        _state.update { current ->
            current.copy(
                manualWhiten = 0f,
                autoWhitenColor = null,
                detectedBgHex = null,
                exportState = resetReadyState(current.exportState),
                message = "已重置去灰底参数",
            )
        }
    }

    fun autoDetectBackground() {
        val currentRenderer = renderer ?: return
        val snapshot = _state.value
        if (!snapshot.hasDocument) return

        val targetOrigIndex = snapshot.selectedPages.minOrNull()
            ?: snapshot.pageOrder.firstOrNull()
            ?: 0

        viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) {
                    val bmp = currentRenderer.samplePage(targetOrigIndex, maxWidth = 240)
                        ?: return@withContext null
                    PdfBackgroundAnalyzer.analyzeBitmap(bmp)
                }
                val dominant = info?.dominantRgb
                if (dominant == null) {
                    _state.update {
                        it.copy(message = "未检测到明显深色背景，可手动拖动滑块微调")
                    }
                    return@launch
                }

                userTouchedWhiten = true
                val whitenColor = PdfBackgroundAnalyzer.computeWhitenColor(dominant)
                if (whitenColor == null) {
                    _state.update {
                        it.copy(
                            manualWhiten = 0f,
                            autoWhitenColor = null,
                            detectedBgHex = null,
                            exportState = resetReadyState(it.exportState),
                            message = "当前背景已接近纯黑，无需额外去灰底",
                        )
                    }
                    return@launch
                }

                val rawHex = dominant.toHex()
                _state.update {
                    it.copy(
                        manualWhiten = 0f,
                        autoWhitenColor = whitenColor,
                        detectedBgHex = whitenColor.toHex(),
                        exportState = resetReadyState(it.exportState),
                        message = "已识别背景色 $rawHex，已自动漂白为纯白底",
                    )
                }
            } catch (_: Throwable) {
                _state.update { it.copy(message = "自动识别背景失败，请手动拖动滑块调节") }
            }
        }
    }

    fun setCompatMode(enabled: Boolean) {
        _state.update { current ->
            if (current.compatMode == enabled) {
                current
            } else {
                current.copy(
                    compatMode = enabled,
                    exportState = resetReadyState(current.exportState),
                )
            }
        }
    }

    fun setCompatQuality(quality: CompatQuality) {
        _state.update { current ->
            if (current.compatQuality == quality) {
                current
            } else {
                current.copy(
                    compatQuality = quality,
                    exportState = resetReadyState(current.exportState),
                )
            }
        }
    }

    fun exportPdf() {
        val input = sourceFile ?: return
        val snapshot = _state.value
        if (!snapshot.hasDocument || snapshot.exportState is PdfExportState.Exporting) return

        val reordered = snapshot.isOrderModified
        if (snapshot.selectedPages.isEmpty() && !reordered && !snapshot.compatMode) {
            _state.update { it.copy(message = "请至少选择 1 页进行反色或调整页面顺序") }
            return
        }

        exportJob?.cancel()
        exportJob = viewModelScope.launch {
            val totalWork = if (snapshot.compatMode) {
                snapshot.totalPages.coerceAtLeast(1)
            } else {
                snapshot.selectedPages.size.coerceAtLeast(1)
            }
            _state.update {
                it.copy(
                    exportState = PdfExportState.Exporting(done = 0, total = totalWork),
                    message = null,
                )
            }

            val outputName = buildInvertedPdfFileName(snapshot.fileName)
            val exportDir = File(cacheRoot, EXPORT_DIR).apply { mkdirs() }
            exportDir.listFiles()?.forEach { it.delete() }
            val outputFile = File(exportDir, outputName)

            try {
                withContext(Dispatchers.IO) {
                    val progressHandler: (Int, Int) -> Unit = { done, total ->
                        _state.update { current ->
                            if (current.exportState is PdfExportState.Exporting) {
                                current.copy(exportState = PdfExportState.Exporting(done, total))
                            } else {
                                current
                            }
                        }
                    }

                    if (snapshot.compatMode) {
                        PdfInverterEngine.exportFlattened(
                            inputFile = input,
                            outputFile = outputFile,
                            options = PdfInverterEngine.FlattenOptions(
                                selectedPages = snapshot.selectedPages,
                                whitenColor = snapshot.activeWhitenColor,
                                pageOrder = if (reordered) snapshot.pageOrder else null,
                                dpi = snapshot.compatQuality.dpi,
                            ),
                            onProgress = progressHandler,
                        )
                    } else {
                        PdfInverterEngine.invert(
                            inputFile = input,
                            outputFile = outputFile,
                            options = PdfInverterEngine.Options(
                                selectedPages = snapshot.selectedPages,
                                whitenColor = snapshot.activeWhitenColor,
                                pageOrder = if (reordered) snapshot.pageOrder else null,
                            ),
                            onProgress = progressHandler,
                        )
                    }
                }

                if (!isActive) {
                    outputFile.delete()
                    return@launch
                }

                val ready = ReadyPdf(
                    file = outputFile,
                    fileName = outputName,
                    size = outputFile.length(),
                    invertedCount = snapshot.selectedPages.size,
                    reordered = reordered,
                    compatMode = snapshot.compatMode,
                )
                val summaryMsg = when {
                    ready.compatMode ->
                        "已导出兼容模式 PDF（${snapshot.compatQuality.label} ${snapshot.compatQuality.dpi} DPI）"
                    ready.invertedCount > 0 && ready.reordered ->
                        "已导出：反色 ${ready.invertedCount} 页并更新页面顺序"
                    ready.reordered ->
                        "已导出：页面顺序已更新"
                    else ->
                        "已导出 ${ready.invertedCount} 页无损反色 PDF"
                }

                _state.update {
                    it.copy(
                        exportState = PdfExportState.Ready(ready),
                        message = summaryMsg,
                    )
                }
            } catch (cancelled: CancellationException) {
                outputFile.delete()
                throw cancelled
            } catch (_: Throwable) {
                outputFile.delete()
                _state.update {
                    it.copy(
                        exportState = PdfExportState.Idle,
                        message = "导出失败，请检查文件是否受保护或重试",
                    )
                }
            }
        }
    }

    fun showMessage(text: String) {
        _state.update { it.copy(message = text) }
    }

    fun dismissMessage() {
        _state.update { it.copy(message = null) }
    }

    private fun startAutoAnalyze(sessionId: Int, force: Boolean) {
        val currentRenderer = renderer ?: return
        if (force && detectedDarkPages != null) {
            applySmartAnalysisResult(force = true)
            return
        }

        analyzeJob?.cancel()
        analyzeJob = viewModelScope.launch {
            val total = currentRenderer.pageCount
            _state.update { it.copy(isAnalyzing = true, analyzeScanned = 0) }

            val darkPages = mutableListOf<Int>()
            val bgSamples = mutableListOf<Rgb255>()

            try {
                for (i in 0 until total) {
                    if (!isActive || sessionId != _state.value.documentSessionId) return@launch
                    val info = withContext(Dispatchers.IO) {
                        val bmp = currentRenderer.samplePage(i, maxWidth = 80) ?: return@withContext null
                        PdfBackgroundAnalyzer.analyzeBitmap(bmp)
                    }
                    if (info != null && info.isDark) {
                        darkPages.add(i)
                        info.dominantRgb?.let { bgSamples.add(it) }
                    }
                    if ((i + 1) % 4 == 0 || i + 1 == total) {
                        _state.update { it.copy(analyzeScanned = i + 1) }
                    }
                }

                if (!isActive || sessionId != _state.value.documentSessionId) return@launch

                detectedDarkPages = darkPages.sorted()
                detectedBgColor = PdfBackgroundAnalyzer.medianRgb(bgSamples)
                applySmartAnalysisResult(force = force)
            } finally {
                if (sessionId == _state.value.documentSessionId) {
                    _state.update { it.copy(isAnalyzing = false) }
                }
            }
        }
    }

    private fun applySmartAnalysisResult(force: Boolean) {
        val darkPages = detectedDarkPages ?: emptyList()
        val shouldApplySelection = force || !userTouchedSelection
        val shouldApplyWhiten = force || !userTouchedWhiten

        if (darkPages.isNotEmpty()) {
            val whitenColor = if (shouldApplyWhiten) {
                PdfBackgroundAnalyzer.computeWhitenColor(detectedBgColor)
            } else {
                null
            }

            _state.update { current ->
                val nextSelected = if (shouldApplySelection) darkPages.toSet() else current.selectedPages
                val nextManual = if (shouldApplyWhiten) 0f else current.manualWhiten
                val nextAuto = if (shouldApplyWhiten) whitenColor else current.autoWhitenColor
                val nextHex = if (shouldApplyWhiten) whitenColor?.toHex() else current.detectedBgHex
                val msg = if (shouldApplySelection) {
                    if (whitenColor != null) {
                        val rawHex = detectedBgColor?.toHex().orEmpty()
                        "已自动选中 ${darkPages.size} / ${current.totalPages} 个暗底页面，并自动去灰底（$rawHex）"
                    } else {
                        "已自动选中 ${darkPages.size} / ${current.totalPages} 个暗底页面"
                    }
                } else {
                    current.message
                }

                current.copy(
                    selectedPages = nextSelected,
                    manualWhiten = nextManual,
                    autoWhitenColor = nextAuto,
                    detectedBgHex = nextHex,
                    exportState = resetReadyState(current.exportState),
                    message = msg,
                )
            }
        } else if (shouldApplySelection) {
            _state.update { current ->
                current.copy(
                    selectedPages = (0 until current.totalPages).toSet(),
                    exportState = resetReadyState(current.exportState),
                    message = "未检测到暗底页面，已默认全选",
                )
            }
        }
    }

    private fun resetReadyState(current: PdfExportState): PdfExportState {
        return if (current is PdfExportState.Ready) PdfExportState.Idle else current
    }

    private fun extractIncomingUris(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        val result = linkedSetOf<Uri>()
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                intent.data?.let { result.add(it) }
            }
            Intent.ACTION_SEND -> {
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?.let { result.add(it) }
                val clip = intent.clipData
                if (clip != null) {
                    for (i in 0 until clip.itemCount) {
                        clip.getItemAt(i)?.uri?.let { result.add(it) }
                    }
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?.forEach { if (it != null) result.add(it) }
                val clip = intent.clipData
                if (clip != null) {
                    for (i in 0 until clip.itemCount) {
                        clip.getItemAt(i)?.uri?.let { result.add(it) }
                    }
                }
            }
        }
        return result.toList()
    }

    private fun clearDirectory(dirName: String) {
        File(cacheRoot, dirName).listFiles()?.forEach { it.delete() }
    }

    override fun onCleared() {
        super.onCleared()
        loadJob?.cancel()
        analyzeJob?.cancel()
        exportJob?.cancel()
        renderer?.close()
        renderer = null
        clearDirectory(WORK_DIR)
        clearDirectory(EXPORT_DIR)
    }
}
