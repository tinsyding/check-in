package com.jf.checkin.ui.aiwen

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jf.checkin.data.remote.AiwenClassroomClient
import com.jf.checkin.data.remote.AiwenClassroomClient.Lesson
import com.jf.checkin.data.remote.AiwenClassroomClient.SessionInfo
import com.jf.checkin.data.remote.AiwenCoverStore
import com.jf.checkin.data.repository.AiwenCredentialVault
import com.jf.checkin.logic.aiwen.AiwenBoardPdfBuilder
import com.jf.checkin.logic.aiwen.AiwenBoardPdfBuilder.BoardTypeSelection
import com.jf.checkin.logic.aiwen.AiwenBoardPdfBuilder.ExportedBoardPdf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.IOException
import java.net.SocketTimeoutException
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

sealed interface AiwenAuthState {
    data object MissingCredentials : AiwenAuthState
    data object LoggingIn : AiwenAuthState
    data class Ready(val session: SessionInfo) : AiwenAuthState
    data class LoginFailed(val message: String) : AiwenAuthState
}

data class AiwenBusyState(
    val message: String,
    val cancellable: Boolean,
    val stopping: Boolean = false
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
                    listError = null
                )
            }
            return
        }

        if (client.hasValidSessionFor(credVersion)) {
            val session = client.sessionInfo!!
            val needInitialLoad = _state.value.authState !is AiwenAuthState.Ready ||
                (_state.value.allLessons.isEmpty() && _state.value.listError == null && !_state.value.isLoadingLessons)
            _state.update { it.copy(authState = AiwenAuthState.Ready(session)) }
            if (needInitialLoad) {
                refreshLessons()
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
                listError = null
            )
        }

        activeTaskJob = viewModelScope.launch {
            try {
                val deviceId = vault.getOrCreateDeviceId()
                val session = withContext(Dispatchers.IO) {
                    client.login(creds.username, creds.password, deviceId, credVersion)
                }
                _state.update { it.copy(authState = AiwenAuthState.Ready(session)) }
                loadLessonsInternal()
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
        _state.update { current ->
            val busy = current.busyState ?: return@update current
            current.copy(
                busyState = busy.copy(
                    stopping = true,
                    message = "处理完当前课堂后停止…"
                )
            )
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
