package com.jf.checkin.ui.grader

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jf.checkin.data.model.GraderHomework
import com.jf.checkin.data.model.GraderJobStatus
import com.jf.checkin.data.model.GraderPreviewPage
import com.jf.checkin.ui.theme.BadgeBackground
import com.jf.checkin.ui.theme.Danger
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

private data class LightboxRequest(
    val pages: List<GraderPreviewPage>,
    val startIdx: Int,
    val studentName: String
)

private data class CommitPromptState(
    val title: String,
    val message: String,
    val studentId: String = "",
    val studentName: String = "",
    val greenOnly: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GraderScreen(
    viewModel: GraderViewModel,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()

    var showLoginDialog by remember { mutableStateOf(false) }
    var showAiwenAuthDialog by remember { mutableStateOf(false) }
    var showWatcherDialog by remember { mutableStateOf(false) }
    var showBatchConfirmDialog by remember { mutableStateOf(false) }
    var showIgnoreConfirmDialog by remember { mutableStateOf(false) }
    var showIgnoredDialog by remember { mutableStateOf(false) }
    var commitPrompt by remember { mutableStateOf<CommitPromptState?>(null) }
    var lightboxRequest by remember { mutableStateOf<LightboxRequest?>(null) }

    val answerUploadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.uploadAnswerUri(uri)
    }

    LaunchedEffect(Unit) {
        viewModel.onScreenOpened()
    }

    LaunchedEffect(state.toastMessage) {
        val msg = state.toastMessage
        if (!msg.isNullOrEmpty()) {
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            viewModel.consumeToast()
        }
    }

    val inAnalytics = state.showAnalytics
    val inDetail = !inAnalytics && state.selectedHomework != null
    BackHandler(enabled = inAnalytics || inDetail || state.multiSelectMode) {
        when {
            inAnalytics -> viewModel.closeAnalytics()
            inDetail -> viewModel.closeHomeworkDetail()
            state.multiSelectMode -> viewModel.toggleMultiSelectMode()
        }
    }

    val visibleHomeworks = remember(state.homeworks, state.searchQuery, state.courseFilter) {
        val q = state.searchQuery.trim().lowercase()
        state.homeworks.filter { hw ->
            val matchCourse = state.courseFilter.isBlank() || hw.courseCode == state.courseFilter
            val matchQ = q.isBlank() ||
                hw.title.lowercase().contains(q) ||
                hw.groupName.lowercase().contains(q) ||
                hw.topic.lowercase().contains(q)
            matchCourse && matchQ
        }
    }

    val selectedBatchList = remember(state.homeworks, state.multiSelectedIds) {
        state.homeworks.filter { it.zuoyeId in state.multiSelectedIds }
    }

    Scaffold(
        containerColor = PaperBackground,
        topBar = {
            Column(modifier = Modifier.background(PaperSurface)) {
                TopAppBar(
                    title = {
                        Column(
                            modifier = Modifier.clickable(enabled = !inDetail && !inAnalytics && state.isConnected) {
                                showAiwenAuthDialog = true
                            }
                        ) {
                            Text(
                                text = when {
                                    inAnalytics -> "学情与错题分析"
                                    inDetail -> state.selectedHomework?.title.orEmpty()
                                    else -> "AI 作业批改"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = InkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val sub = when {
                                inAnalytics -> "按最新作答统计"
                                inDetail -> state.selectedHomework?.groupName.orEmpty()
                                state.isConnected -> {
                                    val who = state.user?.displayName.orEmpty()
                                    val awy = if (state.auth.loggedIn) {
                                        "爱问云·${state.auth.teacherName.ifBlank { state.auth.username.ifBlank { "已连" } }}"
                                    } else {
                                        "爱问云未登录"
                                    }
                                    listOf(who, awy).filter { it.isNotBlank() }.joinToString(" · ")
                                }
                                else -> "连接云端批改工作台"
                            }
                            if (sub.isNotBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.Xs)
                                ) {
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (!inDetail && !inAnalytics && state.isConnected && !state.auth.loggedIn) RedPen else InkSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (!inDetail && !inAnalytics && state.isConnected) {
                                        Icon(
                                            imageVector = Icons.Default.SwapHoriz,
                                            contentDescription = "切换爱问云账号",
                                            tint = InkTertiary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = {
                            when {
                                inAnalytics -> viewModel.closeAnalytics()
                                inDetail -> viewModel.closeHomeworkDetail()
                                else -> onNavigateBack()
                            }
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = InkPrimary)
                        }
                    },
                    actions = {
                        if (inAnalytics && state.isConnected) {
                            IconButton(onClick = { viewModel.refreshAnalyticsOverview(forceRefresh = true) }) {
                                Icon(Icons.Default.Refresh, contentDescription = "同步学情数据", tint = InkSecondary)
                            }
                        }
                        if (state.isConnected && !inDetail && !inAnalytics) {
                            IconButton(onClick = { viewModel.openAnalytics() }) {
                                Icon(
                                    imageVector = Icons.Default.BarChart,
                                    contentDescription = "学情与错题分析",
                                    tint = InkSecondary
                                )
                            }
                            IconButton(onClick = {
                                showWatcherDialog = true
                                viewModel.refreshWatcher()
                            }) {
                                Icon(
                                    imageVector = Icons.Default.Schedule,
                                    contentDescription = "自动巡检",
                                    tint = if (state.watcher.config.enabled) StatusLeaveReplayInk else InkSecondary
                                )
                            }
                            IconButton(
                                onClick = {
                                    answerUploadLauncher.launch(
                                        arrayOf("application/pdf", "image/*", "application/vnd.openxmlformats-officedocument.wordprocessingml.document")
                                    )
                                },
                                enabled = !state.isUploadingAnswer
                            ) {
                                Icon(Icons.Default.UploadFile, contentDescription = "上传答案", tint = InkSecondary)
                            }
                            IconButton(onClick = { viewModel.refreshHomeworks(forceRefresh = true) }) {
                                Icon(Icons.Default.Refresh, contentDescription = "刷新作业", tint = InkSecondary)
                            }
                        }
                        if (inDetail) {
                            IconButton(onClick = {
                                viewModel.openAnalytics(state.selectedHomework?.zuoyeId)
                            }) {
                                Icon(Icons.Default.BarChart, contentDescription = "本班错题分析", tint = InkSecondary)
                            }
                            IconButton(onClick = {
                                state.selectedHomework?.let {
                                    viewModel.loadReview(it.zuoyeId, preserveFilter = true, preserveDirty = false)
                                    viewModel.refreshHomeworks(forceRefresh = true, silent = true)
                                }
                            }) {
                                Icon(Icons.Default.Refresh, contentDescription = "刷新草稿", tint = InkSecondary)
                            }
                        }
                        IconButton(onClick = { showLoginDialog = true }) {
                            Icon(
                                imageVector = Icons.Default.AccountCircle,
                                contentDescription = "工作台服务器连接与账号",
                                tint = if (state.isConnected) InkSecondary else RedPen
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = PaperSurface)
                )
                HorizontalDivider(color = Hairline)
            }
        },
        bottomBar = {
            if (!inDetail && !inAnalytics && state.isConnected && state.multiSelectMode) {
                BatchSelectionBottomBar(
                    selectedCount = selectedBatchList.size,
                    totalPending = selectedBatchList.sumOf { it.ungraded },
                    autoCommitEach = state.autoCommitEach,
                    isBusy = state.isJobRunning,
                    onSelectAllPending = { viewModel.selectAllVisiblePending(visibleHomeworks) },
                    onClear = { viewModel.clearMultiSelection() },
                    onToggleAutoCommit = { viewModel.toggleAutoCommitEach() },
                    onStartBatch = { showBatchConfirmDialog = true },
                    onIgnoreSelected = { showIgnoreConfirmDialog = true }
                )
            }
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(PaperBackground)
                .padding(paddingValues)
        ) {
            when {
                state.needsLogin || !state.isConnected -> {
                    GraderWelcomeConnectCard(
                        serverUrl = state.serverUrl,
                        isInitializing = state.isInitializing,
                        errorText = state.homeworksError,
                        onOpenLogin = { showLoginDialog = true },
                        onRetry = { viewModel.bootstrapWorkspace() }
                    )
                }

                inAnalytics -> {
                    GraderAnalyticsView(
                        state = state,
                        viewModel = viewModel,
                        onOpenImagePreview = { pages, startIdx, name ->
                            lightboxRequest = LightboxRequest(pages, startIdx, name)
                        }
                    )
                }

                inDetail -> {
                    GraderDetailView(
                        state = state,
                        viewModel = viewModel,
                        onRequestCommit = { prompt -> commitPrompt = prompt },
                        onOpenLightbox = { pages, startIdx, name ->
                            lightboxRequest = LightboxRequest(pages, startIdx, name)
                        },
                        onSelectNextPending = { nextHw -> viewModel.selectHomework(nextHw) }
                    )
                }

                else -> {
                    GraderHomeworkListView(
                        state = state,
                        visibleHomeworks = visibleHomeworks,
                        viewModel = viewModel,
                        onOpenAiwenAuth = { showAiwenAuthDialog = true },
                        onOpenHomeworkById = { zid ->
                            state.homeworks.find { it.zuoyeId == zid }?.let { viewModel.selectHomework(it) }
                        },
                        onOpenIgnored = {
                            showIgnoredDialog = true
                            viewModel.loadIgnoredHomeworks()
                        }
                    )
                }
            }
        }
    }

    if (showLoginDialog) {
        GraderLoginDialog(
            initialServerUrl = state.serverUrl,
            initialUsername = state.savedUsername,
            isLoggingIn = state.isLoggingIn,
            isConnected = state.isConnected,
            onDismiss = { showLoginDialog = false },
            onLogin = { url, user, pass ->
                viewModel.loginToServer(url, user, pass)
                showLoginDialog = false
            },
            onLogout = { viewModel.logoutFromServer() }
        )
    }

    if (showAiwenAuthDialog) {
        GraderAiwenAuthDialog(
            authStatus = state.auth,
            hasLocalCreds = state.hasLocalAiwenCreds,
            isSyncing = state.isSyncingAiwenAuth,
            onDismiss = { showAiwenAuthDialog = false },
            onSyncLocal = { dev -> viewModel.syncLocalAiwenAccountToServer(dev) },
            onManualLogin = { u, p, dev -> viewModel.loginAiwenOnServer(u, p, dev) },
            onSwitchDevice = { dev -> viewModel.switchAiwenDeviceOnServer(dev) },
            onLogoutAiwen = { viewModel.logoutAiwenOnServer() }
        )
    }

    if (showWatcherDialog) {
        GraderWatcherDialog(
            snapshot = state.watcher,
            isUpdating = state.isUpdatingWatcher,
            isTestingWebhook = state.isTestingWebhook,
            isBindingTg = state.isBindingTg,
            isTestingTg = state.isTestingTg,
            onDismiss = { showWatcherDialog = false },
            onRefresh = { viewModel.refreshWatcher() },
            onSave = { cfg -> viewModel.saveWatcherConfig(cfg) },
            onRunNow = { dry -> viewModel.runWatcherNow(dry) },
            onTestWebhook = { url -> viewModel.testWatcherWebhook(url) },
            onBindTg = {
                viewModel.startTgDeepLinkBind { url ->
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    } catch (_: Exception) {
                        Toast.makeText(context, "未找到可打开 Telegram 链接的应用", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onTestTg = { viewModel.testTgBinding() },
            onUnbindTg = { viewModel.unbindTg() }
        )
    }

    if (showBatchConfirmDialog && selectedBatchList.isNotEmpty()) {
        GraderBatchConfirmDialog(
            selectedList = selectedBatchList,
            autoCommitEach = state.autoCommitEach,
            autoCommitLights = state.autoCommitLights,
            onDismiss = { showBatchConfirmDialog = false },
            onConfirm = { viewModel.startBatchRun(selectedBatchList) }
        )
    }

    if (showIgnoreConfirmDialog && selectedBatchList.isNotEmpty()) {
        GraderIgnoreConfirmDialog(
            selectedList = selectedBatchList,
            onDismiss = { showIgnoreConfirmDialog = false },
            onConfirm = { viewModel.ignoreHomeworks(selectedBatchList) }
        )
    }

    if (showIgnoredDialog) {
        GraderIgnoredHomeworksDialog(
            items = state.ignoredHomeworks,
            isLoading = state.isLoadingIgnored,
            onDismiss = { showIgnoredDialog = false },
            onRestoreOne = { zid -> viewModel.restoreIgnoredHomeworks(zuoyeIds = listOf(zid)) },
            onRestoreAll = { viewModel.restoreIgnoredHomeworks(clearAll = true) }
        )
    }

    commitPrompt?.let { cp ->
        GraderConfirmDialog(
            title = cp.title,
            message = cp.message,
            confirmText = if (state.dirtyEdits.isNotEmpty()) "保存并提交" else "确认提交",
            onDismiss = { commitPrompt = null },
            onConfirm = {
                viewModel.commitStudents(
                    studentId = cp.studentId,
                    studentName = cp.studentName,
                    filterGreenOnly = cp.greenOnly
                )
            }
        )
    }

    lightboxRequest?.let { lb ->
        GraderImageLightbox(
            pages = lb.pages,
            initialIndex = lb.startIdx,
            studentName = lb.studentName,
            resolveUrl = { viewModel.resolveWorkfileUrl(it) },
            bearerToken = viewModel.bearerToken(),
            onDismiss = { lightboxRequest = null }
        )
    }
}

@Composable
private fun GraderWelcomeConnectCard(
    serverUrl: String,
    isInitializing: Boolean,
    errorText: String?,
    onOpenLogin: () -> Unit,
    onRetry: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(Spacing.Xl),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(Radii.Card),
            color = PaperSurface,
            border = BorderStroke(1.dp, Hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(Spacing.Xxl),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.Md)
            ) {
                Surface(
                    shape = RoundedCornerShape(Radii.Control),
                    color = RedPenSoft,
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.EditNote,
                            contentDescription = null,
                            tint = RedPen,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                Text(
                    text = "爱问云 AI 批改工作台",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = InkPrimary
                )
                Text(
                    text = "连接云端批改服务，随时发起批量判卷、查看红笔预演并复核落库。",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary
                )
                if (!errorText.isNullOrBlank()) {
                    Text(errorText, style = MaterialTheme.typography.bodySmall, color = Danger)
                }
                if (isInitializing) {
                    CircularProgressIndicator(color = InkPrimary, strokeWidth = 2.dp)
                } else {
                    Button(
                        onClick = onOpenLogin,
                        colors = ButtonDefaults.buttonColors(containerColor = InkPrimary, contentColor = InkOnDark),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(Sizes.ControlHeight)
                    ) {
                        Text(if (serverUrl.isBlank()) "配置并登录工作台" else "重新登录 / 修改服务器")
                    }
                    if (serverUrl.isNotBlank()) {
                        OutlinedButton(
                            onClick = onRetry,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(Sizes.ControlHeight)
                        ) {
                            Text("重试连接", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GraderHomeworkListView(
    state: GraderUiState,
    visibleHomeworks: List<GraderHomework>,
    viewModel: GraderViewModel,
    onOpenAiwenAuth: () -> Unit,
    onOpenHomeworkById: (String) -> Unit,
    onOpenIgnored: () -> Unit
) {
    val grouped = remember(visibleHomeworks, state.groupMode) {
        if (state.groupMode == "task") {
            visibleHomeworks.groupBy { hw ->
                listOf(hw.courseLabel, hw.handoutTrackLabel, hw.title).filter { it.isNotBlank() }.joinToString(" · ")
                    .ifBlank { hw.title }
            }
        } else {
            visibleHomeworks.groupBy { hw -> hw.groupName.ifBlank { "未命名班级" } }
        }
    }

    val courses = remember(state.homeworks) {
        state.homeworks.mapNotNull { hw ->
            if (hw.courseCode.isBlank()) null else hw.courseCode to hw.courseLabel.ifBlank { hw.courseCode }
        }.distinctBy { it.first }
    }

    LazyColumn(
        contentPadding = PaddingValues(Spacing.Lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.Md),
        modifier = Modifier.fillMaxSize()
    ) {
        // 爱问云未登录提醒条
        if (!state.auth.loggedIn) {
            item(key = "awy-auth-banner") {
                Surface(
                    shape = RoundedCornerShape(Radii.Card),
                    color = RedPenSoft,
                    border = BorderStroke(1.dp, RedPen.copy(alpha = 0.28f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(Spacing.Md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.CloudOff, contentDescription = null, tint = RedPen, modifier = Modifier.size(20.dp))
                            Column {
                                Text(
                                    text = "云端爱问云尚未登录",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = RedPen,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (state.hasLocalAiwenCreds) "可一键同步本机已保存的爱问云账密" else "登录爱问云教师账号以拉取待批作业",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkSecondary
                                )
                            }
                        }
                        Button(
                            onClick = onOpenAiwenAuth,
                            colors = ButtonDefaults.buttonColors(containerColor = InkPrimary, contentColor = InkOnDark),
                            contentPadding = PaddingValues(horizontal = Spacing.Md, vertical = Spacing.Xs),
                            modifier = Modifier.height(Sizes.CompactControlHeight)
                        ) {
                            Text("去登录", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }

        // 运行中任务进度条（支持跨页恢复）
        state.activeJob?.let { job ->
            item(key = "active-job-card") {
                ActiveJobBanner(
                    job = job,
                    title = state.jobTitle,
                    logs = state.jobLogs,
                    logsExpanded = state.logsExpanded,
                    onToggleLogs = { viewModel.toggleLogsExpanded() },
                    onCancel = { viewModel.cancelActiveJob() },
                    onOpenQueueHomework = onOpenHomeworkById
                )
            }
        }

        // 筛选与分组工具区
        item(key = "filters") {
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
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                            SmallToggleChip("按班级", state.groupMode == "class") { viewModel.setGroupMode("class") }
                            SmallToggleChip("按同套作业", state.groupMode == "task") { viewModel.setGroupMode("task") }
                        }
                        SmallToggleChip(
                            text = if (state.multiSelectMode) "退出多选" else "多选批量",
                            selected = state.multiSelectMode,
                            onClick = { viewModel.toggleMultiSelectMode() }
                        )
                    }

                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = { viewModel.setSearchQuery(it) },
                        placeholder = { Text("搜索班级或作业") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        trailingIcon = {
                            if (state.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { viewModel.setSearchQuery("") }) {
                                    Icon(Icons.Default.Close, contentDescription = "清空", modifier = Modifier.size(16.dp))
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                        val dayOpts = listOf(14 to "近 14 天", 30 to "近 30 天", 90 to "近 90 天", 180 to "近 180 天", 0 to "全部")
                        items(dayOpts) { (d, lbl) ->
                            FilterChip(
                                selected = state.lookbackDays == d,
                                onClick = { viewModel.setLookbackDays(d) },
                                label = { Text(lbl, style = MaterialTheme.typography.labelMedium) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = state.includeAllHomeworks,
                                onClick = { viewModel.setIncludeAllHomeworks(!state.includeAllHomeworks) },
                                label = { Text("含已批完", style = MaterialTheme.typography.labelMedium) }
                            )
                        }
                    }

                    if (courses.size > 1) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                            item {
                                SmallToggleChip("全部课程", state.courseFilter.isBlank()) { viewModel.setCourseFilter("") }
                            }
                            items(courses) { (code, label) ->
                                SmallToggleChip(label, state.courseFilter == code) { viewModel.setCourseFilter(code) }
                            }
                        }
                    }
                }
            }
        }

        if (state.isLoadingHomeworks && visibleHomeworks.isEmpty()) {
            item(key = "loading-hw") {
                Box(modifier = Modifier.fillMaxWidth().padding(Spacing.Xxl), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                        CircularProgressIndicator(color = InkPrimary, strokeWidth = 2.dp)
                        Text("正在拉取作业列表…", style = MaterialTheme.typography.bodySmall, color = InkSecondary)
                    }
                }
            }
        } else if (visibleHomeworks.isEmpty()) {
            item(key = "empty-hw") {
                Surface(
                    shape = RoundedCornerShape(Radii.Card),
                    color = PaperSurface,
                    border = BorderStroke(1.dp, Hairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(Spacing.Xxl),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = StatusLeaveReplayInk, modifier = Modifier.size(32.dp))
                        Text(
                            text = if (state.includeAllHomeworks) "当前时间范围暂无作业" else "当前时间范围暂无待批作业",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkPrimary
                        )
                        if (!state.includeAllHomeworks) {
                            TextButton(onClick = { viewModel.setLookbackDays(180) }) {
                                Text("扩大到近 180 天查看", color = InkPrimary)
                            }
                        }
                    }
                }
            }
        } else {
            grouped.forEach { (groupHeader, list) ->
                item(key = "grp-$groupHeader") {
                    val grpPending = list.sumOf { it.ungraded }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = Spacing.Sm),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = groupHeader,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = InkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (grpPending > 0) {
                            Text(
                                text = "待批 $grpPending 人",
                                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                                color = RedPen,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                items(list, key = { it.zuoyeId }) { hw ->
                    val checked = hw.zuoyeId in state.multiSelectedIds
                    val matchedKey = viewModel.findMatchedLearnedKey(hw, state.learnedKeys)
                    HomeworkRowCard(
                        hw = hw,
                        multiSelectMode = state.multiSelectMode,
                        checked = checked,
                        matchedKeyTitle = matchedKey?.title.orEmpty(),
                        onClick = {
                            if (state.multiSelectMode) {
                                viewModel.toggleMultiSelectHomework(hw.zuoyeId)
                            } else {
                                viewModel.selectHomework(hw)
                            }
                        }
                    )
                }
            }
        }

        if (state.ignoredCount > 0) {
            item(key = "ignored-footer-bar") {
                Surface(
                    shape = RoundedCornerShape(Radii.Control),
                    color = PaperSurface,
                    border = BorderStroke(1.dp, Hairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.Md, vertical = Spacing.Sm),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "已永久忽略 ${state.ignoredCount} 份作业",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = InkTertiary
                        )
                        TextButton(onClick = onOpenIgnored) {
                            Text("管理", style = MaterialTheme.typography.labelMedium, color = InkPrimary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeworkRowCard(
    hw: GraderHomework,
    multiSelectMode: Boolean,
    checked: Boolean,
    matchedKeyTitle: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(Radii.Card),
        color = PaperSurface,
        border = BorderStroke(
            width = 1.dp,
            color = if (checked) InkPrimary else Hairline
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.Md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)
        ) {
            if (multiSelectMode) {
                Checkbox(checked = checked, onCheckedChange = { onClick() })
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                Text(
                    text = hw.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = InkPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = listOf(hw.groupName, hw.handoutTrackLabel, hw.createTimeText)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = InkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Sm), verticalAlignment = Alignment.CenterVertically) {
                    if (matchedKeyTitle.isNotBlank()) {
                        SmallPill("答案就绪", StatusLeaveReplayBg, StatusLeaveReplayInk)
                    }
                    if (hw.hasDrafts) {
                        SmallPill(
                            text = if (hw.draftAllCommitted) "已提交留档" else "有本地草稿",
                            bg = if (hw.draftAllCommitted) BadgeBackground else StatusLateBg,
                            fg = if (hw.draftAllCommitted) InkSecondary else StatusLateInk
                        )
                    }
                    if (hw.ungradedRevision > 0) {
                        SmallPill("含订正 ${hw.ungradedRevision}", StatusLateBg, StatusLateInk)
                    }
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                if (hw.ungraded > 0) {
                    Text(
                        text = "${hw.ungraded}",
                        style = NumericStyle.copy(
                            fontSize = MaterialTheme.typography.titleLarge.fontSize,
                            lineHeight = MaterialTheme.typography.titleLarge.lineHeight,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = RedPen
                    )
                    Text("待批", style = MaterialTheme.typography.labelSmall, color = InkTertiary)
                } else {
                    Text(
                        text = "已批完",
                        style = MaterialTheme.typography.labelMedium,
                        color = StatusLeaveReplayInk,
                        fontWeight = FontWeight.Medium
                    )
                }
                Text(
                    text = "${hw.submitted}/${hw.total}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = InkTertiary
                )
            }
        }
    }
}

@Composable
private fun BatchSelectionBottomBar(
    selectedCount: Int,
    totalPending: Int,
    autoCommitEach: Boolean,
    isBusy: Boolean,
    onSelectAllPending: () -> Unit,
    onClear: () -> Unit,
    onToggleAutoCommit: () -> Unit,
    onStartBatch: () -> Unit,
    onIgnoreSelected: () -> Unit
) {
    Surface(
        color = PaperSurface,
        border = BorderStroke(1.dp, Hairline),
        shadowElevation = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.Lg, vertical = Spacing.Sm),
            verticalArrangement = Arrangement.spacedBy(Spacing.Xs)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "已选 $selectedCount 份 · 约 $totalPending 人待批",
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = InkPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Row {
                    TextButton(onClick = onSelectAllPending) {
                        Text("全选待批", color = InkPrimary, style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(onClick = onClear) {
                        Text("清空", color = InkSecondary, style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SmallToggleChip(
                    text = if (autoCommitEach) "改完自动提交·开" else "改完自动提交·关",
                    selected = autoCommitEach,
                    onClick = onToggleAutoCommit
                )
                OutlinedButton(
                    onClick = onIgnoreSelected,
                    enabled = selectedCount > 0 && !isBusy,
                    border = BorderStroke(1.dp, Danger.copy(alpha = 0.45f)),
                    contentPadding = PaddingValues(horizontal = Spacing.Md, vertical = 0.dp),
                    modifier = Modifier.height(Sizes.ControlHeight)
                ) {
                    Text("忽略", color = Danger, style = MaterialTheme.typography.labelMedium)
                }
                Button(
                    onClick = onStartBatch,
                    enabled = selectedCount > 0 && !isBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = InkPrimary, contentColor = InkOnDark),
                    modifier = Modifier
                        .weight(1f)
                        .height(Sizes.ControlHeight)
                ) {
                    Text(
                        if (autoCommitEach) "批量批改并提交 ($selectedCount)" else "批量批改 ($selectedCount)",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GraderDetailView(
    state: GraderUiState,
    viewModel: GraderViewModel,
    onRequestCommit: (CommitPromptState) -> Unit,
    onOpenLightbox: (List<GraderPreviewPage>, Int, String) -> Unit,
    onSelectNextPending: (GraderHomework) -> Unit
) {
    val hw = state.selectedHomework ?: return
    val review = state.review
    val effCards = remember(review, state.dirtyEdits) {
        review?.cards?.map { viewModel.effectiveCard(it) } ?: emptyList()
    }
    val redCnt = effCards.count { it.trafficLight == "red" }
    val yellowCnt = effCards.count { it.trafficLight == "yellow" }
    val greenCnt = effCards.count { it.trafficLight == "green" }
    val auditedCnt = effCards.count { it.isCommitted }
    val skippedCnt = effCards.count { !it.isCommitted && it.skip }
    val pendingCommitCards = effCards.filter { !it.isCommitted && !it.skip }
    val pendingGreenCount = pendingCommitCards.count { it.trafficLight == "green" }
    val allDone = effCards.isNotEmpty() && pendingCommitCards.isEmpty() && auditedCnt > 0 && !state.isJobRunning
    val hasNewOnlinePending = allDone && hw.ungraded > 0
    val archiveCollapsed = hasNewOnlinePending && state.archiveExpandedZid != hw.zuoyeId

    val filteredCards = remember(effCards, state.lightFilter) {
        val order = mapOf("red" to 0, "yellow" to 1, "green" to 2)
        effCards
            .sortedBy { order[it.trafficLight] ?: 2 }
            .filter { state.lightFilter == GraderLightFilter.ALL || it.trafficLight == state.lightFilter.key }
    }

    val selectedKey = state.learnedKeys.find { it.keyId == state.selectedAnswerKeyId }
    var keyMenuExpanded by remember { mutableStateOf(false) }
    var modelMenuExpanded by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(Spacing.Lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.Md),
        modifier = Modifier.fillMaxSize()
    ) {
        // 1. 作业指标与主操作卡片
        item(key = "hw-summary") {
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
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        MetricMini("待批人数", "${hw.ungraded}", if (hw.ungraded > 0) RedPen else StatusLeaveReplayInk)
                        MetricMini("提交率", "${hw.submitted}/${hw.total}", InkPrimary)
                        MetricMini("标准答案", if (selectedKey != null) "${selectedKey.questionCount}题" else "自动", if (selectedKey != null) StatusLeaveReplayInk else InkSecondary)
                        MetricMini("已落库", if (effCards.isNotEmpty()) "$auditedCnt/${effCards.size}" else "0", InkPrimary)
                    }

                    if (hw.assignmentPrompt.isNotBlank() && hw.assignmentPrompt.trim() != hw.title.trim()) {
                        Surface(
                            shape = RoundedCornerShape(Radii.Control),
                            color = PaperBackground,
                            border = BorderStroke(1.dp, Hairline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = hw.assignmentPrompt.trim(),
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSecondary,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(Spacing.Sm)
                            )
                        }
                    }

                    // 改完自动提交 + 灯色胶囊（运行中可实时切换）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                            Text("改完自动提交", style = MaterialTheme.typography.labelMedium, color = InkPrimary)
                            Switch(
                                checked = state.autoCommitEach,
                                onCheckedChange = { viewModel.toggleAutoCommitEach() }
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                            listOf("green" to "绿", "yellow" to "黄", "red" to "红").forEach { (k, lbl) ->
                                SmallToggleChip(
                                    text = lbl,
                                    selected = k in state.autoCommitLights,
                                    onClick = { viewModel.toggleAutoCommitLight(k) }
                                )
                            }
                        }
                    }

                    // 主按钮行（静默墨黑主按钮，克制红笔原则）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)
                    ) {
                        val isIncremental = hw.ungraded > 0 && (hw.draftAllCommitted || allDone)
                        val runBtnText = when {
                            isIncremental && state.autoCommitEach -> "批改新增 ${hw.ungraded} 人并提交"
                            isIncremental -> "批改新增 ${hw.ungraded} 人"
                            state.autoCommitEach -> "开始批改并自动提交"
                            else -> "开始批改"
                        }
                        Button(
                            onClick = { viewModel.startSingleRun() },
                            enabled = !state.isJobRunning,
                            colors = ButtonDefaults.buttonColors(containerColor = InkPrimary, contentColor = InkOnDark),
                            modifier = Modifier
                                .weight(1f)
                                .height(Sizes.ControlHeight)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(Spacing.Xs))
                            Text(runBtnText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (state.isJobRunning) {
                            OutlinedButton(
                                onClick = { viewModel.cancelActiveJob() },
                                border = BorderStroke(1.dp, Danger),
                                modifier = Modifier.height(Sizes.ControlHeight)
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = null, tint = Danger, modifier = Modifier.size(16.dp))
                                Text("取消", color = Danger)
                            }
                        }
                    }

                    // 可折叠高级配置（答案库 / 模型 / 并发 / 补充要求）
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.toggleConfigExpanded() }
                            .padding(top = Spacing.Xs),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "批改配置 · ${selectedKey?.title ?: "自动匹配答案"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = InkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = if (state.configExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = InkSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    if (state.configExpanded) {
                        HorizontalDivider(color = Hairline)
                        Box(modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { keyMenuExpanded = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(Sizes.ControlHeight),
                                shape = RoundedCornerShape(Radii.Control)
                            ) {
                                Text(
                                    text = selectedKey?.let { "答案：${it.title}（${it.questionCount} 题）" } ?: "答案：自动匹配或 AI 自行解题",
                                    color = InkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            DropdownMenu(
                                expanded = keyMenuExpanded,
                                onDismissRequest = { keyMenuExpanded = false },
                                containerColor = PaperSurface,
                                modifier = Modifier.heightIn(max = 320.dp)
                            ) {
                                DropdownMenuItem(
                                    text = { Text("自动匹配或 AI 自行解题", color = InkSecondary) },
                                    onClick = {
                                        keyMenuExpanded = false
                                        viewModel.setSelectedAnswerKey("")
                                    }
                                )
                                state.learnedKeys.forEach { k ->
                                    DropdownMenuItem(
                                        text = { Text("${k.title}（${k.questionCount} 题）", color = InkPrimary) },
                                        onClick = {
                                            keyMenuExpanded = false
                                            viewModel.setSelectedAnswerKey(k.keyId)
                                        }
                                    )
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Sm), modifier = Modifier.fillMaxWidth()) {
                            val curModelLabel = state.models.find { it.id == state.selectedModel }?.label ?: state.selectedModel
                            Box(modifier = Modifier.weight(1f)) {
                                OutlinedButton(
                                    onClick = { if (state.user?.isAdmin == true) modelMenuExpanded = true },
                                    enabled = state.user?.isAdmin == true,
                                    shape = RoundedCornerShape(Radii.Control),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(Sizes.CompactControlHeight)
                                ) {
                                    Text(
                                        text = curModelLabel.ifBlank { "默认模型" },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = InkPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                DropdownMenu(
                                    expanded = modelMenuExpanded,
                                    onDismissRequest = { modelMenuExpanded = false },
                                    containerColor = PaperSurface
                                ) {
                                    state.models.forEach { m ->
                                        DropdownMenuItem(
                                            text = { Text(m.label, color = InkPrimary) },
                                            onClick = {
                                                modelMenuExpanded = false
                                                viewModel.setSelectedModel(m.id)
                                            }
                                        )
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Xs), verticalAlignment = Alignment.CenterVertically) {
                                listOf(1, 2, 3).forEach { c ->
                                    SmallToggleChip("${c}并发", state.concurrency == c) { viewModel.setConcurrency(c) }
                                }
                            }
                        }

                        OutlinedTextField(
                            value = state.extraInstructions,
                            onValueChange = { viewModel.setExtraInstructions(it) },
                            label = { Text("老师补充批改要求（选填）") },
                            placeholder = { Text("例如：第 4 题选做，未做不扣分") },
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // 2. 实时任务进度与可折叠日志
        state.activeJob?.let { job ->
            item(key = "detail-job-banner") {
                ActiveJobBanner(
                    job = job,
                    title = state.jobTitle,
                    logs = state.jobLogs,
                    logsExpanded = state.logsExpanded,
                    onToggleLogs = { viewModel.toggleLogsExpanded() },
                    onCancel = { viewModel.cancelActiveJob() },
                    onOpenQueueHomework = {}
                )
            }
        }

        // 3. 审阅区状态与批量操作工具条
        item(key = "review-toolbar") {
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
                            text = if (hasNewOnlinePending) "上次批改留档（${effCards.size} 人）" else "卷面审阅与提交（${effCards.size} 人）",
                            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = InkPrimary
                        )
                        if (state.dirtyEdits.isNotEmpty()) {
                            SmallPill("未保存 ${state.dirtyEdits.size} 人", StatusLateBg, StatusLateInk)
                        }
                    }

                    if (hasNewOnlinePending) {
                        Surface(
                            shape = RoundedCornerShape(Radii.Control),
                            color = StatusLateBg,
                            border = BorderStroke(1.dp, StatusLateInk.copy(alpha = 0.28f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(Spacing.Sm), verticalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                                Text(
                                    text = "检测到本班有 ${hw.ungraded} 位新提交待批改（上次批改的 $auditedCnt 人已全部落库）。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = StatusLateInk
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                                    OutlinedButton(onClick = { viewModel.toggleArchiveExpanded(hw.zuoyeId) }) {
                                        Text(if (archiveCollapsed) "展开回看留档" else "收起留档", style = MaterialTheme.typography.labelMedium)
                                    }
                                    Button(
                                        onClick = { viewModel.startSingleRun() },
                                        enabled = !state.isJobRunning,
                                        colors = ButtonDefaults.buttonColors(containerColor = InkPrimary, contentColor = InkOnDark)
                                    ) {
                                        Text("批改新增 ${hw.ungraded} 人", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    } else if (allDone) {
                        val nextHw = state.homeworks.find { it.zuoyeId != hw.zuoyeId && it.ungraded > 0 }
                        Surface(
                            shape = RoundedCornerShape(Radii.Control),
                            color = StatusLeaveReplayBg,
                            border = BorderStroke(1.dp, StatusLeaveReplayInk.copy(alpha = 0.28f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(Spacing.Sm),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.CloudDone, contentDescription = null, tint = StatusLeaveReplayInk, modifier = Modifier.size(16.dp))
                                    Text(
                                        text = "本班已全部提交（落库 $auditedCnt 人${if (skippedCnt > 0) "，跳过 $skippedCnt 人" else ""}）",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StatusLeaveReplayInk
                                    )
                                }
                                if (nextHw != null) {
                                    TextButton(onClick = { onSelectNextPending(nextHw) }) {
                                        Text(
                                            "下一份待批",
                                            color = StatusLeaveReplayInk,
                                            fontWeight = FontWeight.SemiBold,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (effCards.isNotEmpty() && !archiveCollapsed) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                            val itemsFilter = listOf(
                                Triple(GraderLightFilter.ALL, "全部", effCards.size),
                                Triple(GraderLightFilter.RED, "红灯", redCnt),
                                Triple(GraderLightFilter.YELLOW, "黄灯", yellowCnt),
                                Triple(GraderLightFilter.GREEN, "绿灯", greenCnt)
                            )
                            items(itemsFilter) { (f, lbl, cnt) ->
                                FilterChip(
                                    selected = state.lightFilter == f,
                                    onClick = { viewModel.setLightFilter(f) },
                                    label = { Text("$lbl $cnt", style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")) }
                                )
                            }
                            if (greenCnt > 0) {
                                item {
                                    FilterChip(
                                        selected = state.collapseGreen,
                                        onClick = { viewModel.toggleCollapseGreen() },
                                        label = { Text(if (state.collapseGreen) "展开绿灯" else "折叠绿灯", style = MaterialTheme.typography.labelMedium) }
                                    )
                                }
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
                            verticalArrangement = Arrangement.spacedBy(Spacing.Xs)
                        ) {
                            OutlinedButton(
                                onClick = { viewModel.savePendingEdits() },
                                enabled = state.dirtyEdits.isNotEmpty() && !state.isSavingReview && !state.isJobRunning
                            ) {
                                Text(
                                    if (state.isSavingReview) "保存中…" else "保存修改 (${state.dirtyEdits.size})",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                            if (pendingGreenCount > 0 && pendingGreenCount < pendingCommitCards.size) {
                                OutlinedButton(
                                    onClick = {
                                        onRequestCommit(
                                            CommitPromptState(
                                                title = "仅提交绿灯学生",
                                                message = "将提交本班 $pendingGreenCount 位绿灯学生，保留红/黄灯待复核。",
                                                greenOnly = true
                                            )
                                        )
                                    },
                                    enabled = !state.isJobRunning
                                ) {
                                    Text("仅交绿灯 ($pendingGreenCount)", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            Button(
                                onClick = {
                                    onRequestCommit(
                                        CommitPromptState(
                                            title = "确认提交本班",
                                            message = "将把本班 ${pendingCommitCards.size} 位待提交学生的批注与分数写入爱问云。"
                                        )
                                    )
                                },
                                enabled = review?.hasDrafts == true && pendingCommitCards.isNotEmpty() && !state.isJobRunning,
                                colors = ButtonDefaults.buttonColors(containerColor = InkPrimary, contentColor = InkOnDark)
                            ) {
                                Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(Spacing.Xs))
                                Text(
                                    if (pendingCommitCards.isEmpty()) "已全部提交" else "提交本班 (${pendingCommitCards.size})",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. 学生审阅卡片列表
        if (state.isLoadingReview && effCards.isEmpty()) {
            item(key = "loading-review") {
                Box(modifier = Modifier.fillMaxWidth().padding(Spacing.Xl), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = InkPrimary, strokeWidth = 2.dp)
                }
            }
        } else if (effCards.isEmpty()) {
            item(key = "no-drafts") {
                Surface(
                    shape = RoundedCornerShape(Radii.Card),
                    color = PaperSurface,
                    border = BorderStroke(1.dp, Hairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "当前作业尚无本地草稿。点击上方「开始批改」生成红笔预演，即可在此逐份核对并提交。",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary,
                        modifier = Modifier.padding(Spacing.Xl)
                    )
                }
            }
        } else if (!archiveCollapsed) {
            items(filteredCards, key = { it.studentId }) { card ->
                val isDirty = card.studentId in state.dirtyEdits
                val isCollapsed = card.studentId in state.collapsedCardSids ||
                    (state.collapseGreen && card.trafficLight == "green" && !isDirty)
                GraderReviewCardItem(
                    card = card,
                    isDirty = isDirty,
                    isCollapsed = isCollapsed,
                    quickComments = review?.quickComments ?: emptyList(),
                    isBusy = state.isJobRunning || state.isSavingReview,
                    resolveUrl = { viewModel.resolveWorkfileUrl(it) },
                    bearerToken = viewModel.bearerToken(),
                    onToggleCollapse = { viewModel.toggleCardCollapsed(card.studentId) },
                    onToggleSkip = { skip -> viewModel.updateCardEdit(card) { it.copy(skip = skip) } },
                    onScoreChange = { sc -> viewModel.updateCardEdit(card) { it.copy(score = sc, scoreManual = true) } },
                    onGradeChange = { g -> viewModel.updateCardEdit(card) { it.copy(grade = g) } },
                    onNeedsRevisionChange = { rev -> viewModel.updateCardEdit(card) { it.copy(needsRevision = rev) } },
                    onCommentChange = { cmt -> viewModel.updateCardEdit(card) { it.copy(comment = cmt) } },
                    onVerdictChange = { qIdx, v -> viewModel.updateQuestionVerdict(card, qIdx, v) },
                    onRotatePage = { pgNo -> viewModel.rotateCardPage(card, pgNo) },
                    onOpenLightbox = onOpenLightbox,
                    onSingleCommit = {
                        onRequestCommit(
                            CommitPromptState(
                                title = "确认单独提交",
                                message = "将把学生「${card.studentName}」的批注与分数写入爱问云。",
                                studentId = card.studentId,
                                studentName = card.studentName
                            )
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun MetricMini(label: String, value: String, color: Color) {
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
private fun ActiveJobBanner(
    job: GraderJobStatus,
    title: String,
    logs: List<String>,
    logsExpanded: Boolean,
    onToggleLogs: () -> Unit,
    onCancel: () -> Unit,
    onOpenQueueHomework: (String) -> Unit
) {
    val isRunning = job.status == "running"
    val dotColor = when {
        isRunning -> StatusLateInk
        job.status == "done" -> StatusLeaveReplayInk
        else -> Danger
    }
    Surface(
        shape = RoundedCornerShape(Radii.Card),
        color = PaperSurface,
        border = BorderStroke(1.dp, if (isRunning) StatusLateInk.copy(alpha = 0.45f) else Hairline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.Md),
            verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.Sm),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(modifier = Modifier.size(Spacing.Sm).clip(CircleShape).background(dotColor))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title.ifBlank { job.currentLabel.ifBlank { "后台任务" } },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = InkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val detail = buildList {
                            add(if (isRunning) "运行中" else job.status)
                            if (job.batchTotal > 0) add("第 ${job.batchIndex}/${job.batchTotal} 份")
                            if (job.totalStudents > 0) add("${job.completedStudents}/${job.totalStudents} 人")
                            if (isRunning && job.currentStudentName.isNotBlank()) add(job.currentStudentName)
                            if (job.autoCommittedCount > 0) add("已交 ${job.autoCommittedCount}")
                            add("${job.elapsedSeconds.toInt()}s")
                        }.joinToString(" · ")
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = InkSecondary
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (isRunning) {
                        TextButton(onClick = onCancel) {
                            Text("取消", color = Danger, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                    IconButton(onClick = onToggleLogs, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = if (logsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = "展开日志",
                            tint = InkSecondary
                        )
                    }
                }
            }

            if (isRunning) {
                val progress = when {
                    job.batchTotal > 0 -> {
                        val done = job.batchQueue.count { it.status == "done" || it.status == "error" }
                        (done.toFloat() / job.batchTotal.coerceAtLeast(1)).coerceIn(0.05f, 0.98f)
                    }
                    job.totalStudents > 0 -> (job.completedStudents.toFloat() / job.totalStudents).coerceIn(0.05f, 0.98f)
                    else -> null
                }
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress },
                        color = InkPrimary,
                        trackColor = PaperSunken,
                        modifier = Modifier.fillMaxWidth().height(Spacing.Xs).clip(RoundedCornerShape(2.dp))
                    )
                } else {
                    LinearProgressIndicator(
                        color = InkPrimary,
                        trackColor = PaperSunken,
                        modifier = Modifier.fillMaxWidth().height(Spacing.Xs).clip(RoundedCornerShape(2.dp))
                    )
                }
            }

            if (logs.isNotEmpty() && !logsExpanded) {
                Text(
                    text = logs.last(),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = InkTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (logsExpanded) {
                if (job.batchQueue.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                        job.batchQueue.forEachIndexed { i, q ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(PaperBackground, RoundedCornerShape(Radii.Chip))
                                    .padding(horizontal = Spacing.Sm, vertical = Spacing.Xs),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${i + 1}. ${q.groupName.ifBlank { q.title }}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)) {
                                    Text(
                                        text = when (q.status) {
                                            "done" -> "完成 ${q.completedStudents}人"
                                            "running" -> "${q.completedStudents}/${q.totalStudents}人"
                                            "error" -> "失败"
                                            "cancelled" -> "已取消"
                                            else -> "排队"
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                        color = when (q.status) {
                                            "done" -> StatusLeaveReplayInk
                                            "running" -> StatusLateInk
                                            "error" -> Danger
                                            else -> InkTertiary
                                        }
                                    )
                                    if (q.status == "done" || (q.status == "running" && q.completedStudents > 0)) {
                                        Text(
                                            text = "查看",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = InkPrimary,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.clickable { onOpenQueueHomework(q.zuoyeId) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (logs.isNotEmpty()) {
                    Text(
                        text = logs.takeLast(30).joinToString("\n"),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = InkOnDark,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(InkPrimary, RoundedCornerShape(Radii.Control))
                            .padding(Spacing.Sm)
                    )
                }
            }
        }
    }
}
