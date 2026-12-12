package com.jf.checkin.ui.aiwen

import android.Manifest
import android.app.DatePickerDialog
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InvertColors
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.jf.checkin.data.remote.AiwenClassroomClient.Lesson
import com.jf.checkin.logic.aiwen.AiwenBoardPdfBuilder.BoardTypeSelection
import com.jf.checkin.logic.aiwen.AiwenBoardPdfBuilder.ExportedBoardPdf
import com.jf.checkin.ui.pdf.PdfInverterActivity
import com.jf.checkin.ui.theme.BadgeBackground
import com.jf.checkin.ui.theme.Danger
import com.jf.checkin.ui.theme.DangerSoft
import com.jf.checkin.ui.theme.Hairline
import com.jf.checkin.ui.theme.InkOnDark
import com.jf.checkin.ui.theme.InkPrimary
import com.jf.checkin.ui.theme.InkSecondary
import com.jf.checkin.ui.theme.InkTertiary
import com.jf.checkin.ui.theme.PaperBackground
import com.jf.checkin.ui.theme.PaperSunken
import com.jf.checkin.ui.theme.PaperSurface
import com.jf.checkin.ui.theme.Radii
import com.jf.checkin.ui.theme.Spacing
import com.jf.checkin.ui.theme.StatusLateBg
import com.jf.checkin.ui.theme.StatusLateInk
import com.jf.checkin.ui.theme.StatusLeaveReplayBg
import com.jf.checkin.ui.theme.StatusLeaveReplayInk
import com.jf.checkin.util.ShareUtil
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DATE_RANGE_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy.MM.dd")
private val LESSON_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd  HH:mm")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiwenScreen(
    viewModel: AiwenViewModel,
    onNavigateBack: () -> Unit,
    onNavigateToSettings: () -> Unit
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current

    var showMoreMenu by remember { mutableStateOf(false) }
    var showDateDialog by remember { mutableStateOf(false) }
    var showUploadConfirmDialog by remember { mutableStateOf(false) }
    var showExportOptionsDialog by remember { mutableStateOf(false) }
    var showEditSaveConfirmDialog by remember { mutableStateOf(false) }
    var createFolderTargetTab by remember { mutableStateOf<AiwenTab?>(null) }
    var pendingStorageAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val storagePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val action = pendingStorageAction
        pendingStorageAction = null
        if (granted) {
            action?.invoke()
        } else {
            Toast.makeText(context, "未授予存储权限，无法保存到下载目录", Toast.LENGTH_LONG).show()
        }
    }

    fun runWithStoragePermission(action: () -> Unit) {
        val needsPermission = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            pendingStorageAction = action
            storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            action()
        }
    }

    val coverPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.selectReplacementCover(uri)
        }
    }

    val miniVideoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.prepareUploadMiniVideo(uri)
        }
    }

    val cloudFilePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.uploadCloudFiles(uris)
        }
    }

    val canNavigateUpInDir = when (state.activeTab) {
        AiwenTab.MINI -> state.miniState.breadcrumbs.size > 1
        AiwenTab.CLOUD -> state.cloudState.breadcrumbs.size > 1
        AiwenTab.HISTORY -> false
    }

    BackHandler(enabled = canNavigateUpInDir && state.busyState == null) {
        viewModel.navigateUpDirectory(state.activeTab)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onScreenResumed()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(state.toastMessage) {
        val msg = state.toastMessage
        if (!msg.isNullOrEmpty()) {
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            viewModel.consumeToast()
        }
    }

    val session = (state.authState as? AiwenAuthState.Ready)?.session
    val isCurrentTabLoading = when (state.activeTab) {
        AiwenTab.HISTORY -> state.isLoadingLessons
        AiwenTab.MINI -> state.miniState.isLoading
        AiwenTab.CLOUD -> state.cloudState.isLoading
    }

    Scaffold(
        containerColor = PaperBackground,
        topBar = {
            Column(modifier = Modifier.background(PaperSurface)) {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = "爱问云课堂",
                                style = MaterialTheme.typography.titleMedium,
                                color = InkPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (session != null) {
                                Text(
                                    text = "${session.teacher} · ${session.org}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = InkTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                if (!viewModel.navigateUpDirectory(state.activeTab)) {
                                    onNavigateBack()
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "返回",
                                tint = InkPrimary
                            )
                        }
                    },
                    actions = {
                        if (session != null) {
                            IconButton(
                                onClick = { viewModel.refreshCurrentTab() },
                                enabled = state.busyState == null && !isCurrentTabLoading
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "刷新",
                                    tint = InkSecondary
                                )
                            }
                        }
                        Box {
                            IconButton(onClick = { showMoreMenu = true }) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "更多",
                                    tint = InkSecondary
                                )
                            }
                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false },
                                containerColor = PaperSurface
                            ) {
                                DropdownMenuItem(
                                    text = { Text("爱问云账号设置", color = InkPrimary) },
                                    leadingIcon = {
                                        Icon(Icons.Default.Settings, contentDescription = null, tint = InkSecondary)
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        onNavigateToSettings()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("重新登录爱问云", color = InkPrimary) },
                                    leadingIcon = {
                                        Icon(Icons.Default.Refresh, contentDescription = null, tint = InkSecondary)
                                    },
                                    onClick = {
                                        showMoreMenu = false
                                        viewModel.retryLogin()
                                    }
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = PaperSurface)
                )

                if (session != null) {
                    val tabs = AiwenTab.entries
                    TabRow(
                        selectedTabIndex = tabs.indexOf(state.activeTab),
                        containerColor = PaperSurface,
                        contentColor = InkPrimary,
                        indicator = { tabPositions ->
                            TabRowDefaults.SecondaryIndicator(
                                modifier = Modifier.tabIndicatorOffset(tabPositions[tabs.indexOf(state.activeTab)]),
                                color = InkPrimary
                            )
                        },
                        divider = { HorizontalDivider(color = Hairline) }
                    ) {
                        tabs.forEach { tab ->
                            val selected = state.activeTab == tab
                            Tab(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                text = {
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) InkPrimary else InkTertiary
                                    )
                                }
                            )
                        }
                    }
                }
            }
        },
        bottomBar = {
            if (session != null) {
                Surface(
                    color = PaperSurface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.navigationBarsPadding()) {
                        HorizontalDivider(color = Hairline, thickness = 1.dp)
                        when (state.activeTab) {
                            AiwenTab.HISTORY -> {
                                val readyCount = state.readySelectedCount
                                val pickedCount = state.selectedLessons.size
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = Spacing.Lg, vertical = Spacing.Md),
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.Md)
                                ) {
                                    OutlinedButton(
                                        onClick = { showUploadConfirmDialog = true },
                                        enabled = state.busyState == null && readyCount > 0,
                                        shape = RoundedCornerShape(Radii.Control),
                                        border = BorderStroke(
                                            1.dp,
                                            if (readyCount > 0) InkPrimary else Hairline
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(46.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CloudUpload,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(Spacing.Xs))
                                        Text(if (readyCount > 0) "上传 ($readyCount)" else "上传")
                                    }
                                    Button(
                                        onClick = { showExportOptionsDialog = true },
                                        enabled = state.busyState == null && pickedCount > 0,
                                        shape = RoundedCornerShape(Radii.Control),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(46.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PictureAsPdf,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(Spacing.Xs))
                                        Text(if (pickedCount > 0) "导出板书 ($pickedCount)" else "导出板书")
                                    }
                                }
                            }

                            AiwenTab.MINI -> {
                                val hasDir = !state.miniState.currentDirId.isNullOrEmpty()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = Spacing.Lg, vertical = Spacing.Md),
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.Md)
                                ) {
                                    OutlinedButton(
                                        onClick = { createFolderTargetTab = AiwenTab.MINI },
                                        enabled = state.busyState == null && hasDir,
                                        shape = RoundedCornerShape(Radii.Control),
                                        border = BorderStroke(1.dp, Hairline),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(46.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CreateNewFolder,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(Spacing.Xs))
                                        Text("新建文件夹")
                                    }
                                    Button(
                                        onClick = {
                                            try {
                                                miniVideoPickerLauncher.launch(arrayOf("video/*"))
                                            } catch (_: ActivityNotFoundException) {
                                                Toast.makeText(context, "未找到视频选择器", Toast.LENGTH_LONG).show()
                                            }
                                        },
                                        enabled = state.busyState == null && hasDir,
                                        shape = RoundedCornerShape(Radii.Control),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(46.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.VideoCall,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(Spacing.Xs))
                                        Text("上传本地视频")
                                    }
                                }
                            }

                            AiwenTab.CLOUD -> {
                                val hasDir = !state.cloudState.currentDirId.isNullOrEmpty()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = Spacing.Lg, vertical = Spacing.Md),
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.Md)
                                ) {
                                    OutlinedButton(
                                        onClick = { createFolderTargetTab = AiwenTab.CLOUD },
                                        enabled = state.busyState == null && hasDir,
                                        shape = RoundedCornerShape(Radii.Control),
                                        border = BorderStroke(1.dp, Hairline),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(46.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CreateNewFolder,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(Spacing.Xs))
                                        Text("新建文件夹")
                                    }
                                    Button(
                                        onClick = {
                                            try {
                                                cloudFilePickerLauncher.launch(arrayOf("*/*"))
                                            } catch (_: ActivityNotFoundException) {
                                                Toast.makeText(context, "未找到文件选择器", Toast.LENGTH_LONG).show()
                                            }
                                        },
                                        enabled = state.busyState == null && hasDir,
                                        shape = RoundedCornerShape(Radii.Control),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(46.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.UploadFile,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(Spacing.Xs))
                                        Text("上传文件")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(PaperBackground)
                .padding(paddingValues)
        ) {
            when (val auth = state.authState) {
                AiwenAuthState.MissingCredentials -> {
                    AuthPromptCard(
                        title = "请先配置爱问云账号",
                        body = "请在「系统配置与管理」的「账号与同步」中填写爱问云教师账号和密码。账号信息仅通过本机 KeyStore 加密保存；登录爱问云可能会使电脑或平板等其他设备下线。",
                        primaryText = "前往系统配置",
                        onPrimary = onNavigateToSettings
                    )
                }

                AiwenAuthState.LoggingIn -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(Spacing.Xxl),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CircularProgressIndicator(color = InkPrimary)
                        Spacer(modifier = Modifier.height(Spacing.Lg))
                        Text(
                            text = "正在登录爱问云…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkSecondary
                        )
                    }
                }

                is AiwenAuthState.LoginFailed -> {
                    AuthPromptCard(
                        title = "爱问云登录未完成",
                        body = auth.message,
                        primaryText = "重试登录",
                        onPrimary = { viewModel.retryLogin() },
                        secondaryText = "前往系统配置",
                        onSecondary = onNavigateToSettings
                    )
                }

                is AiwenAuthState.Ready -> {
                    when (state.activeTab) {
                        AiwenTab.HISTORY -> {
                            AiwenLessonsContent(
                                state = state,
                                getCover = viewModel::getCachedCover,
                                onRequestCover = viewModel::requestCover,
                                onOpenDatePicker = { showDateDialog = true },
                                onQueryChange = viewModel::updateQuery,
                                onToggleSelectAll = viewModel::toggleSelectAll,
                                onToggleLesson = viewModel::toggleLessonSelection,
                                onEditLesson = viewModel::openEditLesson,
                                onRefresh = viewModel::refreshLessons
                            )
                        }

                        AiwenTab.MINI -> {
                            AiwenDirectoryContent(
                                tab = AiwenTab.MINI,
                                dirState = state.miniState,
                                isBusy = state.busyState != null,
                                onQueryChange = { viewModel.updateDirQuery(AiwenTab.MINI, it) },
                                onNavigateBreadcrumb = { viewModel.navigateToBreadcrumb(AiwenTab.MINI, it) },
                                onOpenFolder = { viewModel.openFolder(AiwenTab.MINI, it) },
                                onPrimaryItemAction = { viewModel.openShareDialog(it) },
                                onSecondaryItemAction = { viewModel.exportMiniLectureMp4(it) },
                                onRefresh = { viewModel.refreshDirTab(AiwenTab.MINI) }
                            )
                        }

                        AiwenTab.CLOUD -> {
                            AiwenDirectoryContent(
                                tab = AiwenTab.CLOUD,
                                dirState = state.cloudState,
                                isBusy = state.busyState != null,
                                onQueryChange = { viewModel.updateDirQuery(AiwenTab.CLOUD, it) },
                                onNavigateBreadcrumb = { viewModel.navigateToBreadcrumb(AiwenTab.CLOUD, it) },
                                onOpenFolder = { viewModel.openFolder(AiwenTab.CLOUD, it) },
                                onPrimaryItemAction = { viewModel.downloadCloudFile(it) },
                                onRefresh = { viewModel.refreshDirTab(AiwenTab.CLOUD) }
                            )
                        }
                    }
                }
            }
        }
    }

    // ── 日期选择弹窗 ───────────────────────────────────────────
    if (showDateDialog) {
        DateRangePresetDialog(
            currentFrom = state.fromDate,
            currentTo = state.toDate,
            onDismiss = { showDateDialog = false },
            onSelectRange = { from, to ->
                showDateDialog = false
                viewModel.updateDateRange(from, to)
            },
            onPickCustom = {
                showDateDialog = false
                openCustomDateRangePickers(context, state.fromDate, state.toDate) { start, end ->
                    viewModel.updateDateRange(start, end)
                }
            }
        )
    }

    // ── 上传二次确认弹窗 ────────────────────────────────────────
    if (showUploadConfirmDialog && session != null) {
        val selected = state.selectedLessons
        val ready = selected.filter { it.ready() }
        val skipped = selected.size - ready.size
        if (ready.isEmpty()) {
            showUploadConfirmDialog = false
        } else {
            val previewNames = buildString {
                append("上传到「${session.org}」的资源管理，机构管理员可查看和分发。")
                if (skipped > 0) {
                    append("\n已跳过 $skipped 节已上传或不可上传的课堂。")
                }
                append("\n")
                ready.forEach { append("\n• ").append(it.label()) }
            }
            AlertDialog(
                onDismissRequest = { showUploadConfirmDialog = false },
                containerColor = PaperSurface,
                title = {
                    Text(
                        text = "上传 ${ready.size} 节历史课堂？",
                        style = MaterialTheme.typography.titleMedium,
                        color = InkPrimary
                    )
                },
                text = {
                    Column(
                        modifier = Modifier
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = previewNames,
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkSecondary
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showUploadConfirmDialog = false
                            viewModel.startBatchUpload(ready)
                        },
                        shape = RoundedCornerShape(Radii.Control)
                    ) {
                        Text("确认上传")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showUploadConfirmDialog = false }) {
                        Text("取消")
                    }
                }
            )
        }
    }

    // ── 导出板书选项弹窗 ────────────────────────────────────────
    if (showExportOptionsDialog) {
        val selection = state.selectedLessons
        if (selection.isEmpty()) {
            showExportOptionsDialog = false
        } else {
            ExportOptionsDialog(
                initialSortByType = state.sortByType,
                initialTypes = state.boardTypes,
                onDismiss = { showExportOptionsDialog = false },
                onConfirm = { sortByType, types ->
                    showExportOptionsDialog = false
                    viewModel.startBatchExportBoard(selection, sortByType, types)
                }
            )
        }
    }

    // ── 编辑 / 查看课堂弹窗 ────────────────────────────────────
    val editState = state.editState
    if (editState != null) {
        EditLessonDialog(
            editState = editState,
            onTitleChange = viewModel::updateEditTitle,
            onPickImage = {
                try {
                    coverPickerLauncher.launch(arrayOf("image/*"))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, "未找到图片选择器", Toast.LENGTH_LONG).show()
                }
            },
            onDismiss = { viewModel.dismissEditLesson() },
            onRequestSave = {
                val trimmed = editState.titleInput.trim()
                if (trimmed.isEmpty() || trimmed.length > 40) {
                    Toast.makeText(context, "标题需要 1 至 40 个字", Toast.LENGTH_SHORT).show()
                } else if (trimmed == editState.lesson.title && editState.replacementJpeg == null) {
                    viewModel.dismissEditLesson()
                } else {
                    showEditSaveConfirmDialog = true
                }
            }
        )
    }

    if (showEditSaveConfirmDialog && editState != null) {
        val warning = if (editState.replacementJpeg == null) {
            "将修改爱问云中的课堂标题。"
        } else {
            "将修改爱问云中的课堂封面，持有图片链接的人可查看。请勿使用含学生隐私的图片。"
        }
        AlertDialog(
            onDismissRequest = { showEditSaveConfirmDialog = false },
            containerColor = PaperSurface,
            title = {
                Text(
                    text = "确认保存到爱问云？",
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary
                )
            },
            text = {
                Text(
                    text = warning,
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showEditSaveConfirmDialog = false
                        viewModel.saveEditLesson()
                    },
                    shape = RoundedCornerShape(Radii.Control)
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditSaveConfirmDialog = false }) {
                    Text("取消")
                }
            }
        )
    }

    // ── 批处理进度弹窗 ─────────────────────────────────────────
    val busy = state.busyState
    if (busy != null) {
        AlertDialog(
            onDismissRequest = {},
            containerColor = PaperSurface,
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.Lg),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 2.5.dp,
                        color = InkPrimary
                    )
                    Text(
                        text = busy.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }
            },
            confirmButton = {},
            dismissButton = if (busy.cancellable) {
                {
                    TextButton(
                        onClick = { viewModel.requestStopBatch() },
                        enabled = !busy.stopping
                    ) {
                        Text(if (busy.stopping) "正在停止…" else busy.cancelLabel)
                    }
                }
            } else {
                null
            }
        )
    }

    // ── 批处理结果弹窗（含去黑底反色 / 分享 / 保存下载） ────────
    val result = state.batchResult
    if (result != null) {
        BatchResultDialog(
            result = result,
            onDismiss = { viewModel.dismissBatchResult() },
            onRefresh = {
                viewModel.dismissBatchResult()
                viewModel.refreshLessons()
            },
            onSendToInverter = { pdfs ->
                launchPdfInverterFiles(context, pdfs.map { it.file })
            },
            onSharePdfs = { pdfs ->
                ShareUtil.sharePdfs(
                    context = context,
                    pdfFiles = pdfs.map { it.file },
                    chooserTitle = "分享板书 PDF"
                )
            },
            onSaveToDownloads = {
                runWithStoragePermission {
                    viewModel.saveExportedPdfsToDownloads(context)
                }
            }
        )
    }

    // ── 新建文件夹弹窗（微课 / 云盘共用） ───────────────────────
    val folderTab = createFolderTargetTab
    if (folderTab != null) {
        val parentLabel = when (folderTab) {
            AiwenTab.MINI -> state.miniState.breadcrumbs.lastOrNull()?.name ?: "个人微课"
            AiwenTab.CLOUD -> state.cloudState.breadcrumbs.lastOrNull()?.name ?: "个人云盘"
            AiwenTab.HISTORY -> ""
        }
        CreateFolderDialog(
            parentLabel = parentLabel,
            onDismiss = { createFolderTargetTab = null },
            onConfirm = { name ->
                createFolderTargetTab = null
                viewModel.createFolder(folderTab, name)
            }
        )
    }

    // ── 微课上传本地视频确认弹窗 ────────────────────────────────
    val uploadVideo = state.uploadVideoDialog
    if (uploadVideo != null) {
        val targetDirName = state.miniState.breadcrumbs.lastOrNull()?.name ?: "个人微课"
        UploadMiniVideoDialog(
            state = uploadVideo,
            targetDirName = targetDirName,
            onTitleChange = viewModel::updateUploadVideoTitle,
            onDismiss = { viewModel.dismissUploadVideoDialog() },
            onConfirm = { viewModel.confirmUploadMiniVideo() }
        )
    }

    // ── 微课生成分享外链弹窗 ────────────────────────────────────
    val shareDialog = state.shareDialog
    if (shareDialog != null) {
        ShareLinkDialog(
            state = shareDialog,
            onUpdate = viewModel::updateShareDialog,
            onGenerate = { viewModel.generateShareLink() },
            onDismiss = { viewModel.dismissShareDialog() }
        )
    }

    // ── 个人云盘下载 / 微课导出完成弹窗 ─────────────────────────
    val downloadResult = state.downloadResult
    if (downloadResult != null) {
        CloudDownloadResultDialog(
            state = downloadResult,
            onSendPdfToInverter = { downloaded ->
                launchPdfInverterFiles(context, listOf(downloaded.file))
            },
            onOpenFile = { downloaded ->
                ShareUtil.openFile(
                    context = context,
                    file = downloaded.file,
                    mimeType = downloaded.mimeType,
                    chooserTitle = if (downloaded.isVideo) "播放微课视频" else "打开文件"
                )
            },
            onShareFile = { downloaded ->
                ShareUtil.shareFile(
                    context = context,
                    file = downloaded.file,
                    mimeType = downloaded.mimeType,
                    title = downloaded.displayName,
                    chooserTitle = if (downloaded.isVideo) "分享微课视频" else "分享云盘文件"
                )
            },
            onSaveToDownloads = {
                runWithStoragePermission {
                    viewModel.saveDownloadedCloudFileToDownloads(context)
                }
            },
            onDismiss = { viewModel.dismissDownloadResult() }
        )
    }
}

@Composable
private fun AuthPromptCard(
    title: String,
    body: String,
    primaryText: String,
    onPrimary: () -> Unit,
    secondaryText: String? = null,
    onSecondary: (() -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(Spacing.Xxl),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(Radii.Card),
            color = PaperSurface,
            border = BorderStroke(1.dp, Hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(Spacing.Xl),
                verticalArrangement = Arrangement.spacedBy(Spacing.Md)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = InkPrimary
                )
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
                Spacer(modifier = Modifier.height(Spacing.Xs))
                Button(
                    onClick = onPrimary,
                    shape = RoundedCornerShape(Radii.Control),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(primaryText)
                }
                if (secondaryText != null && onSecondary != null) {
                    OutlinedButton(
                        onClick = onSecondary,
                        shape = RoundedCornerShape(Radii.Control),
                        border = BorderStroke(1.dp, Hairline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(secondaryText)
                    }
                }
            }
        }
    }
}

@Composable
private fun AiwenLessonsContent(
    state: AiwenUiState,
    getCover: (Lesson) -> Bitmap?,
    onRequestCover: (Lesson) -> Unit,
    onOpenDatePicker: () -> Unit,
    onQueryChange: (String) -> Unit,
    onToggleSelectAll: () -> Unit,
    onToggleLesson: (Lesson) -> Unit,
    onEditLesson: (Lesson) -> Unit,
    onRefresh: () -> Unit
) {
    val shown = state.shownLessons
    val allSelected = shown.isNotEmpty() && shown.all { lessonKey(it) in state.selectedKeys }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = Spacing.Lg)
    ) {
        Spacer(modifier = Modifier.height(Spacing.Md))

        // 筛选卡片：日期范围 + 搜索框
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
                Surface(
                    shape = RoundedCornerShape(Radii.Control),
                    color = PaperSunken,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenDatePicker() }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.Md, vertical = Spacing.Sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CalendarMonth,
                                contentDescription = null,
                                tint = InkSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "${state.fromDate.format(DATE_RANGE_FMT)}  —  ${state.toDate.format(DATE_RANGE_FMT)}",
                                style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                                color = InkPrimary
                            )
                        }
                        Text(
                            text = "切换 ▾",
                            style = MaterialTheme.typography.labelMedium,
                            color = InkSecondary
                        )
                    }
                }

                OutlinedTextField(
                    value = state.query,
                    onValueChange = onQueryChange,
                    placeholder = { Text("搜索班级或课堂名称", color = InkTertiary) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = InkTertiary
                        )
                    },
                    trailingIcon = if (state.query.isNotEmpty()) {
                        {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "清除搜索",
                                    tint = InkTertiary
                                )
                            }
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(Radii.Control),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // 统计与全选栏
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = Spacing.Xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "共 ${shown.size} 节  ·  已选 ${state.selectedLessons.size} 节",
                style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                color = InkSecondary
            )
            TextButton(
                onClick = onToggleSelectAll,
                enabled = shown.isNotEmpty()
            ) {
                Text(if (allSelected) "取消全选" else "全选")
            }
        }

        // 列表主体
        when {
            state.isLoadingLessons -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Spacing.Md)
                    ) {
                        CircularProgressIndicator(color = InkPrimary)
                        Text(
                            text = "正在读取历史课堂…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkSecondary
                        )
                    }
                }
            }

            state.listError != null -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Spacing.Md)
                    ) {
                        Text(
                            text = state.listError,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Danger,
                            textAlign = TextAlign.Center
                        )
                        OutlinedButton(
                            onClick = onRefresh,
                            shape = RoundedCornerShape(Radii.Control)
                        ) {
                            Text("重新加载")
                        }
                    }
                }
            }

            shown.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (state.allLessons.isEmpty()) {
                            "这段时间没有历史课堂\n可点击上方切换日期范围"
                        } else {
                            "没有匹配的课堂"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkTertiary,
                        textAlign = TextAlign.Center
                    )
                }
            }

            else -> {
                // 引用 coverVersion 触发封面解码完成后的局部刷新
                val coverTick = state.coverVersion
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentPadding = PaddingValues(bottom = Spacing.Lg),
                    verticalArrangement = Arrangement.spacedBy(Spacing.Sm)
                ) {
                    items(
                        items = shown,
                        key = { lessonKey(it) }
                    ) { lesson ->
                        val checked = lessonKey(lesson) in state.selectedKeys
                        val coverBitmap = remember(lessonKey(lesson), coverTick) {
                            getCover(lesson)
                        }
                        LaunchedEffect(lessonKey(lesson)) {
                            onRequestCover(lesson)
                        }
                        LessonCard(
                            lesson = lesson,
                            checked = checked,
                            cover = coverBitmap,
                            onToggle = { onToggleLesson(lesson) },
                            onEditCover = { onEditLesson(lesson) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LessonCard(
    lesson: Lesson,
    checked: Boolean,
    cover: Bitmap?,
    onToggle: () -> Unit,
    onEditCover: () -> Unit
) {
    val dateText = remember(lesson.date) {
        if (lesson.date > 0) {
            LESSON_TIME_FMT.format(Instant.ofEpochMilli(lesson.date).atZone(ZoneId.systemDefault()))
        } else {
            "时间未知"
        }
    }

    val (badgeBg, badgeInk) = when {
        lesson.uploaded -> StatusLeaveReplayBg to StatusLeaveReplayInk
        lesson.uncertain -> StatusLateBg to StatusLateInk
        lesson.ready() -> BadgeBackground to InkSecondary
        else -> DangerSoft to Danger
    }

    Surface(
        shape = RoundedCornerShape(Radii.Card),
        color = PaperSurface,
        border = BorderStroke(
            width = if (checked) 1.5.dp else 1.dp,
            color = if (checked) InkPrimary else Hairline
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.Md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.Md)
        ) {
            // 左侧封面 + 编辑封面入口
            Column(
                modifier = Modifier
                    .width(80.dp)
                    .clickable { onEditCover() },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Spacing.Xs)
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 80.dp, height = 60.dp)
                        .clip(RoundedCornerShape(Radii.Control))
                        .background(PaperSunken),
                    contentAlignment = Alignment.Center
                ) {
                    if (cover != null) {
                        Image(
                            bitmap = cover.asImageBitmap(),
                            contentDescription = "课堂封面",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Image,
                            contentDescription = null,
                            tint = InkTertiary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                Text(
                    text = if (lesson.editable) "编辑封面" else "查看封面",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSecondary,
                    fontWeight = FontWeight.Medium
                )
            }

            // 中间课堂信息
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(Spacing.Xs)
            ) {
                Text(
                    text = lesson.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = InkPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (lesson.groupName.isNotEmpty()) {
                    Text(
                        text = lesson.groupName,
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = dateText,
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = InkTertiary
                    )
                    Surface(
                        shape = RoundedCornerShape(Radii.Chip),
                        color = badgeBg
                    ) {
                        Text(
                            text = lesson.statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeInk,
                            modifier = Modifier.padding(horizontal = Spacing.Sm, vertical = 2.dp)
                        )
                    }
                }
            }

            // 右侧选中指示器
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (checked) InkPrimary else PaperSurface)
                    .border(
                        width = 1.dp,
                        color = if (checked) InkPrimary else Hairline,
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (checked) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "已选",
                        tint = InkOnDark,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DateRangePresetDialog(
    currentFrom: LocalDate,
    currentTo: LocalDate,
    onDismiss: () -> Unit,
    onSelectRange: (LocalDate, LocalDate) -> Unit,
    onPickCustom: () -> Unit
) {
    val today = LocalDate.now()
    val presets = listOf(
        "今天" to (today to today),
        "近 7 天" to (today.minusDays(6) to today),
        "近 30 天" to (today.minusDays(29) to today),
        "近 90 天" to (today.minusDays(89) to today)
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PaperSurface,
        title = {
            Text(
                text = "课堂日期范围",
                style = MaterialTheme.typography.titleMedium,
                color = InkPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                presets.forEach { (label, pair) ->
                    val selected = currentFrom == pair.first && currentTo == pair.second
                    Surface(
                        shape = RoundedCornerShape(Radii.Control),
                        color = if (selected) PaperSunken else PaperSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectRange(pair.first, pair.second) }
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = InkPrimary,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = Spacing.Md, vertical = Spacing.Md)
                        )
                    }
                }
                HorizontalDivider(color = Hairline, modifier = Modifier.padding(vertical = Spacing.Xs))
                Surface(
                    shape = RoundedCornerShape(Radii.Control),
                    color = PaperSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPickCustom() }
                ) {
                    Text(
                        text = "自定义日期范围…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkPrimary,
                        modifier = Modifier.padding(horizontal = Spacing.Md, vertical = Spacing.Md)
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

private fun openCustomDateRangePickers(
    context: Context,
    initialFrom: LocalDate,
    initialTo: LocalDate,
    onPicked: (LocalDate, LocalDate) -> Unit
) {
    val startPicker = DatePickerDialog(
        context,
        { _, y, m, d ->
            val start = LocalDate.of(y, m + 1, d)
            val endInit = if (initialTo.isBefore(start)) start else initialTo
            val endPicker = DatePickerDialog(
                context,
                { _, ey, em, ed ->
                    val end = LocalDate.of(ey, em + 1, ed)
                    onPicked(start, end)
                },
                endInit.year,
                endInit.monthValue - 1,
                endInit.dayOfMonth
            )
            endPicker.setTitle("结束日期")
            endPicker.show()
        },
        initialFrom.year,
        initialFrom.monthValue - 1,
        initialFrom.dayOfMonth
    )
    startPicker.setTitle("开始日期")
    startPicker.show()
}

@Composable
private fun ExportOptionsDialog(
    initialSortByType: Boolean,
    initialTypes: BoardTypeSelection,
    onDismiss: () -> Unit,
    onConfirm: (Boolean, BoardTypeSelection) -> Unit
) {
    var sortByType by remember { mutableStateOf(initialSortByType) }
    var normal by remember { mutableStateOf(initialTypes.normalBoard) }
    var small by remember { mutableStateOf(initialTypes.smallBoard) }
    var courseware by remember { mutableStateOf(initialTypes.coursewareNotes) }
    val types = BoardTypeSelection(normal, small, courseware)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PaperSurface,
        title = {
            Text(
                text = "选择要导出的板书",
                style = MaterialTheme.typography.titleMedium,
                color = InkPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.Xs)) {
                Text(
                    text = "页面排序方式",
                    style = MaterialTheme.typography.labelMedium,
                    color = InkSecondary
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { sortByType = false }
                ) {
                    RadioButton(selected = !sortByType, onClick = { sortByType = false })
                    Text("按讲课顺序排序", style = MaterialTheme.typography.bodyMedium, color = InkPrimary)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { sortByType = true }
                ) {
                    RadioButton(selected = sortByType, onClick = { sortByType = true })
                    Text("按板书类型排序", style = MaterialTheme.typography.bodyMedium, color = InkPrimary)
                }

                Spacer(modifier = Modifier.height(Spacing.Sm))
                Text(
                    text = "导出内容（可多选）",
                    style = MaterialTheme.typography.labelMedium,
                    color = InkSecondary
                )
                CheckOptionRow(label = "普通板书", checked = normal, onToggle = { normal = it })
                CheckOptionRow(label = "小黑板", checked = small, onToggle = { small = it })
                CheckOptionRow(label = "课件批注", checked = courseware, onToggle = { courseware = it })
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(sortByType, types) },
                enabled = types.hasAny,
                shape = RoundedCornerShape(Radii.Control)
            ) {
                Text("导出 PDF")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}

@Composable
private fun CheckOptionRow(
    label: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle(!checked) }
    ) {
        Checkbox(checked = checked, onCheckedChange = onToggle)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = InkPrimary)
    }
}

@Composable
private fun EditLessonDialog(
    editState: AiwenEditState,
    onTitleChange: (String) -> Unit,
    onPickImage: () -> Unit,
    onDismiss: () -> Unit,
    onRequestSave: () -> Unit
) {
    val lesson = editState.lesson
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PaperSurface,
        title = {
            Text(
                text = if (lesson.editable) "编辑课堂" else "查看课堂",
                style = MaterialTheme.typography.titleMedium,
                color = InkPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.Md)
            ) {
                OutlinedTextField(
                    value = editState.titleInput,
                    onValueChange = onTitleChange,
                    label = { Text("课堂标题（1 ~ 40 字）") },
                    enabled = lesson.canEditTitle,
                    singleLine = true,
                    shape = RoundedCornerShape(Radii.Control),
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = "封面  ·  建议 1200 × 900 像素",
                    style = MaterialTheme.typography.labelMedium,
                    color = InkSecondary
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .clip(RoundedCornerShape(Radii.Control))
                        .background(PaperSunken),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        editState.isProcessingImage -> {
                            CircularProgressIndicator(color = InkPrimary)
                        }
                        editState.previewBitmap != null -> {
                            Image(
                                bitmap = editState.previewBitmap.asImageBitmap(),
                                contentDescription = "课堂封面预览",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        else -> {
                            Text(
                                text = "暂未获取到原封面",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkTertiary
                            )
                        }
                    }
                }

                if (lesson.editable) {
                    OutlinedButton(
                        onClick = onPickImage,
                        enabled = !editState.isProcessingImage,
                        shape = RoundedCornerShape(Radii.Control),
                        border = BorderStroke(1.dp, Hairline),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Default.Image,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(Spacing.Sm))
                        Text("从相册选择封面")
                    }
                }
            }
        },
        confirmButton = {
            if (lesson.editable) {
                Button(
                    onClick = onRequestSave,
                    enabled = !editState.isProcessingImage,
                    shape = RoundedCornerShape(Radii.Control)
                ) {
                    Text("保存")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭")
            }
        }
    )
}

@Composable
private fun BatchResultDialog(
    result: AiwenBatchResult,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onSendToInverter: (List<ExportedBoardPdf>) -> Unit,
    onSharePdfs: (List<ExportedBoardPdf>) -> Unit,
    onSaveToDownloads: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = PaperSurface,
        title = {
            Text(
                text = result.title,
                style = MaterialTheme.typography.titleMedium,
                color = InkPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.Md)
            ) {
                if (result.report.isNotEmpty()) {
                    Text(
                        text = result.report,
                        style = MaterialTheme.typography.bodyMedium,
                        color = InkSecondary
                    )
                }

                if (!result.isUpload && result.exportedPdfs.isNotEmpty()) {
                    // 按需三大操作：去黑底反色 / 分享 PDF / 保存到下载目录
                    Button(
                        onClick = { onSendToInverter(result.exportedPdfs) },
                        shape = RoundedCornerShape(Radii.Control),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Default.InvertColors,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(Spacing.Sm))
                        Text(
                            if (result.exportedPdfs.size > 1) {
                                "去黑底反色（合并 ${result.exportedPdfs.size} 份 PDF）"
                            } else {
                                "去黑底反色"
                            }
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.Sm)
                    ) {
                        OutlinedButton(
                            onClick = { onSharePdfs(result.exportedPdfs) },
                            shape = RoundedCornerShape(Radii.Control),
                            border = BorderStroke(1.dp, Hairline),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(Spacing.Xs))
                            Text("分享 PDF")
                        }
                        OutlinedButton(
                            onClick = onSaveToDownloads,
                            enabled = !result.isSavingToDownloads,
                            shape = RoundedCornerShape(Radii.Control),
                            border = BorderStroke(1.dp, Hairline),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (result.isSavingToDownloads) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 1.5.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(Spacing.Xs))
                                Text("存到下载")
                            }
                        }
                    }

                    if (!result.savedSummary.isNullOrEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(Radii.Control),
                            color = StatusLeaveReplayBg,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = result.savedSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusLeaveReplayInk,
                                modifier = Modifier.padding(Spacing.Sm)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("完成")
            }
        },
        dismissButton = if (result.showRefreshAction) {
            {
                TextButton(
                    onClick = onRefresh,
                    colors = ButtonDefaults.textButtonColors(contentColor = InkSecondary)
                ) {
                    Text("刷新课堂")
                }
            }
        } else {
            null
        }
    )
}

private fun launchPdfInverterFiles(context: Context, pdfFiles: List<File>) {
    if (pdfFiles.isEmpty()) return
    val authority = "${context.packageName}.fileprovider"
    val uris = ArrayList(
        pdfFiles.map { FileProvider.getUriForFile(context, authority, it) }
    )
    val intent = Intent(context, PdfInverterActivity::class.java).apply {
        type = "application/pdf"
        if (uris.size == 1) {
            action = Intent.ACTION_SEND
            putExtra(Intent.EXTRA_STREAM, uris[0])
            clipData = android.content.ClipData.newRawUri("pdf", uris[0])
        } else {
            action = Intent.ACTION_SEND_MULTIPLE
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            val clip = android.content.ClipData.newRawUri("pdf", uris[0])
            for (i in 1 until uris.size) {
                clip.addItem(android.content.ClipData.Item(uris[i]))
            }
            clipData = clip
        }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(intent)
}
