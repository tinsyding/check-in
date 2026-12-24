package com.jf.checkin.ui.grader

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.jf.checkin.data.model.GraderPreviewPage
import com.jf.checkin.data.model.GraderReviewCard
import com.jf.checkin.ui.theme.BadgeBackground
import com.jf.checkin.ui.theme.Hairline
import com.jf.checkin.ui.theme.InkOnDark
import com.jf.checkin.ui.theme.InkPrimary
import com.jf.checkin.ui.theme.InkSecondary
import com.jf.checkin.ui.theme.InkTertiary
import com.jf.checkin.ui.theme.NumericStyle
import com.jf.checkin.ui.theme.PaperBackground
import com.jf.checkin.ui.theme.PaperSunken
import com.jf.checkin.ui.theme.PaperSurface
import com.jf.checkin.ui.theme.Radii
import com.jf.checkin.ui.theme.RedPen
import com.jf.checkin.ui.theme.RedPenSoft
import com.jf.checkin.ui.theme.Sizes
import com.jf.checkin.ui.theme.Spacing
import com.jf.checkin.ui.theme.StatusLateBg
import com.jf.checkin.ui.theme.StatusLateInk
import com.jf.checkin.ui.theme.StatusLeaveReplayBg
import com.jf.checkin.ui.theme.StatusLeaveReplayInk

private val GRADE_OPTIONS = listOf("-", "优秀", "良好", "不错", "过关", "努力")
private val VERDICT_OPTIONS = listOf(
    "correct" to "对",
    "half" to "半对",
    "wrong" to "错",
    "missing" to "漏做"
)

internal fun lightColor(light: String): Color = when (light.lowercase()) {
    "red" -> RedPen
    "yellow" -> StatusLateInk
    else -> StatusLeaveReplayInk
}

internal fun lightLabel(light: String): String = when (light.lowercase()) {
    "red" -> "红灯"
    "yellow" -> "黄灯"
    else -> "绿灯"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GraderReviewCardItem(
    card: GraderReviewCard,
    isDirty: Boolean,
    isCollapsed: Boolean,
    quickComments: List<String>,
    isBusy: Boolean,
    resolveUrl: (String) -> String,
    bearerToken: String,
    onToggleCollapse: () -> Unit,
    onToggleSkip: (Boolean) -> Unit,
    onScoreChange: (Int?) -> Unit,
    onGradeChange: (String) -> Unit,
    onNeedsRevisionChange: (Boolean) -> Unit,
    onCommentChange: (String) -> Unit,
    onVerdictChange: (qIndex: Int, newVerdict: String) -> Unit,
    onRotatePage: (pageNo: Int) -> Unit,
    onOpenLightbox: (pages: List<GraderPreviewPage>, startIdx: Int, studentName: String) -> Unit,
    onSingleCommit: () -> Unit
) {
    val context = LocalContext.current
    val committed = card.isCommitted
    val accent = lightColor(card.trafficLight)
    var showRawImages by remember(card.studentId) { mutableStateOf(false) }
    var showQuestions by remember(card.studentId) { mutableStateOf(card.trafficLight != "green") }
    var gradeMenuExpanded by remember { mutableStateOf(false) }
    var scoreDraft by remember(card.studentId, card.score) { mutableStateOf(card.score?.toString().orEmpty()) }

    Surface(
        shape = RoundedCornerShape(Radii.Card),
        color = PaperSurface,
        border = BorderStroke(
            width = 1.dp,
            color = if (isDirty) StatusLateInk else Hairline
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 顶部卡片头
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(PaperBackground)
                    .clickable { onToggleCollapse() }
                    .padding(horizontal = Spacing.Md, vertical = Spacing.Sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(Spacing.Sm)
                            .clip(CircleShape)
                            .background(accent)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)
                        ) {
                            Text(
                                text = card.studentName.ifBlank { card.studentId },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = InkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${card.score ?: "-"} 分",
                                style = NumericStyle.copy(
                                    fontSize = MaterialTheme.typography.labelLarge.fontSize,
                                    lineHeight = MaterialTheme.typography.labelLarge.lineHeight,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = accent
                            )
                            if (committed) {
                                SmallPill("已提交", StatusLeaveReplayBg, StatusLeaveReplayInk)
                            } else if (isDirty) {
                                SmallPill("未保存", StatusLateBg, StatusLateInk)
                            }
                            if (card.isRevision) {
                                SmallPill("订正", StatusLateBg, StatusLateInk)
                            }
                        }
                        Text(
                            text = "${lightLabel(card.trafficLight)} · 对 ${card.correctCount} · 错 ${card.wrongCount} · 半 ${card.halfCount}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = InkSecondary
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!committed) {
                        Button(
                            onClick = onSingleCommit,
                            enabled = !isBusy && !card.skip,
                            contentPadding = PaddingValues(horizontal = Spacing.Md, vertical = Spacing.Xs),
                            colors = ButtonDefaults.buttonColors(containerColor = InkPrimary, contentColor = InkOnDark),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text(
                                text = if (card.skip) "已跳过" else "提交",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                    Icon(
                        imageVector = if (isCollapsed) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                        contentDescription = "展开或折叠",
                        tint = InkSecondary,
                        modifier = Modifier.padding(start = Spacing.Xs)
                    )
                }
            }

            if (isCollapsed) return@Column

            HorizontalDivider(color = Hairline)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Spacing.Md),
                verticalArrangement = Arrangement.spacedBy(Spacing.Md)
            ) {
                if (card.flags.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
                        verticalArrangement = Arrangement.spacedBy(Spacing.Xs)
                    ) {
                        card.flags.forEach { flag ->
                            SmallPill(flag, RedPenSoft, RedPen)
                        }
                    }
                }

                // 卷面预演图区（本页唯一视觉焦点）
                if (card.previews.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "卷面预演（${card.previews.size} 页）",
                            style = MaterialTheme.typography.labelMedium,
                            color = InkSecondary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                            SmallToggleChip(
                                text = "红笔预演",
                                selected = !showRawImages,
                                onClick = { showRawImages = false }
                            )
                            SmallToggleChip(
                                text = "原图",
                                selected = showRawImages,
                                onClick = { showRawImages = true }
                            )
                        }
                    }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        itemsIndexed(card.previews) { idx, pg ->
                            val targetRel = if (showRawImages && pg.rawUrl.isNotBlank()) pg.rawUrl else pg.previewUrl
                            val fullUrl = resolveUrl(targetRel)
                            Surface(
                                shape = RoundedCornerShape(Radii.Control),
                                color = PaperBackground,
                                border = BorderStroke(1.dp, Hairline),
                                modifier = Modifier.width(232.dp)
                            ) {
                                Column {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = Spacing.Sm, vertical = Spacing.Xs),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "第 ${pg.page} 页" + if (pg.rotateDeg != 0) " · ${pg.rotateDeg}°" else "",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                            color = InkSecondary
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            if (!committed) {
                                                IconButton(
                                                    onClick = { onRotatePage(pg.page) },
                                                    modifier = Modifier.size(28.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.AutoMirrored.Filled.RotateRight,
                                                        contentDescription = "旋转 90°",
                                                        tint = InkSecondary,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            }
                                            IconButton(
                                                onClick = { onOpenLightbox(card.previews, idx, card.studentName) },
                                                modifier = Modifier.size(28.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.ZoomIn,
                                                    contentDescription = "放大查看",
                                                    tint = InkSecondary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                    val req = remember(fullUrl, bearerToken) {
                                        ImageRequest.Builder(context)
                                            .data(fullUrl)
                                            .apply {
                                                if (bearerToken.isNotBlank()) {
                                                    addHeader("Authorization", "Bearer $bearerToken")
                                                }
                                            }
                                            .crossfade(true)
                                            .build()
                                    }
                                    AsyncImage(
                                        model = req,
                                        contentDescription = "${card.studentName} 第 ${pg.page} 页",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(272.dp)
                                            .background(PaperSurface)
                                            .clickable { onOpenLightbox(card.previews, idx, card.studentName) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 分数 / 评优 / 订正 / 跳过
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = scoreDraft,
                        onValueChange = { raw ->
                            val clean = raw.filter { it.isDigit() }.take(3)
                            scoreDraft = clean
                            val parsed = clean.toIntOrNull()?.coerceIn(0, 100)
                            onScoreChange(parsed)
                        },
                        enabled = !committed,
                        label = { Text("分数") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.width(88.dp)
                    )

                    Box(modifier = Modifier.weight(1f)) {
                        OutlinedButton(
                            onClick = { if (!committed) gradeMenuExpanded = true },
                            enabled = !committed,
                            shape = RoundedCornerShape(Radii.Control),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Text("评优：${card.grade}", color = InkPrimary, maxLines = 1)
                        }
                        DropdownMenu(
                            expanded = gradeMenuExpanded,
                            onDismissRequest = { gradeMenuExpanded = false },
                            containerColor = PaperSurface
                        ) {
                            GRADE_OPTIONS.forEach { g ->
                                DropdownMenuItem(
                                    text = { Text(g, color = InkPrimary) },
                                    onClick = {
                                        gradeMenuExpanded = false
                                        onGradeChange(g)
                                    }
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.Md),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable(enabled = !committed) { onNeedsRevisionChange(!card.needsRevision) }
                    ) {
                        Checkbox(
                            checked = card.needsRevision,
                            onCheckedChange = if (committed) null else onNeedsRevisionChange
                        )
                        Text("需要订正", style = MaterialTheme.typography.bodySmall, color = InkPrimary)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable(enabled = !committed) { onToggleSkip(!card.skip) }
                    ) {
                        Checkbox(
                            checked = card.skip,
                            onCheckedChange = if (committed) null else onToggleSkip
                        )
                        Text("跳过不交", style = MaterialTheme.typography.bodySmall, color = InkPrimary)
                    }
                }

                // 家长评语
                OutlinedTextField(
                    value = card.comment,
                    onValueChange = onCommentChange,
                    enabled = !committed,
                    label = { Text("家长评语（首行错题号供统计）") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )

                if (!committed && quickComments.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
                        verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
                    ) {
                        quickComments.take(6).forEach { phrase ->
                            Surface(
                                shape = RoundedCornerShape(Radii.Chip),
                                color = BadgeBackground,
                                border = BorderStroke(1.dp, Hairline),
                                modifier = Modifier.clickable {
                                    val cur = card.comment.trim()
                                    onCommentChange(if (cur.isNotEmpty()) "$cur\n$phrase" else phrase)
                                }
                            ) {
                                Text(
                                    text = "+ $phrase",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = InkSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = Spacing.Sm, vertical = Spacing.Xs)
                                )
                            }
                        }
                    }
                }

                // 逐题判定明细
                if (card.questions.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(Radii.Control),
                        color = PaperBackground,
                        border = BorderStroke(1.dp, Hairline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showQuestions = !showQuestions }
                                    .padding(horizontal = Spacing.Md, vertical = Spacing.Sm),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "逐题判定明细（${card.questions.size} 题）",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = InkPrimary,
                                    fontWeight = FontWeight.Medium
                                )
                                Icon(
                                    imageVector = if (showQuestions) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                    contentDescription = null,
                                    tint = InkSecondary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            if (showQuestions) {
                                HorizontalDivider(color = Hairline)
                                card.questions.forEachIndexed { i, q ->
                                    if (i > 0) HorizontalDivider(color = Hairline.copy(alpha = 0.6f))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = Spacing.Md, vertical = Spacing.Sm),
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)
                                    ) {
                                        Text(
                                            text = q.qid,
                                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                            fontWeight = FontWeight.SemiBold,
                                            color = InkPrimary,
                                            modifier = Modifier.width(44.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            if (q.studentAnswer.isNotBlank()) {
                                                Text(
                                                    text = "作答：${q.studentAnswer}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = InkPrimary
                                                )
                                            }
                                            if (q.note.isNotBlank()) {
                                                Text(
                                                    text = q.note,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = InkSecondary
                                                )
                                            }
                                        }
                                        VerdictCycleButton(
                                            verdict = q.verdict,
                                            enabled = !committed,
                                            onSelect = { next -> onVerdictChange(q.index, next) }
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
}

@Composable
private fun VerdictCycleButton(
    verdict: String,
    enabled: Boolean,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val (bg, fg, label) = when (verdict.lowercase()) {
        "correct" -> Triple(StatusLeaveReplayBg, StatusLeaveReplayInk, "对")
        "half", "partial" -> Triple(StatusLateBg, StatusLateInk, "半对")
        "missing" -> Triple(RedPenSoft, RedPen, "漏做")
        else -> Triple(RedPenSoft, RedPen, "错")
    }
    Box {
        Surface(
            shape = RoundedCornerShape(Radii.Chip),
            color = bg,
            border = BorderStroke(1.dp, fg.copy(alpha = 0.35f)),
            modifier = Modifier.clickable(enabled = enabled) { expanded = true }
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = Spacing.Sm, vertical = Spacing.Xs)
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = PaperSurface
        ) {
            VERDICT_OPTIONS.forEach { (key, text) ->
                DropdownMenuItem(
                    text = { Text(text, color = InkPrimary) },
                    onClick = {
                        expanded = false
                        onSelect(key)
                    }
                )
            }
        }
    }
}

@Composable
internal fun SmallPill(text: String, bg: Color, fg: Color) {
    Surface(
        shape = RoundedCornerShape(Radii.Chip),
        color = bg
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = Spacing.Sm, vertical = 2.dp)
        )
    }
}

@Composable
internal fun SmallToggleChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(Radii.Chip),
        color = if (selected) InkPrimary else PaperSunken,
        modifier = Modifier
            .height(28.dp)
            .clickable { onClick() }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = Spacing.Sm)
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) InkOnDark else InkSecondary
            )
        }
    }
}

/**
 * 全屏原生卷面大图预览（支持双指缩放、拖拽平移、双击复位、左右切页、红笔预演/原图切换）。
 */
@Composable
internal fun GraderImageLightbox(
    pages: List<GraderPreviewPage>,
    initialIndex: Int,
    studentName: String,
    resolveUrl: (String) -> String,
    bearerToken: String,
    onDismiss: () -> Unit
) {
    if (pages.isEmpty()) return
    val context = LocalContext.current
    var idx by remember(pages, initialIndex) { mutableIntStateOf(initialIndex.coerceIn(0, pages.lastIndex)) }
    var showRaw by remember { mutableStateOf(false) }
    var scale by remember(idx, showRaw) { mutableFloatStateOf(1f) }
    var offset by remember(idx, showRaw) { mutableStateOf(Offset.Zero) }

    val page = pages[idx]
    val targetRel = if (showRaw && page.rawUrl.isNotBlank()) page.rawUrl else page.previewUrl
    val fullUrl = resolveUrl(targetRel)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(InkPrimary.copy(alpha = 0.94f))
        ) {
            val req = remember(fullUrl, bearerToken) {
                ImageRequest.Builder(context)
                    .data(fullUrl)
                    .apply {
                        if (bearerToken.isNotBlank()) addHeader("Authorization", "Bearer $bearerToken")
                    }
                    .build()
            }
            AsyncImage(
                model = req,
                contentDescription = "$studentName 第 ${page.page} 页",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(idx, showRaw) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val newScale = (scale * zoom).coerceIn(1f, 4.5f)
                            scale = newScale
                            offset = if (newScale <= 1.02f) Offset.Zero else offset + pan
                        }
                    }
                    .pointerInput(idx, showRaw) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.05f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.2f
                                }
                            }
                        )
                    }
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y
                    )
            )

            // 顶栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(InkPrimary.copy(alpha = 0.72f))
                    .padding(horizontal = Spacing.Md, vertical = Spacing.Sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "$studentName · 第 ${page.page} 页 (${idx + 1}/${pages.size})",
                        color = InkOnDark,
                        style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = (if (showRaw) "原始照片" else "红笔预演") + " · ${(scale * 100).toInt()}%（双指缩放 / 双击复原）",
                        color = InkOnDark.copy(alpha = 0.72f),
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (page.rawUrl.isNotBlank()) {
                        TextButton(onClick = { showRaw = !showRaw }) {
                            Text(if (showRaw) "看预演" else "看原图", color = InkOnDark)
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "关闭预览", tint = InkOnDark)
                    }
                }
            }

            // 底部翻页栏
            if (pages.size > 1) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = Spacing.Xxl)
                        .background(InkPrimary.copy(alpha = 0.72f), RoundedCornerShape(Radii.Card))
                        .padding(horizontal = Spacing.Md, vertical = Spacing.Xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.Md)
                ) {
                    IconButton(onClick = { if (idx > 0) idx -= 1 }, enabled = idx > 0) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = "上一页",
                            tint = if (idx > 0) InkOnDark else InkTertiary
                        )
                    }
                    Text(
                        "${idx + 1} / ${pages.size}",
                        color = InkOnDark,
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
                    )
                    IconButton(onClick = { if (idx < pages.lastIndex) idx += 1 }, enabled = idx < pages.lastIndex) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "下一页",
                            tint = if (idx < pages.lastIndex) InkOnDark else InkTertiary
                        )
                    }
                }
            }
        }
    }
}
