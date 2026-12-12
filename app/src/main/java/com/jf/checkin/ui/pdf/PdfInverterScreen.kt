package com.jf.checkin.ui.pdf

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.InvertColors
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import com.jf.checkin.logic.pdf.CompatQuality
import com.jf.checkin.logic.pdf.WhitenColor
import com.jf.checkin.logic.pdf.buildInvertPreviewColorFilter
import com.jf.checkin.logic.pdf.savePdfToDownloads
import com.jf.checkin.ui.theme.BadgeBackground
import com.jf.checkin.ui.theme.Hairline
import com.jf.checkin.ui.theme.InkOnDark
import com.jf.checkin.ui.theme.InkPrimary
import com.jf.checkin.ui.theme.InkSecondary
import com.jf.checkin.ui.theme.InkTertiary
import com.jf.checkin.ui.theme.PaperBackground
import com.jf.checkin.ui.theme.PaperSunken
import com.jf.checkin.ui.theme.PaperSurface
import com.jf.checkin.ui.theme.Radii
import com.jf.checkin.ui.theme.RedPen
import com.jf.checkin.ui.theme.Sizes
import com.jf.checkin.ui.theme.Spacing
import com.jf.checkin.util.ShareUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val PICKER_MIME_TYPES = arrayOf("application/pdf", "image/*")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfInverterScreen(
    state: PdfInverterUiState,
    onPickFiles: (List<Uri>) -> Unit,
    onLoadThumbnail: suspend (Int) -> Bitmap?,
    onTogglePage: (Int) -> Unit,
    onSmartSelect: () -> Unit,
    onSelectAll: () -> Unit,
    onSelectNone: () -> Unit,
    onInvertSelection: () -> Unit,
    onToggleReorderMode: (Boolean) -> Unit,
    onMovePage: (Int, Int) -> Unit,
    onResetOrder: () -> Unit,
    onManualWhitenChange: (Float) -> Unit,
    onAutoDetectBg: () -> Unit,
    onResetWhiten: () -> Unit,
    onCompatModeChange: (Boolean) -> Unit,
    onCompatQualityChange: (CompatQuality) -> Unit,
    onExport: () -> Unit,
    onShowMessage: (String) -> Unit,
    onMessageShown: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val gridState = rememberLazyGridState()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val dragState = rememberPdfGridDragState(
        gridState = gridState,
        onMovePage = onMovePage,
        haptic = haptic,
    )
    val latestPageOrder by rememberUpdatedState(state.pageOrder)
    var controlsExpanded by remember { mutableStateOf(true) }
    var pendingSavePdf by remember { mutableStateOf<ReadyPdf?>(null) }

    LaunchedEffect(state.documentSessionId) {
        dragState.onDragEndOrCancel()
    }

    LaunchedEffect(dragState.draggingKey) {
        if (dragState.draggingKey == null) return@LaunchedEffect
        val edgeThresholdPx = with(density) { 64.dp.toPx() }
        val maxSpeedPx = with(density) { 16.dp.toPx() }
        while (isActive && dragState.isDragging) {
            val viewportHeight = gridState.layoutInfo.viewportSize.height
            val delta = computeEdgeAutoScrollDelta(
                pointerY = dragState.pointerInViewport.y,
                viewportHeight = viewportHeight,
                edgeThresholdPx = edgeThresholdPx,
                maxSpeedPx = maxSpeedPx,
            )
            if (delta != 0f) {
                val scrolled = gridState.scrollBy(delta)
                if (scrolled != 0f) {
                    dragState.checkAndSwapIfNeeded()
                }
            }
            delay(16L)
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            onPickFiles(uris)
        }
    }

    val performSaveToDownloads: (ReadyPdf) -> Unit = { ready ->
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                savePdfToDownloads(context, ready.file, ready.fileName)
            }
            result.onSuccess { path ->
                onShowMessage("已保存到下载目录：$path")
            }.onFailure { err ->
                onShowMessage("保存失败：${err.message ?: "请重试"}")
            }
        }
    }

    val storagePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val target = pendingSavePdf
        pendingSavePdf = null
        if (granted && target != null) {
            performSaveToDownloads(target)
        } else if (!granted) {
            onShowMessage("未授予存储权限，无法保存到下载目录")
        }
    }

    val requestSaveToDownloads: (ReadyPdf) -> Unit = { ready ->
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingSavePdf = ready
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            performSaveToDownloads(ready)
        }
    }

    LaunchedEffect(state.message) {
        val msg = state.message
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            onMessageShown()
        }
    }

    val invertColorFilter = remember(state.activeWhitenColor) {
        buildInvertPreviewColorFilter(state.activeWhitenColor)
    }

    Scaffold(
        containerColor = PaperBackground,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "PDF 无损反色",
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            tint = InkPrimary,
                        )
                    }
                },
                actions = {
                    if (state.hasDocument) {
                        TextButton(
                            onClick = { filePicker.launch(PICKER_MIME_TYPES) },
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = null,
                                tint = InkSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(Spacing.Xs))
                            Text(
                                text = "更换文件",
                                style = MaterialTheme.typography.labelLarge,
                                color = InkPrimary,
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = PaperSurface),
            )
        },
        bottomBar = {
            if (state.hasDocument) {
                PdfExportBottomBar(
                    state = state,
                    onExport = onExport,
                    onSaveToDownloads = requestSaveToDownloads,
                    onShare = { ready ->
                        runCatching {
                            ShareUtil.sharePdf(
                                context = context,
                                pdfFile = ready.file,
                                title = ready.fileName,
                                chooserTitle = "分享反色 PDF",
                            )
                        }.onFailure {
                            Toast.makeText(context, "分享失败", Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when {
                state.isLoadingDocument -> {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CircularProgressIndicator(
                            color = InkPrimary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(32.dp),
                        )
                        Spacer(Modifier.height(Spacing.Md))
                        Text(
                            text = "正在解析并合并文件",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkSecondary,
                        )
                    }
                }

                !state.hasDocument -> {
                    PdfEmptyPickerView(
                        onPickClick = { filePicker.launch(PICKER_MIME_TYPES) },
                    )
                }

                else -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // 文档摘要与折叠开关
                        PdfHeaderStrip(
                            state = state,
                            controlsExpanded = controlsExpanded,
                            onToggleExpand = { controlsExpanded = !controlsExpanded },
                        )

                        if (controlsExpanded) {
                            PdfControlsPanel(
                                state = state,
                                onSmartSelect = onSmartSelect,
                                onSelectAll = onSelectAll,
                                onSelectNone = onSelectNone,
                                onInvertSelection = onInvertSelection,
                                onToggleReorderMode = onToggleReorderMode,
                                onResetOrder = onResetOrder,
                                onManualWhitenChange = onManualWhitenChange,
                                onAutoDetectBg = onAutoDetectBg,
                                onResetWhiten = onResetWhiten,
                                onCompatModeChange = onCompatModeChange,
                                onCompatQualityChange = onCompatQualityChange,
                            )
                        }

                        if (state.reorderMode) {
                            HorizontalDivider(color = Hairline)
                            ReorderHintStrip(
                                isOrderModified = state.isOrderModified,
                                onResetOrder = onResetOrder,
                                onDone = { onToggleReorderMode(false) },
                            )
                        }

                        HorizontalDivider(color = Hairline)

                        // 页面缩略图网格（支持长按任意卡片拖拽排序，接近上下边缘自动滚动）
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Adaptive(minSize = 152.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(horizontal = Spacing.Md)
                                .pointerInput(state.documentSessionId) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { startOffset ->
                                            dragState.onDragStart(startOffset, latestPageOrder)
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            dragState.onDragBy(dragAmount)
                                        },
                                        onDragEnd = { dragState.onDragEndOrCancel() },
                                        onDragCancel = { dragState.onDragEndOrCancel() },
                                    )
                                },
                            contentPadding = PaddingValues(vertical = Spacing.Md),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
                            verticalArrangement = Arrangement.spacedBy(Spacing.Sm),
                        ) {
                            itemsIndexed(
                                items = state.pageOrder,
                                key = { _, origIndex -> "${state.documentSessionId}_$origIndex" },
                            ) { displayPos, origIndex ->
                                val itemKey = "${state.documentSessionId}_$origIndex"
                                val isDragging = dragState.draggingKey == itemKey
                                val itemModifier = if (isDragging) {
                                    Modifier
                                        .zIndex(1f)
                                        .graphicsLayer {
                                            val translation = dragState.translationFor(itemKey)
                                            translationX = translation.x
                                            translationY = translation.y
                                            scaleX = 1.04f
                                            scaleY = 1.04f
                                            shadowElevation = 10.dp.toPx()
                                            shape = RoundedCornerShape(Radii.Card)
                                        }
                                } else {
                                    Modifier.animateItem()
                                }
                                PdfPageCard(
                                    modifier = itemModifier,
                                    sessionId = state.documentSessionId,
                                    displayPos = displayPos,
                                    origIndex = origIndex,
                                    totalPages = state.totalPages,
                                    isSelected = origIndex in state.selectedPages,
                                    reorderMode = state.reorderMode,
                                    isDragging = isDragging,
                                    invertColorFilter = invertColorFilter,
                                    onLoadThumbnail = onLoadThumbnail,
                                    onToggleSelect = { onTogglePage(origIndex) },
                                    onMoveLeft = { onMovePage(displayPos, displayPos - 1) },
                                    onMoveRight = { onMovePage(displayPos, displayPos + 1) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfEmptyPickerView(
    onPickClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(Spacing.Xl),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = PaperSurface),
            border = BorderStroke(1.dp, Hairline),
            shape = RoundedCornerShape(Radii.Card),
            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.Xl, vertical = Spacing.Xxxl),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Default.PictureAsPdf,
                    contentDescription = null,
                    tint = InkTertiary,
                    modifier = Modifier.size(32.dp),
                )
                Spacer(Modifier.height(Spacing.Lg))
                Text(
                    text = "选择 PDF 或图片文件",
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary,
                )
                Spacer(Modifier.height(Spacing.Sm))
                Text(
                    text = "支持单个或多个 PDF、图片混合导入，默认无损矢量反色",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(Spacing.Xl))
                Button(
                    onClick = onPickClick,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = InkPrimary,
                        contentColor = InkOnDark,
                    ),
                    shape = RoundedCornerShape(Radii.Control),
                    modifier = Modifier.height(Sizes.ControlHeight),
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(Spacing.Sm))
                    Text("选择 PDF / 图片", style = MaterialTheme.typography.labelLarge)
                }
                Spacer(Modifier.height(Spacing.Md))
                Text(
                    text = "也支持从微信、QQ 或相册直接分享到本页",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkTertiary,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun PdfHeaderStrip(
    state: PdfInverterUiState,
    controlsExpanded: Boolean,
    onToggleExpand: () -> Unit,
) {
    val context = LocalContext.current
    val sizeText = remember(state.fileSize) {
        Formatter.formatShortFileSize(context, state.fileSize)
    }

    Surface(
        color = PaperSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.Lg, vertical = Spacing.Sm),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = state.fileName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = InkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(Spacing.Xs))
                    val summary = when {
                        state.isAnalyzing ->
                            "正在识别暗底页面 ${state.analyzeScanned} / ${state.totalPages}"
                        state.totalPages > 1 ->
                            "已选 ${state.selectedPages.size} / ${state.totalPages} 页 · $sizeText · 长按可拖排"
                        else ->
                            "已选 ${state.selectedPages.size} / ${state.totalPages} 页反色 · $sizeText"
                    }
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = if (state.isAnalyzing) InkPrimary else InkSecondary,
                    )
                }

                TextButton(
                    onClick = onToggleExpand,
                    contentPadding = PaddingValues(horizontal = Spacing.Sm, vertical = 0.dp),
                ) {
                    Text(
                        text = if (controlsExpanded) "收起工具" else "展开工具",
                        style = MaterialTheme.typography.labelMedium,
                        color = InkSecondary,
                    )
                    Icon(
                        imageVector = if (controlsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = InkSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (state.isAnalyzing && state.totalPages > 0) {
                Spacer(Modifier.height(Spacing.Sm))
                LinearProgressIndicator(
                    progress = { (state.analyzeScanned.toFloat() / state.totalPages).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = InkPrimary,
                    trackColor = Hairline,
                )
            }
        }
    }
}

@Composable
private fun PdfControlsPanel(
    state: PdfInverterUiState,
    onSmartSelect: () -> Unit,
    onSelectAll: () -> Unit,
    onSelectNone: () -> Unit,
    onInvertSelection: () -> Unit,
    onToggleReorderMode: (Boolean) -> Unit,
    onResetOrder: () -> Unit,
    onManualWhitenChange: (Float) -> Unit,
    onAutoDetectBg: () -> Unit,
    onResetWhiten: () -> Unit,
    onCompatModeChange: (Boolean) -> Unit,
    onCompatQualityChange: (CompatQuality) -> Unit,
) {
    val activeWhiten = state.activeWhitenColor
    val whitenPct = ((activeWhiten?.maxChannel ?: 0f) * 100f).roundToInt()

    Surface(
        color = PaperSurface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.Lg, vertical = Spacing.Sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.Sm),
        ) {
            // 快捷选页与排序模式
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.Xs),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item {
                    QuickActionChip(
                        label = "智能选页",
                        enabled = !state.isAnalyzing,
                        onClick = onSmartSelect,
                    )
                }
                item { QuickActionChip(label = "全选", onClick = onSelectAll) }
                item { QuickActionChip(label = "全不选", onClick = onSelectNone) }
                item { QuickActionChip(label = "反选", onClick = onInvertSelection) }
                item {
                    FilterChip(
                        selected = state.reorderMode,
                        onClick = { onToggleReorderMode(!state.reorderMode) },
                        label = { Text("排序模式", style = MaterialTheme.typography.labelMedium) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.SwapHoriz,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        shape = RoundedCornerShape(Radii.Control),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = InkPrimary,
                            selectedLabelColor = InkOnDark,
                            selectedLeadingIconColor = InkOnDark,
                        ),
                    )
                }
                if (state.isOrderModified) {
                    item {
                        QuickActionChip(
                            label = "重置排序",
                            onClick = onResetOrder,
                        )
                    }
                }
            }

            // 增强模块：去灰底（黑板漂白）
            Surface(
                color = PaperSunken,
                shape = RoundedCornerShape(Radii.Control),
                border = BorderStroke(1.dp, Hairline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.Md, vertical = Spacing.Xs),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "去灰底",
                            style = MaterialTheme.typography.labelMedium,
                            color = InkPrimary,
                        )
                        Spacer(Modifier.width(Spacing.Sm))
                        Text(
                            text = "$whitenPct%",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                fontFeatureSettings = "tnum",
                            ),
                            color = InkSecondary,
                        )
                        if (state.detectedBgHex != null && state.autoWhitenColor != null) {
                            Spacer(Modifier.width(Spacing.Sm))
                            WhitenSwatchBadge(
                                color = state.autoWhitenColor,
                                hex = state.detectedBgHex,
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(Radii.Chip))
                                .clickable(onClick = onAutoDetectBg)
                                .padding(horizontal = Spacing.Sm, vertical = Spacing.Xs),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Colorize,
                                contentDescription = null,
                                tint = InkSecondary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(Spacing.Xs))
                            Text(
                                text = "自动识别",
                                style = MaterialTheme.typography.labelMedium,
                                color = InkPrimary,
                            )
                        }
                        if (activeWhiten != null) {
                            Spacer(Modifier.width(Spacing.Xs))
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(RoundedCornerShape(Radii.Chip))
                                    .clickable(onClick = onResetWhiten),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "重置去灰底",
                                    tint = InkSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }

                    Slider(
                        value = (activeWhiten?.maxChannel ?: 0f).coerceIn(0f, 0.45f),
                        onValueChange = onManualWhitenChange,
                        valueRange = 0f..0.45f,
                        steps = 44,
                        colors = SliderDefaults.colors(
                            thumbColor = InkPrimary,
                            activeTrackColor = InkPrimary,
                            inactiveTrackColor = Hairline,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(24.dp),
                    )

                    HorizontalDivider(
                        color = Hairline,
                        modifier = Modifier.padding(vertical = Spacing.Xs),
                    )

                    // 兼容模式（静态图像扁平化封装，100% 兼容打印店与老旧阅读器）
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "兼容模式（打印推荐）",
                                style = MaterialTheme.typography.labelMedium,
                                color = InkPrimary,
                            )
                            Text(
                                text = "静态图像重新封装，兼容各类打印驱动与阅读器",
                                style = MaterialTheme.typography.labelSmall,
                                color = InkTertiary,
                            )
                        }
                        Switch(
                            checked = state.compatMode,
                            onCheckedChange = onCompatModeChange,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = InkOnDark,
                                checkedTrackColor = InkPrimary,
                                uncheckedThumbColor = PaperSurface,
                                uncheckedTrackColor = Hairline,
                            ),
                        )
                    }

                    if (state.compatMode) {
                        Spacer(Modifier.height(Spacing.Sm))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(Spacing.Xs),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "质量",
                                style = MaterialTheme.typography.labelSmall,
                                color = InkSecondary,
                            )
                            CompatQuality.entries.forEach { preset ->
                                val selected = state.compatQuality == preset
                                Surface(
                                    onClick = { onCompatQualityChange(preset) },
                                    color = if (selected) InkPrimary else PaperSurface,
                                    shape = RoundedCornerShape(Radii.Chip),
                                    border = BorderStroke(
                                        width = 1.dp,
                                        color = if (selected) InkPrimary else Hairline,
                                    ),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text(
                                        text = preset.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                        color = if (selected) InkOnDark else InkSecondary,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.padding(vertical = Spacing.Xs),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionChip(
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        color = BadgeBackground,
        shape = RoundedCornerShape(Radii.Control),
        border = BorderStroke(1.dp, Hairline),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) InkPrimary else InkTertiary,
            modifier = Modifier.padding(horizontal = Spacing.Md, vertical = Spacing.Sm),
        )
    }
}

@Composable
private fun WhitenSwatchBadge(
    color: WhitenColor,
    hex: String,
) {
    Surface(
        color = PaperSurface,
        shape = RoundedCornerShape(Radii.Chip),
        border = BorderStroke(1.dp, Hairline),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = Spacing.Sm, vertical = 2.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(Color(color.r, color.g, color.b))
                    .border(0.5.dp, Hairline, CircleShape),
            )
            Spacer(Modifier.width(Spacing.Xs))
            Text(
                text = hex,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontFeatureSettings = "tnum",
                ),
                color = InkSecondary,
            )
        }
    }
}

@Composable
private fun ReorderHintStrip(
    isOrderModified: Boolean,
    onResetOrder: () -> Unit,
    onDone: () -> Unit,
) {
    Surface(
        color = PaperSunken,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.Lg, vertical = Spacing.Xs),
        ) {
            Icon(
                imageVector = Icons.Default.DragIndicator,
                contentDescription = null,
                tint = InkSecondary,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(Spacing.Xs))
            Text(
                text = "长按卡片拖动排序，或点箭头微调",
                style = MaterialTheme.typography.labelSmall,
                color = InkSecondary,
                modifier = Modifier.weight(1f),
            )
            if (isOrderModified) {
                TextButton(
                    onClick = onResetOrder,
                    contentPadding = PaddingValues(horizontal = Spacing.Sm, vertical = 0.dp),
                ) {
                    Text("重置", style = MaterialTheme.typography.labelMedium, color = InkSecondary)
                }
            }
            TextButton(
                onClick = onDone,
                contentPadding = PaddingValues(horizontal = Spacing.Sm, vertical = 0.dp),
            ) {
                Text("完成", style = MaterialTheme.typography.labelMedium, color = InkPrimary)
            }
        }
    }
}

@Composable
private fun PdfPageCard(
    modifier: Modifier = Modifier,
    sessionId: Int,
    displayPos: Int,
    origIndex: Int,
    totalPages: Int,
    isSelected: Boolean,
    reorderMode: Boolean,
    isDragging: Boolean = false,
    invertColorFilter: ColorFilter,
    onLoadThumbnail: suspend (Int) -> Bitmap?,
    onToggleSelect: () -> Unit,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
) {
    var bitmap by remember(sessionId, origIndex) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(sessionId, origIndex) {
        bitmap = onLoadThumbnail(origIndex)
    }

    val borderColor = when {
        isDragging -> InkPrimary
        isSelected -> RedPen
        else -> Hairline
    }
    val borderWidth = when {
        isDragging -> 2.dp
        isSelected -> 1.5.dp
        else -> 1.dp
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = PaperSurface),
        border = BorderStroke(borderWidth, borderColor),
        shape = RoundedCornerShape(Radii.Card),
        elevation = CardDefaults.cardElevation(defaultElevation = if (isDragging) 8.dp else 0.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radii.Card))
            .clickable(enabled = !isDragging) { onToggleSelect() },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 缩略图区域
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.74f)
                    .background(PaperSunken),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = bitmap
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "第 ${displayPos + 1} 页缩略图",
                        contentScale = ContentScale.Fit,
                        colorFilter = if (isSelected) invertColorFilter else null,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    CircularProgressIndicator(
                        color = InkTertiary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }

            // 页码底栏
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = Spacing.Sm, vertical = Spacing.Sm),
            ) {
                if (reorderMode || isDragging) {
                    Icon(
                        imageVector = Icons.Default.DragIndicator,
                        contentDescription = "长按拖动排序",
                        tint = if (isDragging) InkPrimary else InkTertiary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(2.dp))
                }
                Text(
                    text = "第 ${displayPos + 1} 页",
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = InkPrimary,
                )
                if (origIndex != displayPos) {
                    Spacer(Modifier.width(Spacing.Xs))
                    Text(
                        text = "原 ${origIndex + 1}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = InkTertiary,
                    )
                }
                Spacer(Modifier.weight(1f))

                if (reorderMode) {
                    IconButton(
                        onClick = onMoveLeft,
                        enabled = displayPos > 0,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "前移一页",
                            tint = if (displayPos > 0) InkPrimary else Hairline,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    IconButton(
                        onClick = onMoveRight,
                        enabled = displayPos < totalPages - 1,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "后移一页",
                            tint = if (displayPos < totalPages - 1) InkPrimary else Hairline,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(if (isSelected) RedPen else Color.Transparent)
                            .border(
                                width = 1.dp,
                                color = if (isSelected) RedPen else Hairline,
                                shape = CircleShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = InkOnDark,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfExportBottomBar(
    state: PdfInverterUiState,
    onExport: () -> Unit,
    onSaveToDownloads: (ReadyPdf) -> Unit,
    onShare: (ReadyPdf) -> Unit,
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(PaperSurface),
    ) {
        HorizontalDivider(thickness = 1.dp, color = Hairline)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = Spacing.Lg, vertical = Spacing.Md),
            verticalArrangement = Arrangement.spacedBy(Spacing.Sm),
        ) {
            when (val export = state.exportState) {
                is PdfExportState.Exporting -> {
                    val progress = (export.done.toFloat() / export.total.coerceAtLeast(1)).coerceIn(0f, 1f)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = if (state.compatMode) {
                                "正在渲染兼容模式 ${export.done} / ${export.total}"
                            } else {
                                "正在无损处理 ${export.done} / ${export.total}"
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = InkPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${(progress * 100).roundToInt()}%",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontFamily = FontFamily.Monospace,
                                fontFeatureSettings = "tnum",
                            ),
                            color = InkPrimary,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = InkPrimary,
                        trackColor = Hairline,
                    )
                }

                is PdfExportState.Ready -> {
                    val ready = export.pdf
                    val sizeText = remember(ready.size) {
                        Formatter.formatShortFileSize(context, ready.size)
                    }
                    Text(
                        text = "${ready.fileName} · $sizeText",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontFeatureSettings = "tnum",
                        ),
                        color = InkSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        OutlinedButton(
                            onClick = { onSaveToDownloads(ready) },
                            shape = RoundedCornerShape(Radii.Control),
                            border = BorderStroke(1.dp, Hairline),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = null,
                                tint = InkPrimary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(Spacing.Xs))
                            Text("保存到下载", style = MaterialTheme.typography.labelLarge, color = InkPrimary)
                        }
                        Button(
                            onClick = { onShare(ready) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = InkPrimary,
                                contentColor = InkOnDark,
                            ),
                            shape = RoundedCornerShape(Radii.Control),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(Spacing.Xs))
                            Text("分享 PDF", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }

                PdfExportState.Idle -> {
                    val canExport = state.selectedPages.isNotEmpty() || state.isOrderModified || state.compatMode
                    Button(
                        onClick = onExport,
                        enabled = canExport,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = InkPrimary,
                            contentColor = InkOnDark,
                        ),
                        shape = RoundedCornerShape(Radii.Control),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.InvertColors,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(Spacing.Sm))
                        val label = when {
                            state.compatMode ->
                                "导出兼容 PDF（${state.compatQuality.label} · ${state.selectedPages.size} 页）"
                            state.selectedPages.isNotEmpty() ->
                                "导出反色 PDF（${state.selectedPages.size} 页）"
                            state.isOrderModified ->
                                "导出重排后的 PDF"
                            else ->
                                "请先选择反色页面"
                        }
                        Text(label, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}
