package com.jf.checkin.ui.grader

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.jf.checkin.data.model.GraderAiReport
import com.jf.checkin.data.model.GraderAnalyticsClass
import com.jf.checkin.data.model.GraderAnalyticsHomework
import com.jf.checkin.data.model.GraderAnalyticsQuestionStat
import com.jf.checkin.data.model.GraderAnalyticsQuestionStudent
import com.jf.checkin.data.model.GraderAnalyticsStudent
import com.jf.checkin.data.model.GraderPreviewPage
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
import java.io.File
import kotlin.math.roundToInt

/**
 * 原生 Jetpack Compose 学情与班级错题分析界面。
 * 遵循暖纸 + 墨 + 朱砂红笔设计系统与 4dp 栅格。
 */
@Composable
internal fun GraderAnalyticsView(
    state: GraderUiState,
    viewModel: GraderViewModel,
    onOpenImagePreview: (pages: List<GraderPreviewPage>, startIdx: Int, caption: String) -> Unit
) {
    val context = LocalContext.current

    fun shareExportedFile(file: File, mime: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, file.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享错题讲评单"))
    }

    LazyColumn(
        contentPadding = PaddingValues(Spacing.Lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.Md),
        modifier = Modifier.fillMaxSize()
    ) {
        // 1. 顶部视图切换 Tab + 对象选择器
        item(key = "ana-header-controls") {
            Surface(
                shape = RoundedCornerShape(Radii.Card),
                color = PaperSurface,
                border = BorderStroke(1.dp, Hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(Spacing.Md),
                    verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GraderAnalyticsTab.entries.forEach { tab ->
                            val selected = state.analyticsTab == tab
                            Surface(
                                shape = RoundedCornerShape(Radii.Control),
                                color = if (selected) InkPrimary else PaperSunken,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(Sizes.CompactControlHeight)
                                    .clickable { viewModel.switchAnalyticsTab(tab) }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (selected) InkOnDark else InkSecondary
                                    )
                                }
                            }
                        }
                    }

                    AnalyticsTargetSelector(state = state, viewModel = viewModel)
                }
            }
        }

        // 2. 加载与错误状态
        if (state.isLoadingAnalytics &&
            ((state.analyticsTab == GraderAnalyticsTab.HOMEWORK && state.analyticsHomework == null) ||
                (state.analyticsTab == GraderAnalyticsTab.CLASS && state.analyticsClass == null) ||
                (state.analyticsTab == GraderAnalyticsTab.STUDENT && state.analyticsStudent == null))
        ) {
            item(key = "ana-loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(Spacing.Xxl),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
                    ) {
                        CircularProgressIndicator(color = InkPrimary, strokeWidth = 2.dp)
                        Text("正在加载学情数据…", style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                    }
                }
            }
        } else if (!state.analyticsError.isNullOrBlank()) {
            item(key = "ana-error") {
                Surface(
                    shape = RoundedCornerShape(Radii.Card),
                    color = PaperSurface,
                    border = BorderStroke(1.dp, Hairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "加载失败：${state.analyticsError}",
                        style = MaterialTheme.typography.bodySmall,
                        color = RedPen,
                        modifier = Modifier.padding(Spacing.Lg)
                    )
                }
            }
        } else {
            when (state.analyticsTab) {
                GraderAnalyticsTab.HOMEWORK -> {
                    val data = state.analyticsHomework
                    if (data == null) {
                        item(key = "ana-hw-empty") {
                            AnalyticsEmptyCard("暂无已批改作业数据。完成一次批改后会自动归档。")
                        }
                    } else {
                        analyticsHomeworkItems(
                            data = data,
                            state = state,
                            viewModel = viewModel,
                            onOpenImage = onOpenImagePreview,
                            onExport = { fmt ->
                                viewModel.exportAnalyticsFile(fmt) { f, mime -> shareExportedFile(f, mime) }
                            }
                        )
                    }
                }

                GraderAnalyticsTab.CLASS -> {
                    val data = state.analyticsClass
                    if (data == null) {
                        item(key = "ana-cls-empty") {
                            AnalyticsEmptyCard("暂无班级跨作业汇总数据。")
                        }
                    } else {
                        analyticsClassItems(
                            data = data,
                            state = state,
                            viewModel = viewModel
                        )
                    }
                }

                GraderAnalyticsTab.STUDENT -> {
                    val data = state.analyticsStudent
                    if (data == null) {
                        item(key = "ana-stu-empty") {
                            AnalyticsEmptyCard("暂无学生错题档案数据。")
                        }
                    } else {
                        analyticsStudentItems(
                            data = data,
                            viewModel = viewModel,
                            onOpenImage = onOpenImagePreview
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalyticsTargetSelector(
    state: GraderUiState,
    viewModel: GraderViewModel
) {
    var expanded by remember { mutableStateOf(false) }
    val ov = state.analyticsOverview

    val currentLabel = when (state.analyticsTab) {
        GraderAnalyticsTab.HOMEWORK -> {
            val cur = ov.homeworks.find { it.zuoyeId == state.selectedAnalyticsZid }
            cur?.let { "${it.groupName} · ${it.title}" } ?: "选择已批改作业（共 ${ov.homeworks.size} 份）"
        }
        GraderAnalyticsTab.CLASS -> {
            state.selectedAnalyticsClass.ifBlank { "全部班级汇总（共 ${ov.homeworks.size} 份作业）" }
        }
        GraderAnalyticsTab.STUDENT -> {
            val cur = ov.students.find { it.studentId == state.selectedAnalyticsStudentId }
            cur?.let { "${it.studentName} · ${it.groupName}（错 ${it.totalWrong}）" } ?: "选择学生（共 ${ov.students.size} 人）"
        }
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = { expanded = true },
            shape = RoundedCornerShape(Radii.Control),
            modifier = Modifier
                .fillMaxWidth()
                .height(Sizes.ControlHeight)
        ) {
            Text(
                text = currentLabel,
                style = MaterialTheme.typography.bodySmall,
                color = InkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null,
                tint = InkSecondary,
                modifier = Modifier.size(16.dp)
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = PaperSurface,
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .heightIn(max = 360.dp)
        ) {
            when (state.analyticsTab) {
                GraderAnalyticsTab.HOMEWORK -> {
                    ov.homeworks.forEach { hw ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(hw.title, style = MaterialTheme.typography.bodySmall, color = InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${hw.groupName} · ${hw.gradedCount}/${hw.totalStudents} · 均分 ${hw.avgScore?.let { formatScore(it) } ?: "--"}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = InkTertiary
                                    )
                                }
                            },
                            onClick = {
                                expanded = false
                                viewModel.selectAnalyticsHomework(hw.zuoyeId)
                            }
                        )
                    }
                }
                GraderAnalyticsTab.CLASS -> {
                    DropdownMenuItem(
                        text = { Text("全部班级汇总（${ov.homeworks.size} 份）", color = InkPrimary) },
                        onClick = {
                            expanded = false
                            viewModel.selectAnalyticsClass("")
                        }
                    )
                    ov.classes.forEach { c ->
                        DropdownMenuItem(
                            text = { Text("${c.groupName}（${c.homeworkCount} 份）", color = InkPrimary) },
                            onClick = {
                                expanded = false
                                viewModel.selectAnalyticsClass(c.groupName)
                            }
                        )
                    }
                }
                GraderAnalyticsTab.STUDENT -> {
                    ov.students.forEach { s ->
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(s.studentName, style = MaterialTheme.typography.bodySmall, color = InkPrimary)
                                    Text(
                                        "${s.groupName} · ${s.hwCount} 份 · 均分 ${s.avgScore?.let { formatScore(it) } ?: "--"} · 错 ${s.totalWrong}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = InkTertiary
                                    )
                                }
                            },
                            onClick = {
                                expanded = false
                                viewModel.selectAnalyticsStudent(s.studentId)
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
private fun androidx.compose.foundation.lazy.LazyListScope.analyticsHomeworkItems(
    data: GraderAnalyticsHomework,
    state: GraderUiState,
    viewModel: GraderViewModel,
    onOpenImage: (List<GraderPreviewPage>, Int, String) -> Unit,
    onExport: (String) -> Unit
) {
    // 1. 作业概览与操作栏
    item(key = "ana-hw-bar") {
        Surface(
            shape = RoundedCornerShape(Radii.Card),
            color = PaperSurface,
            border = BorderStroke(1.dp, Hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(Spacing.Md),
                verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
            ) {
                Text(
                    text = data.groupName,
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSecondary
                )
                Text(
                    text = data.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = InkPrimary
                )
                Text(
                    text = "按每位学生最新一次作答统计，订正通过后自动移出错题",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkTertiary
                )

                // 4 项指标
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Spacing.Xs),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    AnalyticsMetricCell("已批/应交", "${data.gradedCount}/${data.totalStudents}", InkPrimary)
                    AnalyticsMetricCell("班级均分", data.avgScore?.let { "${formatScore(it)}分" } ?: "--", InkPrimary)
                    AnalyticsMetricCell("需订正", "${data.needsRevisionCount}人", if (data.needsRevisionCount > 0) RedPen else StatusLeaveReplayInk)
                    AnalyticsMetricCell("未交", "${data.unsubmittedCount}人", InkSecondary)
                }

                // 绿黄红比例条
                val lightsTotal = data.greenCount + data.yellowCount + data.redCount
                if (lightsTotal > 0) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(Spacing.Xs)
                            .clip(RoundedCornerShape(2.dp))
                            .background(PaperSunken)
                    ) {
                        if (data.greenCount > 0) {
                            Box(Modifier.weight(data.greenCount.toFloat()).fillMaxHeight().background(StatusLeaveReplayInk))
                        }
                        if (data.yellowCount > 0) {
                            Box(Modifier.weight(data.yellowCount.toFloat()).fillMaxHeight().background(StatusLateInk))
                        }
                        if (data.redCount > 0) {
                            Box(Modifier.weight(data.redCount.toFloat()).fillMaxHeight().background(RedPen))
                        }
                    }
                    Text(
                        text = "覆盖率 ${formatScore(data.coveragePct)}% · 绿 ${data.greenCount} · 黄 ${data.yellowCount} · 红 ${data.redCount}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = InkTertiary
                    )
                }

                HorizontalDivider(color = Hairline)

                // 粒度切换与操作
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
                    verticalArrangement = Arrangement.spacedBy(Spacing.Xs)
                ) {
                    FilterChip(
                        selected = state.analyticsGroupMode == "sub",
                        onClick = { viewModel.setAnalyticsGroupMode("sub") },
                        label = { Text("按小问", style = MaterialTheme.typography.labelMedium) }
                    )
                    FilterChip(
                        selected = state.analyticsGroupMode == "major",
                        onClick = { viewModel.setAnalyticsGroupMode("major") },
                        label = { Text("按大题合并", style = MaterialTheme.typography.labelMedium) }
                    )
                    OutlinedButton(
                        onClick = { viewModel.selectAnalyticsHomework(data.zuoyeId, refreshRemote = true) },
                        enabled = !state.isLoadingAnalytics,
                        contentPadding = PaddingValues(horizontal = Spacing.Md, vertical = 0.dp),
                        modifier = Modifier.height(Sizes.CompactControlHeight)
                    ) {
                        Text("刷新覆盖率", style = MaterialTheme.typography.labelMedium, color = InkPrimary)
                    }
                    OutlinedButton(
                        onClick = { viewModel.pushAnalyticsToTg() },
                        enabled = !state.isPushingAnalyticsTg,
                        contentPadding = PaddingValues(horizontal = Spacing.Md, vertical = 0.dp),
                        modifier = Modifier.height(Sizes.CompactControlHeight)
                    ) {
                        Text(if (state.isPushingAnalyticsTg) "推送中…" else "推错题到 TG", style = MaterialTheme.typography.labelMedium, color = InkPrimary)
                    }
                }

                // 导出区
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { viewModel.setAnalyticsExportAnonymous(!state.analyticsExportAnonymous) }
                    ) {
                        Checkbox(
                            checked = state.analyticsExportAnonymous,
                            onCheckedChange = { viewModel.setAnalyticsExportAnonymous(it) }
                        )
                        Text("匿名脱敏导出", style = MaterialTheme.typography.labelMedium, color = InkSecondary)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                        OutlinedButton(
                            onClick = { onExport("html") },
                            enabled = !state.isExportingAnalytics,
                            contentPadding = PaddingValues(horizontal = Spacing.Md, vertical = 0.dp),
                            modifier = Modifier.height(Sizes.CompactControlHeight)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp), tint = InkPrimary)
                            Spacer(Modifier.width(Spacing.Xs))
                            Text("HTML", style = MaterialTheme.typography.labelMedium, color = InkPrimary)
                        }
                        Button(
                            onClick = { onExport("docx") },
                            enabled = !state.isExportingAnalytics,
                            colors = ButtonDefaults.buttonColors(containerColor = InkPrimary, contentColor = InkOnDark),
                            contentPadding = PaddingValues(horizontal = Spacing.Md, vertical = 0.dp),
                            modifier = Modifier.height(Sizes.CompactControlHeight)
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(Spacing.Xs))
                            Text("Word", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }

    // 2. AI 重难点归因与课堂讲评建议
    item(key = "ana-hw-ai") {
        AiDiagnosisCard(
            aiReport = data.aiReport,
            isRunning = state.isRunningAnalyticsAi,
            onRun = { viewModel.runAnalyticsAiDiagnosis() }
        )
    }

    // 3. 高频错题排行
    item(key = "ana-hw-qs-header") {
        AnalyticsSectionHeader(
            title = "高频错题排行",
            subtitle = "按加权失分率排序，点题号展开学生与批注图"
        )
    }
    if (data.questions.isEmpty()) {
        item(key = "ana-hw-qs-empty") {
            AnalyticsEmptyCard("暂无逐题数据。")
        }
    } else {
        items(data.questions, key = { "q-${it.qid}" }) { q ->
            AnalyticsQuestionCard(
                q = q,
                expanded = q.qid in state.expandedAnalyticsQids,
                onToggle = { viewModel.toggleAnalyticsQuestionExpanded(q.qid) },
                onOpenStudent = { sid -> viewModel.selectAnalyticsStudent(sid) },
                onOpenPreview = { url, cap ->
                    onOpenImage(listOf(GraderPreviewPage(1, url, url, 0)), 0, cap)
                }
            )
        }
    }

    // 4. 得分分布（单轴横向分布条）与未交名单
    item(key = "ana-hw-dist") {
        ScoreDistributionCard(
            scoreDist = data.scoreDist,
            unsubmittedNames = data.unsubmittedNames
        )
    }

    // 5. 全班学生掌握明细
    item(key = "ana-hw-students-header") {
        AnalyticsSectionHeader(
            title = "全班学生掌握明细",
            subtitle = "点击姓名查看个人历史错题档案"
        )
    }
    items(data.students, key = { "stu-${it.studentId}" }) { s ->
        Surface(
            shape = RoundedCornerShape(Radii.Control),
            color = PaperSurface,
            border = BorderStroke(1.dp, Hairline),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { viewModel.selectAnalyticsStudent(s.studentId) }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Spacing.Md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                        Text(s.studentName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = InkPrimary)
                        if (s.isRevision) AnalyticsTag("订正", BadgeBackground, InkSecondary)
                        if (s.needsRevision) AnalyticsTag("需订正", StatusLateBg, StatusLateInk)
                        AnalyticsTag(
                            text = if (s.committed) "已提交" else "草稿",
                            bg = if (s.committed) StatusLeaveReplayBg else BadgeBackground,
                            fg = if (s.committed) StatusLeaveReplayInk else InkSecondary
                        )
                    }
                    val wrongTxt = if (s.wrongQids.isNotEmpty()) "错/漏：${s.wrongQids.joinToString("、")}" else "无错漏题"
                    val halfTxt = if (s.halfQids.isNotEmpty()) " · 半对：${s.halfQids.joinToString("、")}" else ""
                    Text(
                        text = wrongTxt + halfTxt,
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = InkSecondary
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                    if (s.previewUrl.isNotBlank()) {
                        TextButton(
                            onClick = {
                                onOpenImage(listOf(GraderPreviewPage(1, s.previewUrl, s.previewUrl, 0)), 0, "${s.studentName} · 批注图")
                            },
                            contentPadding = PaddingValues(horizontal = Spacing.Sm)
                        ) {
                            Text("看图", style = MaterialTheme.typography.labelMedium, color = InkSecondary)
                        }
                    }
                    Text(
                        text = s.score?.toString() ?: "--",
                        style = NumericStyle.copy(fontWeight = FontWeight.SemiBold),
                        color = if ((s.score ?: 100) < 60) RedPen else InkPrimary
                    )
                }
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.analyticsClassItems(
    data: GraderAnalyticsClass,
    state: GraderUiState,
    viewModel: GraderViewModel
) {
    item(key = "ana-cls-bar") {
        Surface(
            shape = RoundedCornerShape(Radii.Card),
            color = PaperSurface,
            border = BorderStroke(1.dp, Hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(Spacing.Md),
                verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
            ) {
                Text(data.groupName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = InkPrimary)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    AnalyticsMetricCell("作业数", "${data.homeworkCount}份", InkPrimary)
                    AnalyticsMetricCell("学生数", "${data.studentCount}人", InkPrimary)
                    AnalyticsMetricCell("累计份数", "${data.submissionCount}份", InkSecondary)
                    AnalyticsMetricCell("总体均分", data.overallAvgScore?.let { "${formatScore(it)}分" } ?: "--", InkPrimary)
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                    items(listOf(7 to "近 7 天", 30 to "近 30 天", 90 to "近 90 天", 0 to "全部")) { (d, lbl) ->
                        FilterChip(
                            selected = state.analyticsClassDays == d,
                            onClick = { viewModel.setAnalyticsClassDays(d) },
                            label = { Text(lbl, style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                    item {
                        FilterChip(
                            selected = state.analyticsGroupMode == "major",
                            onClick = { viewModel.setAnalyticsGroupMode(if (state.analyticsGroupMode == "major") "sub" else "major") },
                            label = { Text(if (state.analyticsGroupMode == "major") "按大题" else "按小问", style = MaterialTheme.typography.labelMedium) }
                        )
                    }
                }
            }
        }
    }

    item(key = "ana-cls-ai") {
        AiDiagnosisCard(
            aiReport = data.aiReport,
            isRunning = state.isRunningAnalyticsAi,
            onRun = { viewModel.runAnalyticsAiDiagnosis() }
        )
    }

    item(key = "ana-cls-hard-head") {
        AnalyticsSectionHeader("阶段高频重难点 TOP 25", "点击跳转对应单份作业分析")
    }
    if (data.topHardQuestions.isEmpty()) {
        item(key = "ana-cls-hard-empty") { AnalyticsEmptyCard("该时间范围内暂无未过关错题。") }
    } else {
        items(data.topHardQuestions, key = { "hard-${it.zuoyeId}-${it.qid}" }) { q ->
            Surface(
                shape = RoundedCornerShape(Radii.Control),
                color = PaperSurface,
                border = BorderStroke(1.dp, Hairline),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { viewModel.selectAnalyticsHomework(q.zuoyeId) }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(Spacing.Md),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                        Text(
                            "${q.hwTitle} · 第 ${q.qid} 题",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium,
                            color = InkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${q.errorCount} 错漏 / ${q.halfCount} 半对（样本 ${q.attempted}）",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = InkSecondary
                        )
                    }
                    RateTag(q.weightedLossRate)
                }
            }
        }
    }

    item(key = "ana-cls-trend-head") {
        AnalyticsSectionHeader("历次作业均分与覆盖趋势", "点击查看单份作业详情")
    }
    items(data.homeworkTrend, key = { "trend-${it.zuoyeId}" }) { h ->
        Surface(
            shape = RoundedCornerShape(Radii.Control),
            color = PaperSurface,
            border = BorderStroke(1.dp, Hairline),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { viewModel.selectAnalyticsHomework(h.zuoyeId) }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Spacing.Md),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                    Text(h.title, style = MaterialTheme.typography.titleSmall, color = InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${h.groupName} · ${h.gradedCount}/${h.totalStudents} · " +
                            if (h.topWrongQid.isNotBlank()) "最高失分 第 ${h.topWrongQid} 题（${formatScore(h.topLossRate)}%）" else "全对",
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = InkSecondary
                    )
                }
                Text(
                    text = h.avgScore?.let { "${formatScore(it)}分" } ?: "--",
                    style = NumericStyle.copy(fontWeight = FontWeight.SemiBold),
                    color = InkPrimary
                )
            }
        }
    }

    item(key = "ana-cls-rank-head") {
        AnalyticsSectionHeader("重点关注学生排行", "按累计未过关错题数排序")
    }
    items(data.studentRanking.take(30), key = { "rank-${it.studentId}" }) { s ->
        Surface(
            shape = RoundedCornerShape(Radii.Control),
            color = PaperSurface,
            border = BorderStroke(1.dp, Hairline),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { viewModel.selectAnalyticsStudent(s.studentId) }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Spacing.Md),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(s.studentName, style = MaterialTheme.typography.titleSmall, color = InkPrimary)
                    Text(
                        "${s.hwCount} 份 · 均分 ${s.avgScore?.let { formatScore(it) } ?: "--"} · 需订正 ${s.needsRevisionCount} 次",
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = InkSecondary
                    )
                }
                AnalyticsTag(
                    text = "错 ${s.wrongTotal} · 半 ${s.halfTotal}",
                    bg = if (s.wrongTotal > 0) RedPenSoft else BadgeBackground,
                    fg = if (s.wrongTotal > 0) RedPen else InkSecondary
                )
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.analyticsStudentItems(
    data: GraderAnalyticsStudent,
    viewModel: GraderViewModel,
    onOpenImage: (List<GraderPreviewPage>, Int, String) -> Unit
) {
    item(key = "ana-stu-bar") {
        Surface(
            shape = RoundedCornerShape(Radii.Card),
            color = PaperSurface,
            border = BorderStroke(1.dp, Hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(Spacing.Md),
                verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
            ) {
                Text(data.groupName, style = MaterialTheme.typography.labelSmall, color = InkSecondary)
                Text("${data.studentName} · 历史错题档案", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = InkPrimary)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    AnalyticsMetricCell("作业数", "${data.homeworkCount}份", InkPrimary)
                    AnalyticsMetricCell("历史均分", data.avgScore?.let { "${formatScore(it)}分" } ?: "--", InkPrimary)
                    AnalyticsMetricCell("未过关错题", "${data.unresolvedWrongCount}道", if (data.unresolvedWrongCount > 0) RedPen else StatusLeaveReplayInk)
                    AnalyticsMetricCell("半对题", "${data.unresolvedHalfCount}道", StatusLateInk)
                }
            }
        }
    }

    item(key = "ana-stu-mistakes-head") {
        AnalyticsSectionHeader("个人未过关错题集（${data.mistakes.size} 道）", "仅保留最新一次作答仍未过关的题目")
    }
    if (data.mistakes.isEmpty()) {
        item(key = "ana-stu-mistakes-empty") { AnalyticsEmptyCard("该生当前无未过关错题。") }
    } else {
        items(data.mistakes, key = { "m-${it.zuoyeId}-${it.qid}" }) { m ->
            val edgeColor = when (m.verdict) {
                "half" -> StatusLateInk
                "missing" -> InkTertiary
                else -> RedPen
            }
            val vLabel = when (m.verdict) {
                "half" -> "半对"
                "missing" -> "漏做"
                else -> "错"
            }
            Surface(
                shape = RoundedCornerShape(Radii.Control),
                color = PaperSurface,
                border = BorderStroke(1.dp, Hairline),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .width(Sizes.StatusEdge)
                            .fillMaxHeight()
                            .background(edgeColor)
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(Spacing.Md),
                        verticalArrangement = Arrangement.spacedBy(Spacing.Xs)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    "${m.hwTitle} · 第 ${m.qid} 题",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = InkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                AnalyticsTag(
                                    text = vLabel,
                                    bg = if (m.verdict == "half") StatusLateBg else if (m.verdict == "missing") BadgeBackground else RedPenSoft,
                                    fg = edgeColor
                                )
                            }
                            if (m.previewUrl.isNotBlank()) {
                                TextButton(
                                    onClick = {
                                        onOpenImage(
                                            listOf(GraderPreviewPage(1, m.previewUrl, m.previewUrl, 0)),
                                            0,
                                            "${data.studentName} · ${m.hwTitle} 第 ${m.qid} 题"
                                        )
                                    },
                                    contentPadding = PaddingValues(horizontal = Spacing.Sm)
                                ) {
                                    Text("批注图", style = MaterialTheme.typography.labelMedium, color = InkPrimary)
                                }
                            }
                        }
                        Text(
                            text = "学生作答：${m.studentAnswer.ifBlank { "未识别" }}" + if (m.note.isNotBlank()) " · ${m.note}" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                        if (m.standardAnswer.isNotBlank() || m.keySteps.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(Radii.Chip),
                                color = PaperBackground,
                                border = BorderStroke(1.dp, Hairline),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(Spacing.Sm),
                                    verticalArrangement = Arrangement.spacedBy(Spacing.Xs)
                                ) {
                                    if (m.standardAnswer.isNotBlank()) {
                                        Text("参考答案：${m.standardAnswer}", style = MaterialTheme.typography.bodySmall, color = InkPrimary)
                                    }
                                    if (m.keySteps.isNotBlank()) {
                                        Text("关键步骤：${m.keySteps}", style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    item(key = "ana-stu-hist-head") {
        AnalyticsSectionHeader("历次作业得分记录", "点击作业查看全班分析")
    }
    items(data.history, key = { "hist-${it.zuoyeId}" }) { h ->
        Surface(
            shape = RoundedCornerShape(Radii.Control),
            color = PaperSurface,
            border = BorderStroke(1.dp, Hairline),
            modifier = Modifier
                .fillMaxWidth()
                .clickable { viewModel.selectAnalyticsHomework(h.zuoyeId) }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(Spacing.Md),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                    Text(h.title, style = MaterialTheme.typography.titleSmall, color = InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "对 ${h.correctNum} · 半 ${h.halfNum} · 错 ${h.wrongNum} · ${h.gradedText}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = InkSecondary
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                    if (h.previewUrl.isNotBlank()) {
                        TextButton(
                            onClick = {
                                onOpenImage(listOf(GraderPreviewPage(1, h.previewUrl, h.previewUrl, 0)), 0, "${data.studentName} · ${h.title}")
                            },
                            contentPadding = PaddingValues(horizontal = Spacing.Sm)
                        ) {
                            Text("看图", style = MaterialTheme.typography.labelMedium, color = InkSecondary)
                        }
                    }
                    Text(
                        text = h.score?.toString() ?: "--",
                        style = NumericStyle.copy(fontWeight = FontWeight.SemiBold),
                        color = if ((h.score ?: 100) < 60) RedPen else InkPrimary
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnalyticsQuestionCard(
    q: GraderAnalyticsQuestionStat,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpenStudent: (String) -> Unit,
    onOpenPreview: (String, String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(Radii.Control),
        color = PaperSurface,
        border = BorderStroke(1.dp, Hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggle() }
                    .padding(Spacing.Md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = InkSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "第 ${q.qid} 题",
                            style = MaterialTheme.typography.titleSmall.copy(fontFamily = FontFamily.Monospace),
                            fontWeight = FontWeight.SemiBold,
                            color = InkPrimary
                        )
                        Text(
                            text = "${q.wrongCount} 错 / ${q.missingCount} 漏 · ${q.halfCount} 半对 · 全对 ${q.correctCount}/${q.attempted}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = InkSecondary
                        )
                        if (q.commonWrongAnswers.isNotEmpty()) {
                            Text(
                                text = "常见错答：" + q.commonWrongAnswers.joinToString("；") { "${it.answer}（${it.count}人）" },
                                style = MaterialTheme.typography.labelSmall,
                                color = InkTertiary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                RateTag(q.weightedLossRate)
            }

            if (expanded) {
                HorizontalDivider(color = Hairline)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(PaperBackground)
                        .padding(Spacing.Md),
                    verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
                ) {
                    if (q.standardAnswer.isNotBlank() || q.keySteps.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(Radii.Control),
                            color = PaperSurface,
                            border = BorderStroke(1.dp, Hairline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(Spacing.Sm),
                                verticalArrangement = Arrangement.spacedBy(Spacing.Xs)
                            ) {
                                if (q.standardAnswer.isNotBlank()) {
                                    Text("标准答案：${q.standardAnswer}", style = MaterialTheme.typography.bodySmall, color = InkPrimary)
                                }
                                if (q.keySteps.isNotBlank()) {
                                    Text("关键步骤：${q.keySteps}", style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                                }
                            }
                        }
                    }

                    QuestionStudentChipGroup("判错", q.wrongStudents, RedPenSoft, RedPen, q.qid, onOpenStudent, onOpenPreview)
                    QuestionStudentChipGroup("漏做", q.missingStudents, BadgeBackground, InkSecondary, q.qid, onOpenStudent, onOpenPreview)
                    QuestionStudentChipGroup("半对", q.halfStudents, StatusLateBg, StatusLateInk, q.qid, onOpenStudent, onOpenPreview)

                    if (q.wrongStudents.isEmpty() && q.missingStudents.isEmpty() && q.halfStudents.isEmpty()) {
                        Text("本题全员作答正确。", style = MaterialTheme.typography.bodySmall, color = InkTertiary)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestionStudentChipGroup(
    label: String,
    students: List<GraderAnalyticsQuestionStudent>,
    bg: Color,
    fg: Color,
    qid: String,
    onOpenStudent: (String) -> Unit,
    onOpenPreview: (String, String) -> Unit
) {
    if (students.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
        Text("$label（${students.size}）", style = MaterialTheme.typography.labelSmall, color = InkSecondary)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.Xs)
        ) {
            students.forEach { s ->
                Surface(
                    shape = RoundedCornerShape(Radii.Chip),
                    color = bg,
                    border = BorderStroke(1.dp, fg.copy(alpha = 0.25f)),
                    modifier = Modifier.clickable {
                        if (s.previewUrl.isNotBlank()) {
                            onOpenPreview(s.previewUrl, "${s.studentName} · 第 $qid 题（$label）")
                        } else {
                            onOpenStudent(s.studentId)
                        }
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = Spacing.Sm, vertical = Spacing.Xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.Xs)
                    ) {
                        Text(s.studentName, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, color = InkPrimary)
                        if (s.studentAnswer.isNotBlank()) {
                            Text(
                                s.studentAnswer.take(16),
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = InkSecondary
                            )
                        }
                        if (s.previewUrl.isNotBlank()) {
                            Icon(Icons.Default.Image, contentDescription = "查看批注图", tint = InkTertiary, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScoreDistributionCard(
    scoreDist: Map<String, Int>,
    unsubmittedNames: List<String>
) {
    val buckets = listOf(
        "90-100" to "90–100 分",
        "80-89" to "80–89 分",
        "70-79" to "70–79 分",
        "60-69" to "60–69 分",
        "<60" to "60 分以下"
    )
    val values = buckets.map { scoreDist[it.first] ?: 0 }
    val maxVal = values.maxOrNull()?.coerceAtLeast(1) ?: 1
    val total = values.sum()

    Surface(
        shape = RoundedCornerShape(Radii.Card),
        color = PaperSurface,
        border = BorderStroke(1.dp, Hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(Spacing.Md),
            verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("得分分布与提交情况", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = InkPrimary)
                Text("共 $total 份", style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"), color = InkTertiary)
            }

            buckets.forEachIndexed { idx, (key, label) ->
                val v = values[idx]
                val fraction = (v.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
                val sharePct = if (total > 0) ((v * 100.0) / total).roundToInt() else 0
                val barColor = when {
                    key == "<60" && v > 0 -> RedPen
                    v > 0 && v == maxVal -> InkPrimary
                    else -> InkTertiary
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                        color = InkSecondary,
                        modifier = Modifier.width(68.dp)
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(Spacing.Sm)
                            .clip(RoundedCornerShape(Radii.Chip))
                            .background(PaperSunken)
                    ) {
                        if (fraction > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fraction)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(Radii.Chip))
                                    .background(barColor)
                            )
                        }
                    }
                    Text(
                        text = "$v 人 · $sharePct%",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontFeatureSettings = "tnum"
                        ),
                        color = InkPrimary,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(72.dp)
                    )
                }
            }

            if (unsubmittedNames.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(Radii.Control),
                    color = PaperBackground,
                    border = BorderStroke(1.dp, Hairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "未交学生（${unsubmittedNames.size} 人）：${unsubmittedNames.joinToString("、")}",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary,
                        modifier = Modifier.padding(Spacing.Sm)
                    )
                }
            }
        }
    }
}

@Composable
private fun AiDiagnosisCard(
    aiReport: GraderAiReport?,
    isRunning: Boolean,
    onRun: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(Radii.Card),
        color = PaperSurface,
        border = BorderStroke(1.dp, Hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(Spacing.Md),
            verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "AI 重难点归因与讲评建议",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = InkPrimary,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = onRun,
                    enabled = !isRunning,
                    colors = ButtonDefaults.buttonColors(containerColor = InkPrimary, contentColor = InkOnDark),
                    contentPadding = PaddingValues(horizontal = Spacing.Md, vertical = 0.dp),
                    modifier = Modifier.height(Sizes.CompactControlHeight)
                ) {
                    if (isRunning) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = InkOnDark)
                    } else {
                        Text(if (aiReport != null) "重新生成" else "生成诊断", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            if (aiReport == null || !aiReport.hasContent) {
                Text(
                    text = "按需生成结构化重难点归因与课堂讲评建议，结果自动缓存，不重复消耗 Token。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkTertiary
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(Radii.Control),
                    color = PaperBackground,
                    border = BorderStroke(1.dp, Hairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(Spacing.Md),
                        verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = listOf(aiReport.updatedText, aiReport.model).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = InkTertiary
                            )
                            if (aiReport.stale) {
                                AnalyticsTag("有新数据，建议刷新", StatusLateBg, StatusLateInk)
                            }
                        }
                        if (aiReport.overview.isNotBlank()) {
                            Text("学情总览：${aiReport.overview}", style = MaterialTheme.typography.bodySmall, color = InkPrimary)
                        }
                        if (aiReport.keyDifficulties.isNotEmpty()) {
                            Text("高频错题共性错因", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = InkPrimary)
                            aiReport.keyDifficulties.forEach { d ->
                                Surface(
                                    shape = RoundedCornerShape(Radii.Chip),
                                    color = PaperSurface,
                                    border = BorderStroke(1.dp, Hairline),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(Spacing.Sm),
                                        verticalArrangement = Arrangement.spacedBy(Spacing.Xs)
                                    ) {
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(
                                                "第 ${d.qid} 题" + if (d.title.isNotBlank()) " · ${d.title}" else "",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = InkPrimary
                                            )
                                            if (d.lossRate.isNotBlank()) {
                                                AnalyticsTag("失分 ${d.lossRate}", RedPenSoft, RedPen)
                                            }
                                        }
                                        if (d.commonMistakes.isNotBlank()) {
                                            Text("典型错答：${d.commonMistakes}", style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                                        }
                                        if (d.rootCauses.isNotBlank()) {
                                            Text("共性错因：${d.rootCauses}", style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                                        }
                                        if (d.teachingTip.isNotBlank()) {
                                            Text("讲评切入点：${d.teachingTip}", style = MaterialTheme.typography.bodySmall, color = InkPrimary)
                                        }
                                    }
                                }
                            }
                        }
                        if (aiReport.mustExplain.isNotBlank() || aiReport.briefMention.isNotBlank() || aiReport.pacingTip.isNotBlank()) {
                            Text("课堂讲评分级建议", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = InkPrimary)
                            if (aiReport.mustExplain.isNotBlank()) {
                                Text("必讲重难点：${aiReport.mustExplain}", style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                            }
                            if (aiReport.briefMention.isNotBlank()) {
                                Text("略讲点拨：${aiReport.briefMention}", style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                            }
                            if (aiReport.pacingTip.isNotBlank()) {
                                Text("节奏建议：${aiReport.pacingTip}", style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                            }
                        }
                        if (aiReport.studentTiers.isNotEmpty()) {
                            Text("重点关注学生分层", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = InkPrimary)
                            aiReport.studentTiers.forEach { t ->
                                Text(
                                    text = "${t.label}：${t.students.joinToString("、").ifBlank { "暂无" }}" +
                                        (if (t.focus.isNotBlank()) " · 卡点：${t.focus}" else "") +
                                        (if (t.action.isNotBlank()) " · 建议：${t.action}" else ""),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSecondary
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
private fun AnalyticsMetricCell(label: String, value: String, color: Color) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = InkTertiary)
        Text(
            text = value,
            style = NumericStyle.copy(fontWeight = FontWeight.SemiBold),
            color = color
        )
    }
}

@Composable
private fun AnalyticsSectionHeader(title: String, subtitle: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = Spacing.Xs),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = InkPrimary)
        if (subtitle.isNotBlank()) {
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = InkTertiary)
        }
    }
}

@Composable
private fun AnalyticsEmptyCard(message: String) {
    Surface(
        shape = RoundedCornerShape(Radii.Card),
        color = PaperSurface,
        border = BorderStroke(1.dp, Hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = InkSecondary,
            modifier = Modifier.padding(Spacing.Lg)
        )
    }
}

@Composable
private fun RateTag(rate: Double) {
    val (bg, fg) = when {
        rate >= 50.0 -> RedPenSoft to RedPen
        rate >= 25.0 -> StatusLateBg to StatusLateInk
        rate > 0.0 -> StatusLeaveReplayBg to StatusLeaveReplayInk
        else -> BadgeBackground to InkSecondary
    }
    AnalyticsTag("${formatScore(rate)}%", bg, fg)
}

@Composable
private fun AnalyticsTag(text: String, bg: Color, fg: Color) {
    Surface(
        shape = RoundedCornerShape(Radii.Chip),
        color = bg
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Medium,
            color = fg,
            modifier = Modifier.padding(horizontal = Spacing.Sm, vertical = 2.dp)
        )
    }
}

private fun formatScore(v: Double): String {
    return if (v % 1.0 == 0.0) v.toInt().toString() else String.format("%.1f", v)
}
