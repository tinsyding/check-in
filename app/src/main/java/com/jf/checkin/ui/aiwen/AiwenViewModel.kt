package com.jf.checkin.ui.aiwen

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jf.checkin.data.remote.AiwenClassroomClient
import com.jf.checkin.data.remote.AiwenClassroomClient.CloudItem
import com.jf.checkin.data.remote.AiwenClassroomClient.Lesson
import com.jf.checkin.data.remote.AiwenClassroomClient.SessionInfo
import com.jf.checkin.data.remote.AiwenCoverStore
import com.jf.checkin.data.repository.AiwenCredentialVault
import com.jf.checkin.logic.aiwen.AiwenBoardPdfBuilder
import com.jf.checkin.logic.aiwen.AiwenBoardPdfBuilder.BoardTypeSelection
import com.jf.checkin.logic.aiwen.AiwenBoardPdfBuilder.ExportedBoardPdf
import com.jf.checkin.logic.aiwen.AiwenCloudFileHelper
import com.jf.checkin.logic.aiwen.AiwenCloudFileHelper.DownloadedCloudFile
import com.jf.checkin.logic.aiwen.AiwenCloudFileHelper.PickedLocalFile
import com.jf.checkin.logic.aiwen.AiwenMiniMp4Exporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

enum class AiwenTab(val label: String) {
    HISTORY("历史课堂"),
    MINI("个人微课"),
    CLOUD("个人云盘")
}

data class DirBreadcrumb(
    val dirId: String,
    val name: String
)

data class CloudDirState(
    val breadcrumbs: List<DirBreadcrumb> = emptyList(),
    val items: List<CloudItem> = emptyList(),
    val query: String = "",
    val isLoading: Boolean = false,
    val error: String? = null,
    val initialized: Boolean = false
) {
    val currentDirId: String?
        get() = breadcrumbs.lastOrNull()?.dirId

    val shownItems: List<CloudItem>
        get() {
            val q = query.trim().lowercase(Locale.ROOT)
            if (q.isEmpty()) return items
            return items.filter { it.name.lowercase(Locale.ROOT).contains(q) }
        }
}

data class ShareDialogState(
    val item: CloudItem,
    val titleInput: String,
    val expireDay: Int = -1,
    val isGenerating: Boolean = false,
    val generatedUrl: String? = null,
    val error: String? = null
)

data class UploadVideoDialogState(
    val pickedFile: PickedLocalFile,
    val titleInput: String
)

data class DownloadResultDialogState(
    val downloaded: DownloadedCloudFile,
    val isSavingToDownloads: Boolean = false,
    val savedSummary: String? = null
)

sealed interface AiwenAuthState {
    data object MissingCredentials : AiwenAuthState
    data object LoggingIn : AiwenAuthState
    data class Ready(val session: SessionInfo) : AiwenAuthState
    data class LoginFailed(val message: String) : AiwenAuthState
}

data class AiwenBusyState(
    val message: String,
    val cancellable: Boolean,
    val stopping: Boolean = false,
    val cancelLabel: String = "停止后续任务",
    val interruptOnStop: Boolean = false
)

data class AiwenBatchResult(
    val isUpload: Boolean,
    val title: String,
    val report: String,
    val exportedPdfs: List<ExportedBoardPdf> = emptyList(),
    val showRefreshAction: Boolean = false,
    val isSavingToDownloads: Boolean = false,
    val savedSummary: String? = null
)

data class AiwenEditState(
    val lesson: Lesson,
    val titleInput: String,
    val replacementJpeg: ByteArray? = null,
    val previewBitmap: Bitmap? = null,
    val isProcessingImage: Boolean = false
)

data class AiwenUiState(
    val authState: AiwenAuthState = AiwenAuthState.LoggingIn,
    val activeTab: AiwenTab = AiwenTab.HISTORY,
    val fromDate: LocalDate = LocalDate.now().minusDays(29),
    val toDate: LocalDate = LocalDate.now(),
    val query: String = "",
    val allLessons: List<Lesson> = emptyList(),
    val selectedKeys: Set<String> = emptySet(),
    val isLoadingLessons: Boolean = false,
    val listError: String? = null,
    val coverVersion: Int = 0,
    val sortByType: Boolean = false,
    val boardTypes: BoardTypeSelection = BoardTypeSelection(),
    val miniState: CloudDirState = CloudDirState(),
    val cloudState: CloudDirState = CloudDirState(),
    val shareDialog: ShareDialogState? = null,
    val uploadVideoDialog: UploadVideoDialogState? = null,
    val downloadResult: DownloadResultDialogState? = null,
    val busyState: AiwenBusyState? = null,
    val batchResult: AiwenBatchResult? = null,
    val editState: AiwenEditState? = null,
    val toastMessage: String? = null
) {
    val shownLessons: List<Lesson>
        get() {
            val q = query.trim().lowercase(Locale.ROOT)
            if (q.isEmpty()) return allLessons
            return allLessons.filter {
                "${it.title} ${it.groupName}".lowercase(Locale.ROOT).contains(q)
            }
        }

    val selectedLessons: List<Lesson>
        get() = shownLessons.filter { lessonKey(it) in selectedKeys }

    val readySelectedCount: Int
        get() = selectedLessons.count { it.ready() }
}

fun lessonKey(lesson: Lesson): String =
    lesson.id.ifEmpty { "${lesson.recordId}:${lesson.date}" }

class AiwenViewModel(
    application: Application,
    private val vault: AiwenCredentialVault,
    private val client: AiwenClassroomClient
) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val _state = MutableStateFlow(AiwenUiState())
    val state: StateFlow<AiwenUiState> = _state.asStateFlow()

    private val coverCache = LruCache<String, Bitmap>(32)
    private val coverFetching = ConcurrentHashMap.newKeySet<String>()
    private val coverUnavailable = ConcurrentHashMap.newKeySet<String>()
    private val coverSemaphore = Semaphore(3)

    private val stopRequested = AtomicBoolean(false)
    private var activeTaskJob: Job? = null
    private var activeCoverJobs = mutableListOf<Job>()

    fun onScreenResumed() {
        val creds = vault.load()
        val credVersion = vault.credentialsVersion
        if (creds == null) {
            client.clearSession()
            clearCoverCaches()
            _state.update {
                it.copy(
                    authState = AiwenAuthState.MissingCredentials,
                    allLessons = emptyList(),
                    selectedKeys = emptySet(),
                    listError = null,
                    miniState = CloudDirState(),
                    cloudState = CloudDirState(),
                    shareDialog = null,
                    uploadVideoDialog = null,
                    downloadResult = null
                )
            }
            return
        }

        if (client.hasValidSessionFor(credVersion)) {
            val session = client.sessionInfo!!
            val wasNotReady = _state.value.authState !is AiwenAuthState.Ready
            _state.update { it.copy(authState = AiwenAuthState.Ready(session)) }
            when (_state.value.activeTab) {
                AiwenTab.HISTORY -> {
                    val needInitialLoad = wasNotReady ||
                        (_state.value.allLessons.isEmpty() && _state.value.listError == null && !_state.value.isLoadingLessons)
                    if (needInitialLoad) refreshLessons()
                }
                AiwenTab.MINI -> {
                    if (wasNotReady || !_state.value.miniState.initialized) loadRootDirIfNeeded(AiwenTab.MINI, force = false)
                }
                AiwenTab.CLOUD -> {
                    if (wasNotReady || !_state.value.cloudState.initialized) loadRootDirIfNeeded(AiwenTab.CLOUD, force = false)
                }
            }
        } else {
            loginAndLoad(creds, credVersion)
        }
    }

    fun retryLogin() {
        val creds = vault.load()
        if (creds == null) {
            client.clearSession()
            _state.update { it.copy(authState = AiwenAuthState.MissingCredentials) }
            return
        }
        client.clearSession()
        loginAndLoad(creds, vault.credentialsVersion)
    }

    private fun loginAndLoad(creds: AiwenCredentialVault.Credentials, credVersion: Long) {
        if (_state.value.busyState != null) return
        activeTaskJob?.cancel()
        cancelCoverJobs()
        clearCoverCaches()

        _state.update {
            it.copy(
                authState = AiwenAuthState.LoggingIn,
                allLessons = emptyList(),
                selectedKeys = emptySet(),
                listError = null,
                miniState = CloudDirState(),
                cloudState = CloudDirState()
            )
        }

        activeTaskJob = viewModelScope.launch {
            try {
                val deviceType = vault.deviceType
                val deviceId = vault.getOrCreateDeviceId(deviceType)
                val session = withContext(Dispatchers.IO) {
                    client.login(creds.username, creds.password, deviceId, credVersion, deviceType)
                }
                _state.update { it.copy(authState = AiwenAuthState.Ready(session)) }
                when (_state.value.activeTab) {
                    AiwenTab.HISTORY -> loadLessonsInternal()
                    AiwenTab.MINI -> loadRootDirInternal(AiwenTab.MINI)
                    AiwenTab.CLOUD -> loadRootDirInternal(AiwenTab.CLOUD)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(authState = AiwenAuthState.LoginFailed(reason(e)))
                }
            }
        }
    }

    fun updateDateRange(from: LocalDate, to: LocalDate) {
        if (to.isBefore(from)) {
            showToast("结束日期不能早于开始日期")
            return
        }
        _state.update { it.copy(fromDate = from, toDate = to) }
        refreshLessons()
    }

    fun updateQuery(newQuery: String) {
        _state.update { current ->
            val updated = current.copy(query = newQuery)
            val validKeys = updated.shownLessons.map(::lessonKey).toSet()
            updated.copy(selectedKeys = current.selectedKeys.intersect(validKeys))
        }
    }

    fun toggleLessonSelection(lesson: Lesson) {
        val key = lessonKey(lesson)
        _state.update { current ->
            val next = current.selectedKeys.toMutableSet()
            if (!next.remove(key)) next.add(key)
            current.copy(selectedKeys = next)
        }
    }

    fun toggleSelectAll() {
        _state.update { current ->
            val visibleKeys = current.shownLessons.map(::lessonKey).toSet()
            val allSelected = visibleKeys.isNotEmpty() && current.selectedKeys.containsAll(visibleKeys)
            current.copy(selectedKeys = if (allSelected) emptySet() else visibleKeys)
        }
    }

    fun refreshLessons() {
        if (_state.value.busyState != null) return
        if (!client.isLoggedIn) {
            retryLogin()
            return
        }
        activeTaskJob?.cancel()
        activeTaskJob = viewModelScope.launch {
            loadLessonsInternal()
        }
    }

    private suspend fun loadLessonsInternal() {
        cancelCoverJobs()
        clearCoverCaches()
        val from = _state.value.fromDate
        val to = _state.value.toDate
        _state.update {
            it.copy(
                isLoadingLessons = true,
                listError = null,
                allLessons = emptyList(),
                selectedKeys = emptySet()
            )
        }
        try {
            val fresh = withContext(Dispatchers.IO) {
                client.list(dayStartMillis(from), dayEndMillis(to))
            }
            var merged = fresh
            try {
                val groups = withContext(Dispatchers.IO) { client.fetchGroupNames(fresh) }
                if (groups.isNotEmpty()) {
                    merged = fresh.map { l ->
                        val g = groups[l.liveClassId]
                        if (g != null) l.copy(groupName = g) else l
                    }
                }
            } catch (e: AiwenClassroomClient.Expired) {
                throw e
            } catch (_: Exception) {
                showToast("班级信息暂不可用，可以按课堂名搜索")
            }

            _state.update {
                it.copy(
                    isLoadingLessons = false,
                    allLessons = merged,
                    listError = null
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AiwenClassroomClient.Expired) {
            handleSessionExpired()
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    isLoadingLessons = false,
                    listError = reason(e)
                )
            }
        }
    }

    fun getCachedCover(lesson: Lesson): Bitmap? = coverCache.get(lessonKey(lesson))

    fun requestCover(lesson: Lesson) {
        val key = lessonKey(lesson)
        if (coverCache.get(key) != null) return
        if (coverUnavailable.contains(key)) return
        if (!coverFetching.add(key)) return
        val activeSession = client.sessionInfo ?: return

        val job = viewModelScope.launch {
            val bitmap = try {
                coverSemaphore.withPermit {
                    withContext(Dispatchers.IO) {
                        AiwenCoverStore.decode(client.cover(lesson), 320)
                    }
                }
            } catch (_: Exception) {
                null
            }
            if (client.sessionInfo != activeSession) return@launch
            coverFetching.remove(key)
            if (bitmap == null) {
                coverUnavailable.add(key)
            } else {
                coverCache.put(key, bitmap)
                _state.update { current ->
                    val updatedEdit = current.editState?.let { edit ->
                        if (lessonKey(edit.lesson) == key && edit.replacementJpeg == null) {
                            edit.copy(previewBitmap = bitmap)
                        } else {
                            edit
                        }
                    }
                    current.copy(
                        coverVersion = current.coverVersion + 1,
                        editState = updatedEdit
                    )
                }
            }
        }
        activeCoverJobs.add(job)
    }

    fun requestStopBatch() {
        stopRequested.set(true)
        val shouldInterrupt = _state.value.busyState?.interruptOnStop == true
        _state.update { current ->
            val busy = current.busyState ?: return@update current
            current.copy(
                busyState = busy.copy(
                    stopping = true,
                    message = if (shouldInterrupt) "正在取消导出…" else "处理完当前课堂后停止…"
                )
            )
        }
        if (shouldInterrupt) {
            activeTaskJob?.cancel()
        }
    }

    fun startBatchUpload(lessons: List<Lesson>) {
        if (_state.value.busyState != null || lessons.isEmpty()) return
        stopRequested.set(false)
        val from = _state.value.fromDate
        val to = _state.value.toDate
        _state.update {
            it.copy(
                busyState = AiwenBusyState(
                    message = "正在核对上传状态",
                    cancellable = lessons.size > 1
                )
            )
        }

        activeTaskJob = viewModelScope.launch {
            val doneKeys = HashSet<String>()
            val report = StringBuilder()
            var skipped = 0
            var expired = false

            try {
                val liveList = withContext(Dispatchers.IO) {
                    client.list(dayStartMillis(from), dayEndMillis(to))
                }
                val liveMap = liveList.associateBy { it.id }

                for (i in lessons.indices) {
                    if (stopRequested.get()) break
                    val target = lessons[i]
                    val key = lessonKey(target)
                    val prefix = "${i + 1} / ${lessons.size}  ${target.title}\n"
                    try {
                        val current = liveMap[target.id]
                        if (current == null || current.orgId != target.orgId || current.label() != target.label()) {
                            throw AiwenClassroomClient.Problem("课堂有变化，请刷新")
                        }
                        if (current.uploaded) {
                            markLessonState(key, uploaded = true, uncertain = false)
                            skipped++
                        } else {
                            if (!current.ready()) {
                                throw AiwenClassroomClient.Problem("权限已变化，请刷新")
                            }
                            updateBusyMessage("${prefix}正在上传至机构后台")
                            markLessonState(key, uploaded = false, uncertain = true)
                            withContext(Dispatchers.IO) {
                                client.upload(target)
                            }
                            markLessonState(key, uploaded = true, uncertain = false)
                        }
                        doneKeys.add(key)
                    } catch (e: AiwenClassroomClient.Expired) {
                        throw e
                    } catch (e: Exception) {
                        report.append("\n").append(target.title).append(" · ").append(reason(e))
                        val isUncertain = _state.value.allLessons
                            .firstOrNull { lessonKey(it) == key }?.uncertain == true
                        if (isUncertain) {
                            report.append("\n上传结果待核对，已暂停。请刷新后查看。")
                            break
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiwenClassroomClient.Expired) {
                expired = true
                report.append("\n").append(reason(e))
            } catch (e: Exception) {
                report.append("\n").append(reason(e))
            }

            val uploadedCount = doneKeys.size - skipped
            val title = "已上传 $uploadedCount / ${lessons.size} 节"
            if (skipped > 0) report.insert(0, "\n跳过已上传的 $skipped 节")
            if (stopRequested.get()) report.append("\n已停止后续课堂")

            _state.update { current ->
                current.copy(
                    busyState = null,
                    selectedKeys = current.selectedKeys - doneKeys,
                    authState = if (expired) {
                        AiwenAuthState.LoginFailed("登录已失效，请重新登录")
                    } else {
                        current.authState
                    },
                    batchResult = AiwenBatchResult(
                        isUpload = true,
                        title = title,
                        report = report.toString().trim(),
                        showRefreshAction = !expired && doneKeys.size != lessons.size
                    )
                )
            }
            if (expired) client.clearSession()
        }
    }

    fun startBatchExportBoard(
        lessons: List<Lesson>,
        sortByType: Boolean,
        types: BoardTypeSelection
    ) {
        if (_state.value.busyState != null || lessons.isEmpty()) return
        if (!types.hasAny) {
            showToast("请至少选择一种板书")
            return
        }
        stopRequested.set(false)
        _state.update {
            it.copy(
                sortByType = sortByType,
                boardTypes = types,
                busyState = AiwenBusyState(
                    message = "正在准备板书",
                    cancellable = lessons.size > 1
                )
            )
        }

        activeTaskJob = viewModelScope.launch {
            val exported = ArrayList<ExportedBoardPdf>()
            val doneKeys = HashSet<String>()
            val report = StringBuilder()
            var expired = false

            try {
                withContext(Dispatchers.IO) {
                    AiwenBoardPdfBuilder.clearExportCache(appContext.cacheDir)
                }

                for (i in lessons.indices) {
                    if (stopRequested.get()) break
                    val lesson = lessons[i]
                    val key = lessonKey(lesson)
                    val prefix = "${i + 1} / ${lessons.size}  ${lesson.title}\n"
                    try {
                        updateBusyMessage("${prefix}正在获取板书")
                        val boardJson = withContext(Dispatchers.IO) { client.board(lesson) }
                        val pdf = withContext(Dispatchers.IO) {
                            AiwenBoardPdfBuilder.writePdfToCache(
                                cacheDir = appContext.cacheDir,
                                lessonTitle = lesson.title,
                                boardData = boardJson,
                                sortByType = sortByType,
                                types = types,
                                onProgress = { stage -> updateBusyMessage(prefix + stage) }
                            )
                        }
                        exported.add(pdf)
                        doneKeys.add(key)
                    } catch (e: AiwenClassroomClient.Expired) {
                        throw e
                    } catch (e: Exception) {
                        report.append("\n").append(lesson.title).append(" · ").append(reason(e))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiwenClassroomClient.Expired) {
                expired = true
                report.append("\n").append(reason(e))
            } catch (e: Exception) {
                report.append("\n").append(reason(e))
            }

            val title = "已导出 ${doneKeys.size} / ${lessons.size} 节"
            if (stopRequested.get()) report.append("\n已停止后续课堂")
            if (exported.isNotEmpty()) {
                report.insert(0, "板书已生成至临时缓存，可直接去黑底反色、分享或按需保存到系统下载目录。\n")
            }

            _state.update { current ->
                current.copy(
                    busyState = null,
                    selectedKeys = current.selectedKeys - doneKeys,
                    authState = if (expired) {
                        AiwenAuthState.LoginFailed("登录已失效，请重新登录")
                    } else {
                        current.authState
                    },
                    batchResult = AiwenBatchResult(
                        isUpload = false,
                        title = title,
                        report = report.toString().trim(),
                        exportedPdfs = exported
                    )
                )
            }
            if (expired) client.clearSession()
        }
    }

    fun saveExportedPdfsToDownloads(context: Context) {
        val currentResult = _state.value.batchResult ?: return
        if (currentResult.exportedPdfs.isEmpty() || currentResult.isSavingToDownloads) return
        _state.update { it.copy(batchResult = currentResult.copy(isSavingToDownloads = true)) }

        viewModelScope.launch {
            var successCount = 0
            val errors = ArrayList<String>()
            withContext(Dispatchers.IO) {
                for (pdf in currentResult.exportedPdfs) {
                    val res = AiwenBoardPdfBuilder.savePdfToDownloads(context, pdf)
                    if (res.isSuccess) {
                        successCount++
                    } else {
                        errors.add("${pdf.lessonTitle}：${res.exceptionOrNull()?.message ?: "保存失败"}")
                    }
                }
            }
            val summary = if (errors.isEmpty()) {
                "已保存 $successCount 份 PDF 至「Download/${AiwenBoardPdfBuilder.DOWNLOAD_SUBDIR}」"
            } else {
                "已保存 $successCount / ${currentResult.exportedPdfs.size} 份；失败：${errors.joinToString("；")}"
            }
            _state.update { state ->
                val active = state.batchResult
                state.copy(
                    batchResult = active?.copy(
                        isSavingToDownloads = false,
                        savedSummary = summary
                    ),
                    toastMessage = summary
                )
            }
        }
    }

    fun dismissBatchResult() {
        _state.update { it.copy(batchResult = null) }
    }

    fun openEditLesson(lesson: Lesson) {
        if (_state.value.busyState != null) return
        _state.update {
            it.copy(
                editState = AiwenEditState(
                    lesson = lesson,
                    titleInput = lesson.title,
                    previewBitmap = getCachedCover(lesson)
                )
            )
        }
        requestCover(lesson)
    }

    fun updateEditTitle(newTitle: String) {
        _state.update { current ->
            val edit = current.editState ?: return@update current
            current.copy(editState = edit.copy(titleInput = newTitle.take(40)))
        }
    }

    fun selectReplacementCover(uri: Uri) {
        val edit = _state.value.editState ?: return
        _state.update { it.copy(editState = edit.copy(isProcessingImage = true)) }
        viewModelScope.launch {
            try {
                val (jpeg, preview) = withContext(Dispatchers.IO) {
                    val bytes = AiwenCoverStore.prepare(appContext.contentResolver, uri)
                    val bmp = AiwenCoverStore.decode(bytes, 800)
                    bytes to bmp
                }
                _state.update { current ->
                    val activeEdit = current.editState ?: return@update current
                    current.copy(
                        editState = activeEdit.copy(
                            replacementJpeg = jpeg,
                            previewBitmap = preview,
                            isProcessingImage = false
                        )
                    )
                }
            } catch (_: Exception) {
                _state.update { current ->
                    val activeEdit = current.editState
                    current.copy(
                        editState = activeEdit?.copy(isProcessingImage = false),
                        toastMessage = "无法读取这张图片，请重新选择"
                    )
                }
            }
        }
    }

    fun dismissEditLesson() {
        _state.update { it.copy(editState = null) }
    }

    fun saveEditLesson() {
        val edit = _state.value.editState ?: return
        val trimmedTitle = edit.titleInput.trim()
        if (trimmedTitle.isEmpty() || trimmedTitle.length > 40) {
            showToast("标题需要 1 至 40 个字")
            return
        }
        if (trimmedTitle == edit.lesson.title && edit.replacementJpeg == null) {
            dismissEditLesson()
            return
        }
        _state.update {
            it.copy(
                editState = null,
                busyState = AiwenBusyState(message = "正在保存课堂信息", cancellable = false)
            )
        }
        activeTaskJob = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    client.edit(edit.lesson, trimmedTitle, edit.replacementJpeg)
                }
                _state.update {
                    it.copy(
                        busyState = null,
                        toastMessage = "已保存"
                    )
                }
                loadLessonsInternal()
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiwenClassroomClient.Expired) {
                _state.update { it.copy(busyState = null) }
                handleSessionExpired()
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        busyState = null,
                        toastMessage = reason(e)
                    )
                }
            }
        }
    }

    fun consumeToast() {
        _state.update { it.copy(toastMessage = null) }
    }

    // ── Tab 切换与云盘/微课目录管理 ──────────────────────────────

    fun selectTab(tab: AiwenTab) {
        if (_state.value.activeTab == tab) return
        _state.update { it.copy(activeTab = tab) }
        if (_state.value.authState !is AiwenAuthState.Ready) return
        when (tab) {
            AiwenTab.HISTORY -> {
                if (_state.value.allLessons.isEmpty() && _state.value.listError == null && !_state.value.isLoadingLessons) {
                    refreshLessons()
                }
            }
            AiwenTab.MINI -> loadRootDirIfNeeded(AiwenTab.MINI, force = false)
            AiwenTab.CLOUD -> loadRootDirIfNeeded(AiwenTab.CLOUD, force = false)
        }
    }

    fun refreshCurrentTab() {
        when (_state.value.activeTab) {
            AiwenTab.HISTORY -> refreshLessons()
            AiwenTab.MINI -> refreshDirTab(AiwenTab.MINI)
            AiwenTab.CLOUD -> refreshDirTab(AiwenTab.CLOUD)
        }
    }

    private fun dirStateFor(tab: AiwenTab): CloudDirState = when (tab) {
        AiwenTab.MINI -> _state.value.miniState
        AiwenTab.CLOUD -> _state.value.cloudState
        AiwenTab.HISTORY -> CloudDirState()
    }

    private fun updateDirState(tab: AiwenTab, transform: (CloudDirState) -> CloudDirState) {
        _state.update { current ->
            when (tab) {
                AiwenTab.MINI -> current.copy(miniState = transform(current.miniState))
                AiwenTab.CLOUD -> current.copy(cloudState = transform(current.cloudState))
                AiwenTab.HISTORY -> current
            }
        }
    }

    private fun rootBreadcrumb(tab: AiwenTab): DirBreadcrumb? {
        val session = ( _state.value.authState as? AiwenAuthState.Ready )?.session ?: return null
        return when (tab) {
            AiwenTab.MINI -> session.myMiniDirId.takeIf { it.isNotEmpty() }?.let { DirBreadcrumb(it, "个人微课") }
            AiwenTab.CLOUD -> session.myFileDirId.takeIf { it.isNotEmpty() }?.let { DirBreadcrumb(it, "个人云盘") }
            AiwenTab.HISTORY -> null
        }
    }

    private fun loadRootDirIfNeeded(tab: AiwenTab, force: Boolean) {
        val current = dirStateFor(tab)
        if (!force && current.initialized && current.error == null) return
        if (_state.value.busyState != null) return
        activeTaskJob?.cancel()
        activeTaskJob = viewModelScope.launch {
            loadRootDirInternal(tab)
        }
    }

    private suspend fun loadRootDirInternal(tab: AiwenTab) {
        val root = rootBreadcrumb(tab)
        if (root == null) {
            updateDirState(tab) {
                it.copy(
                    isLoading = false,
                    initialized = true,
                    error = "当前账号未分配${tab.label}目录"
                )
            }
            return
        }
        val crumbs = dirStateFor(tab).breadcrumbs.ifEmpty { listOf(root) }
        val targetId = crumbs.last().dirId
        updateDirState(tab) { it.copy(breadcrumbs = crumbs) }
        loadDirectoryInternal(tab, targetId)
    }

    fun refreshDirTab(tab: AiwenTab) {
        if (_state.value.busyState != null) return
        if (!client.isLoggedIn) {
            retryLogin()
            return
        }
        val targetId = dirStateFor(tab).currentDirId ?: rootBreadcrumb(tab)?.dirId
        if (targetId == null) {
            loadRootDirIfNeeded(tab, force = true)
            return
        }
        activeTaskJob?.cancel()
        activeTaskJob = viewModelScope.launch {
            if (dirStateFor(tab).breadcrumbs.isEmpty()) {
                rootBreadcrumb(tab)?.let { root ->
                    updateDirState(tab) { it.copy(breadcrumbs = listOf(root)) }
                }
            }
            loadDirectoryInternal(tab, targetId)
        }
    }

    fun openFolder(tab: AiwenTab, folder: CloudItem) {
        if (!folder.isDir || _state.value.busyState != null) return
        val nextCrumbs = dirStateFor(tab).breadcrumbs + DirBreadcrumb(folder.id, folder.name)
        updateDirState(tab) { it.copy(breadcrumbs = nextCrumbs, query = "") }
        activeTaskJob?.cancel()
        activeTaskJob = viewModelScope.launch {
            loadDirectoryInternal(tab, folder.id)
        }
    }

    fun navigateToBreadcrumb(tab: AiwenTab, index: Int) {
        if (_state.value.busyState != null) return
        val crumbs = dirStateFor(tab).breadcrumbs
        if (index !in crumbs.indices || index == crumbs.lastIndex) return
        val nextCrumbs = crumbs.subList(0, index + 1)
        updateDirState(tab) { it.copy(breadcrumbs = nextCrumbs, query = "") }
        activeTaskJob?.cancel()
        activeTaskJob = viewModelScope.launch {
            loadDirectoryInternal(tab, nextCrumbs.last().dirId)
        }
    }

    fun navigateUpDirectory(tab: AiwenTab): Boolean {
        val crumbs = dirStateFor(tab).breadcrumbs
        if (crumbs.size <= 1) return false
        navigateToBreadcrumb(tab, crumbs.size - 2)
        return true
    }

    fun updateDirQuery(tab: AiwenTab, query: String) {
        updateDirState(tab) { it.copy(query = query) }
    }

    private suspend fun loadDirectoryInternal(tab: AiwenTab, dirId: String) {
        updateDirState(tab) { it.copy(isLoading = true, error = null) }
        try {
            val items = withContext(Dispatchers.IO) { client.listDir(dirId) }
            updateDirState(tab) {
                it.copy(
                    items = items,
                    isLoading = false,
                    error = null,
                    initialized = true
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AiwenClassroomClient.Expired) {
            updateDirState(tab) { it.copy(isLoading = false) }
            handleSessionExpired()
        } catch (e: Exception) {
            updateDirState(tab) {
                it.copy(
                    isLoading = false,
                    error = reason(e),
                    initialized = true
                )
            }
        }
    }

    fun createFolder(tab: AiwenTab, folderName: String) {
        if (_state.value.busyState != null) return
        val parentId = dirStateFor(tab).currentDirId ?: return
        val trimmed = folderName.trim()
        if (trimmed.isEmpty()) {
            showToast("请输入文件夹名称")
            return
        }
        _state.update {
            it.copy(busyState = AiwenBusyState(message = "正在新建文件夹…", cancellable = false))
        }
        activeTaskJob = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    client.createUserDir(parentId, trimmed)
                }
                _state.update { it.copy(busyState = null, toastMessage = "已新建文件夹「$trimmed」") }
                loadDirectoryInternal(tab, parentId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiwenClassroomClient.Expired) {
                _state.update { it.copy(busyState = null) }
                handleSessionExpired()
            } catch (e: Exception) {
                _state.update { it.copy(busyState = null, toastMessage = reason(e)) }
            }
        }
    }

    // ── 个人云盘：上传与下载 ─────────────────────────────────────

    fun uploadCloudFiles(uris: List<Uri>) {
        if (_state.value.busyState != null || uris.isEmpty()) return
        val dirId = _state.value.cloudState.currentDirId
        if (dirId.isNullOrEmpty()) {
            showToast("未获取到个人云盘目录")
            return
        }
        stopRequested.set(false)
        _state.update {
            it.copy(
                busyState = AiwenBusyState(
                    message = "正在准备上传文件…",
                    cancellable = uris.size > 1
                )
            )
        }
        activeTaskJob = viewModelScope.launch {
            var successCount = 0
            val errors = ArrayList<String>()
            var expired = false

            try {
                for (i in uris.indices) {
                    if (stopRequested.get()) break
                    val uri = uris[i]
                    val prefix = if (uris.size > 1) "${i + 1} / ${uris.size}  " else ""
                    try {
                        val picked = withContext(Dispatchers.IO) {
                            AiwenCloudFileHelper.inspectPickedFile(appContext.contentResolver, uri)
                        }
                        if (picked.size <= 0L) {
                            throw AiwenClassroomClient.Problem("无法读取文件或文件为空")
                        }
                        var lastPct = -1
                        updateBusyMessage("${prefix}正在上传 ${picked.displayName}\n0%")
                        withContext(Dispatchers.IO) {
                            client.uploadCloudFile(
                                dirId = dirId,
                                fileName = picked.displayName,
                                fileSize = picked.size,
                                mimeType = picked.mimeType,
                                openStream = {
                                    appContext.contentResolver.openInputStream(uri)
                                        ?: throw IOException("无法打开所选文件")
                                },
                                onProgress = { done, total ->
                                    val pct = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else 0
                                    if (pct != lastPct) {
                                        lastPct = pct
                                        updateBusyMessage(
                                            "${prefix}正在上传 ${picked.displayName}\n$pct%（${formatSizeMb(done)} / ${formatSizeMb(total)}）"
                                        )
                                    }
                                }
                            )
                        }
                        successCount++
                    } catch (e: AiwenClassroomClient.Expired) {
                        throw e
                    } catch (e: Exception) {
                        errors.add(reason(e))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiwenClassroomClient.Expired) {
                expired = true
            }

            _state.update { it.copy(busyState = null) }
            if (expired) {
                handleSessionExpired()
                return@launch
            }

            val summary = when {
                errors.isEmpty() -> "已成功上传 $successCount 个文件到个人云盘"
                successCount > 0 -> "已上传 $successCount / ${uris.size} 个文件；失败：${errors.first()}"
                else -> "上传失败：${errors.first()}"
            }
            showToast(summary)
            if (successCount > 0) {
                loadDirectoryInternal(AiwenTab.CLOUD, dirId)
            }
        }
    }

    fun downloadCloudFile(item: CloudItem) {
        if (_state.value.busyState != null) return
        if (!item.isDownloadable) {
            showToast("该文件暂不支持直接下载")
            return
        }
        _state.update {
            it.copy(
                busyState = AiwenBusyState(
                    message = "正在准备下载 ${item.downloadFileName}…",
                    cancellable = false
                )
            )
        }
        activeTaskJob = viewModelScope.launch {
            try {
                val downloaded = withContext(Dispatchers.IO) {
                    AiwenCloudFileHelper.clearDownloadCache(appContext.cacheDir)
                    val url = client.resolveFileDownloadUrl(item)
                    val (targetFile, displayName) = AiwenCloudFileHelper.createDownloadCacheFile(
                        appContext.cacheDir,
                        item.downloadFileName
                    )
                    var lastPct = -1
                    var lastBytesMark = 0L
                    client.downloadFileTo(url, targetFile) { done, total ->
                        if (total > 0) {
                            val pct = ((done * 100) / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                updateBusyMessage(
                                    "正在下载 $displayName\n$pct%（${formatSizeMb(done)} / ${formatSizeMb(total)}）"
                                )
                            }
                        } else if (done - lastBytesMark >= 256 * 1024) {
                            lastBytesMark = done
                            updateBusyMessage("正在下载 $displayName\n已下载 ${formatSizeMb(done)}")
                        }
                    }
                    DownloadedCloudFile(
                        file = targetFile,
                        displayName = displayName,
                        mimeType = AiwenCloudFileHelper.guessMimeType(displayName),
                        isPdf = item.isPdf
                    )
                }
                _state.update {
                    it.copy(
                        busyState = null,
                        downloadResult = DownloadResultDialogState(downloaded = downloaded)
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiwenClassroomClient.Expired) {
                _state.update { it.copy(busyState = null) }
                handleSessionExpired()
            } catch (e: Exception) {
                _state.update { it.copy(busyState = null, toastMessage = reason(e)) }
            }
        }
    }

    fun saveDownloadedCloudFileToDownloads(context: Context) {
        val active = _state.value.downloadResult ?: return
        if (active.isSavingToDownloads) return
        _state.update { it.copy(downloadResult = active.copy(isSavingToDownloads = true)) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                AiwenCloudFileHelper.saveToDownloads(context, active.downloaded)
            }
            val msg = result.fold(
                onSuccess = { path -> "已保存至「$path」" },
                onFailure = { err -> "保存失败：${err.message ?: "请检查存储空间"}" }
            )
            _state.update { current ->
                current.copy(
                    downloadResult = current.downloadResult?.copy(
                        isSavingToDownloads = false,
                        savedSummary = msg
                    ),
                    toastMessage = msg
                )
            }
        }
    }

    fun dismissDownloadResult() {
        _state.update { it.copy(downloadResult = null) }
    }

    // ── 个人微课：上传本地视频 & 生成分享外链 ────────────────────

    fun prepareUploadMiniVideo(uri: Uri) {
        if (_state.value.busyState != null) return
        _state.update {
            it.copy(busyState = AiwenBusyState(message = "正在读取视频信息…", cancellable = false))
        }
        viewModelScope.launch {
            try {
                val picked = withContext(Dispatchers.IO) {
                    AiwenCloudFileHelper.inspectPickedFile(appContext.contentResolver, uri, fallbackName = "微课视频.mp4")
                }
                if (picked.size <= 0L) {
                    throw AiwenClassroomClient.Problem("无法读取所选视频，请重新选择")
                }
                val defaultTitle = picked.displayName.substringBeforeLast('.').ifBlank { picked.displayName }.take(40)
                _state.update {
                    it.copy(
                        busyState = null,
                        uploadVideoDialog = UploadVideoDialogState(
                            pickedFile = picked,
                            titleInput = defaultTitle
                        )
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(busyState = null, toastMessage = reason(e)) }
            }
        }
    }

    fun updateUploadVideoTitle(title: String) {
        _state.update { current ->
            val dialog = current.uploadVideoDialog ?: return@update current
            current.copy(uploadVideoDialog = dialog.copy(titleInput = title.take(40)))
        }
    }

    fun dismissUploadVideoDialog() {
        _state.update { it.copy(uploadVideoDialog = null) }
    }

    fun confirmUploadMiniVideo() {
        val dialog = _state.value.uploadVideoDialog ?: return
        val dirId = _state.value.miniState.currentDirId
        if (dirId.isNullOrEmpty()) {
            showToast("未获取到个人微课目录")
            return
        }
        val title = dialog.titleInput.trim()
        if (title.isEmpty()) {
            showToast("请输入微课名称")
            return
        }
        val normalizedName = AiwenCloudFileHelper.normalizeMiniVideoName(title)
        val picked = dialog.pickedFile
        _state.update {
            it.copy(
                uploadVideoDialog = null,
                busyState = AiwenBusyState(
                    message = "正在上传微课「$title」\n0%",
                    cancellable = false
                )
            )
        }
        activeTaskJob = viewModelScope.launch {
            try {
                var lastPct = -1
                withContext(Dispatchers.IO) {
                    client.uploadMiniVideo(
                        dirId = dirId,
                        normalizedMp4Name = normalizedName,
                        fileSize = picked.size,
                        originalFileName = picked.displayName,
                        openStream = {
                            appContext.contentResolver.openInputStream(picked.uri)
                                ?: throw IOException("无法打开所选视频文件")
                        },
                        onProgress = { done, total ->
                            val pct = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else 0
                            if (pct != lastPct) {
                                lastPct = pct
                                updateBusyMessage(
                                    "正在上传微课「$title」\n$pct%（${formatSizeMb(done)} / ${formatSizeMb(total)}）"
                                )
                            }
                        }
                    )
                }
                _state.update {
                    it.copy(
                        busyState = null,
                        toastMessage = "微课「$title」已上传，平台转码/审核完成后即可播放"
                    )
                }
                loadDirectoryInternal(AiwenTab.MINI, dirId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiwenClassroomClient.Expired) {
                _state.update { it.copy(busyState = null) }
                handleSessionExpired()
            } catch (e: Exception) {
                _state.update { it.copy(busyState = null, toastMessage = reason(e)) }
            }
        }
    }

    fun openShareDialog(item: CloudItem) {
        if (item.isDir || _state.value.busyState != null) return
        _state.update {
            it.copy(
                shareDialog = ShareDialogState(
                    item = item,
                    titleInput = item.name,
                    expireDay = -1
                )
            )
        }
    }

    fun updateShareDialog(titleInput: String, expireDay: Int) {
        _state.update { current ->
            val dialog = current.shareDialog ?: return@update current
            current.copy(
                shareDialog = dialog.copy(
                    titleInput = titleInput.take(60),
                    expireDay = expireDay,
                    generatedUrl = null,
                    error = null
                )
            )
        }
    }

    fun generateShareLink() {
        val dialog = _state.value.shareDialog ?: return
        if (dialog.isGenerating) return
        _state.update {
            it.copy(shareDialog = dialog.copy(isGenerating = true, error = null))
        }
        viewModelScope.launch {
            try {
                val res = withContext(Dispatchers.IO) {
                    client.createShareLink(
                        item = dialog.item,
                        title = dialog.titleInput.trim().ifEmpty { dialog.item.name },
                        expireDay = dialog.expireDay
                    )
                }
                _state.update { current ->
                    current.copy(
                        shareDialog = current.shareDialog?.copy(
                            isGenerating = false,
                            generatedUrl = res.url,
                            error = null
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: AiwenClassroomClient.Expired) {
                _state.update { it.copy(shareDialog = null) }
                handleSessionExpired()
            } catch (e: Exception) {
                _state.update { current ->
                    current.copy(
                        shareDialog = current.shareDialog?.copy(
                            isGenerating = false,
                            error = reason(e)
                        )
                    )
                }
            }
        }
    }

    fun dismissShareDialog() {
        _state.update { it.copy(shareDialog = null) }
    }

    /**
     * 导出个人微课为本地 MP4：
     * - 录制微课（板书轨迹 + 录音）：离线拉取素材并在本机合成 H.264 + AAC 标准 MP4；
     * - 上传的视频微课：直接获取可下载 MP4 地址并流式下载。
     */
    fun exportMiniLectureMp4(item: CloudItem) {
        if (item.isDir || _state.value.busyState != null) return
        if (!item.canExportMiniMp4) {
            showToast("该类型微课暂不支持导出 MP4")
            return
        }
        stopRequested.set(false)
        val initialTitle = item.name.ifBlank { "微课" }
        _state.update {
            it.copy(
                busyState = AiwenBusyState(
                    message = "正在读取「$initialTitle」信息…",
                    cancellable = true,
                    cancelLabel = "取消导出",
                    interruptOnStop = true
                )
            )
        }
        activeTaskJob = viewModelScope.launch {
            try {
                val downloaded = runInterruptible(Dispatchers.IO) {
                    AiwenCloudFileHelper.clearDownloadCache(appContext.cacheDir)
                    val detail = client.getFileInfo(item.id)
                    val effectiveType = detail.type
                    val isVideo = effectiveType in setOf(2, 10, 20) || (item.isVideoMini && effectiveType !in setOf(3, 4))

                    if (isVideo) {
                        updateBusyMessage("正在获取视频下载地址…")
                        val url = client.getUploadedVideoDownloadUrl(item, detail)
                        val targetName = AiwenCloudFileHelper.normalizeMiniVideoName(detail.name.ifBlank { item.name })
                        val (targetFile, safeName) = AiwenCloudFileHelper.createDownloadCacheFile(
                            appContext.cacheDir,
                            targetName
                        )
                        var lastPct = -1
                        var lastBytes = 0L
                        client.downloadFileTo(url, targetFile) { done, total ->
                            if (total > 0) {
                                val pct = ((done * 100) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    updateBusyMessage(
                                        "正在下载视频「$initialTitle」\n$pct%（${formatSizeMb(done)} / ${formatSizeMb(total)}）"
                                    )
                                }
                            } else if (done - lastBytes >= 256 * 1024) {
                                lastBytes = done
                                updateBusyMessage("正在下载视频「$initialTitle」\n已下载 ${formatSizeMb(done)}")
                            }
                        }
                        DownloadedCloudFile(
                            file = targetFile,
                            displayName = safeName,
                            mimeType = "video/mp4",
                            isPdf = false,
                            isVideo = true,
                            subDir = AiwenCloudFileHelper.MINI_VIDEO_SUBDIR,
                            durationMs = maxOf(detail.durationSec, item.duration) * 1000L
                        )
                    } else {
                        val exported = AiwenMiniMp4Exporter.exportRecordedMini(
                            client = client,
                            item = item,
                            detail = detail,
                            cacheDir = appContext.cacheDir,
                            onProgress = { progress ->
                                val pctSuffix = progress.percent?.let { "\n$it%" } ?: ""
                                updateBusyMessage("${progress.stage}$pctSuffix")
                            }
                        )
                        DownloadedCloudFile(
                            file = exported.mp4File,
                            displayName = exported.displayName,
                            mimeType = "video/mp4",
                            isPdf = false,
                            isVideo = true,
                            subDir = AiwenCloudFileHelper.MINI_VIDEO_SUBDIR,
                            durationMs = exported.durationMs
                        )
                    }
                }
                _state.update {
                    it.copy(
                        busyState = null,
                        downloadResult = DownloadResultDialogState(downloaded = downloaded)
                    )
                }
            } catch (e: CancellationException) {
                _state.update { it.copy(busyState = null, toastMessage = "已取消导出") }
            } catch (e: InterruptedIOException) {
                _state.update { it.copy(busyState = null, toastMessage = "已取消导出") }
            } catch (e: AiwenClassroomClient.Expired) {
                _state.update { it.copy(busyState = null) }
                handleSessionExpired()
            } catch (e: Exception) {
                _state.update { it.copy(busyState = null, toastMessage = reason(e)) }
            }
        }
    }

    private fun formatSizeMb(bytes: Long): String {
        if (bytes < 1024L * 1024L) {
            return String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0)
        }
        return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
    }

    private fun showToast(msg: String) {
        _state.update { it.copy(toastMessage = msg) }
    }

    private fun updateBusyMessage(label: String) {
        if (stopRequested.get()) return
        _state.update { current ->
            val busy = current.busyState ?: return@update current
            current.copy(busyState = busy.copy(message = label))
        }
    }

    private fun markLessonState(key: String, uploaded: Boolean, uncertain: Boolean) {
        _state.update { current ->
            current.copy(
                allLessons = current.allLessons.map { lesson ->
                    if (lessonKey(lesson) == key) {
                        lesson.copy(uploaded = uploaded, uncertain = uncertain)
                    } else {
                        lesson
                    }
                }
            )
        }
    }

    private fun handleSessionExpired() {
        client.clearSession()
        _state.update {
            it.copy(
                isLoadingLessons = false,
                authState = AiwenAuthState.LoginFailed("登录已失效，请重新登录")
            )
        }
    }

    private fun dayStartMillis(day: LocalDate): Long =
        day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun dayEndMillis(day: LocalDate): Long =
        day.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() - 1L

    private fun reason(e: Exception): String = when (e) {
        is AiwenClassroomClient.Problem -> e.message ?: "操作未完成"
        is SocketTimeoutException -> "连接超时"
        is IOException -> "网络或文件读写失败，请检查网络和存储空间"
        is JSONException -> "爱问云返回的数据格式有变化"
        else -> "操作未完成，请稍后重试"
    }

    private fun cancelCoverJobs() {
        activeCoverJobs.forEach { it.cancel() }
        activeCoverJobs.clear()
    }

    private fun clearCoverCaches() {
        coverCache.evictAll()
        coverFetching.clear()
        coverUnavailable.clear()
    }

    override fun onCleared() {
        stopRequested.set(true)
        activeTaskJob?.cancel()
        cancelCoverJobs()
        clearCoverCaches()
        super.onCleared()
    }
}
