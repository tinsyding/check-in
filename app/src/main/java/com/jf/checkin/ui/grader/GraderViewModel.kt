package com.jf.checkin.ui.grader

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jf.checkin.data.model.GraderAnalyticsClass
import com.jf.checkin.data.model.GraderAnalyticsHomework
import com.jf.checkin.data.model.GraderAnalyticsOverview
import com.jf.checkin.data.model.GraderAnalyticsStudent
import com.jf.checkin.data.model.GraderAnswerFile
import com.jf.checkin.data.model.GraderAnswerKey
import com.jf.checkin.data.model.GraderAuthStatus
import com.jf.checkin.data.model.GraderCardEdit
import com.jf.checkin.data.model.GraderHomework
import com.jf.checkin.data.model.GraderIgnoredHomework
import com.jf.checkin.data.model.GraderJobStatus
import com.jf.checkin.data.model.GraderModelOption
import com.jf.checkin.data.model.GraderQuestionItem
import com.jf.checkin.data.model.GraderReview
import com.jf.checkin.data.model.GraderReviewCard
import com.jf.checkin.data.model.GraderUserInfo
import com.jf.checkin.data.model.GraderWatcherConfig
import com.jf.checkin.data.model.GraderWatcherSnapshot
import com.jf.checkin.data.remote.GraderApiClient
import com.jf.checkin.data.repository.AiwenCredentialVault
import com.jf.checkin.data.repository.GraderCredentialVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

enum class GraderLightFilter(val key: String, val label: String) {
    ALL("all", "全部"),
    RED("red", "红灯"),
    YELLOW("yellow", "黄灯"),
    GREEN("green", "绿灯")
}

enum class GraderAnalyticsTab(val key: String, val label: String) {
    HOMEWORK("homework", "单份作业"),
    CLASS("class", "班级汇总"),
    STUDENT("student", "学生档案")
}

data class GraderUiState(
    val isConnected: Boolean = false,
    val needsLogin: Boolean = true,
    val isInitializing: Boolean = false,
    val isLoggingIn: Boolean = false,
    val serverUrl: String = "",
    val savedUsername: String = "",
    val user: GraderUserInfo? = null,
    val auth: GraderAuthStatus = GraderAuthStatus(loggedIn = false),
    val hasLocalAiwenCreds: Boolean = false,
    val models: List<GraderModelOption> = emptyList(),
    val selectedModel: String = "",
    val concurrency: Int = 2,
    val learnedKeys: List<GraderAnswerKey> = emptyList(),
    val answerFiles: List<GraderAnswerFile> = emptyList(),
    val watcher: GraderWatcherSnapshot = GraderWatcherSnapshot(),

    // 作业列表与筛选
    val homeworks: List<GraderHomework> = emptyList(),
    val isLoadingHomeworks: Boolean = false,
    val homeworksError: String? = null,
    val lookbackDays: Int = 30,
    val includeAllHomeworks: Boolean = false,
    val groupMode: String = "class", // "class" | "task"
    val searchQuery: String = "",
    val courseFilter: String = "",
    val multiSelectMode: Boolean = false,
    val multiSelectedIds: Set<String> = emptySet(),
    val ignoredCount: Int = 0,
    val ignoredHomeworks: List<GraderIgnoredHomework> = emptyList(),
    val isLoadingIgnored: Boolean = false,

    // 学情与班级错题分析
    val showAnalytics: Boolean = false,
    val analyticsTab: GraderAnalyticsTab = GraderAnalyticsTab.HOMEWORK,
    val analyticsOverview: GraderAnalyticsOverview = GraderAnalyticsOverview(),
    val selectedAnalyticsZid: String = "",
    val selectedAnalyticsClass: String = "",
    val selectedAnalyticsStudentId: String = "",
    val analyticsGroupMode: String = "sub",
    val analyticsClassDays: Int = 30,
    val analyticsExportAnonymous: Boolean = true,
    val analyticsHomework: GraderAnalyticsHomework? = null,
    val analyticsClass: GraderAnalyticsClass? = null,
    val analyticsStudent: GraderAnalyticsStudent? = null,
    val expandedAnalyticsQids: Set<String> = emptySet(),
    val isLoadingAnalytics: Boolean = false,
    val analyticsError: String? = null,
    val isRunningAnalyticsAi: Boolean = false,
    val isPushingAnalyticsTg: Boolean = false,
    val isExportingAnalytics: Boolean = false,

    // 选中的作业 & 批改配置
    val selectedHomework: GraderHomework? = null,
    val selectedAnswerKeyId: String = "",
    val extraInstructions: String = "",
    val autoCommitEach: Boolean = false,
    val autoCommitLights: List<String> = listOf("green", "yellow"),
    val configExpanded: Boolean = true,

    // 审阅草稿与脏状态
    val review: GraderReview? = null,
    val isLoadingReview: Boolean = false,
    val isSavingReview: Boolean = false,
    val lightFilter: GraderLightFilter = GraderLightFilter.ALL,
    val collapseGreen: Boolean = false,
    val collapsedCardSids: Set<String> = emptySet(),
    val archiveExpandedZid: String = "",
    val dirtyEdits: Map<String, GraderCardEdit> = emptyMap(),

    // 后台任务轮询
    val activeJob: GraderJobStatus? = null,
    val jobTitle: String = "",
    val jobLogs: List<String> = emptyList(),
    val logsExpanded: Boolean = false,

    // 杂项状态
    val isUploadingAnswer: Boolean = false,
    val isSyncingAiwenAuth: Boolean = false,
    val isUpdatingWatcher: Boolean = false,
    val isTestingWebhook: Boolean = false,
    val isBindingTg: Boolean = false,
    val isTestingTg: Boolean = false,
    val toastMessage: String? = null
) {
    val isJobRunning: Boolean
        get() = activeJob?.status == "running"

    val bearerToken: String
        get() = ""
}

class GraderViewModel(
    application: Application,
    private val vault: GraderCredentialVault,
    private val api: GraderApiClient,
    private val aiwenVault: AiwenCredentialVault
) : AndroidViewModel(application) {

    private val _state = MutableStateFlow(
        GraderUiState(
            serverUrl = vault.serverUrl,
            savedUsername = vault.load()?.username.orEmpty(),
            hasLocalAiwenCreds = aiwenVault.hasCredentials(),
            lookbackDays = vault.lookbackDays,
            includeAllHomeworks = vault.includeAllHomeworks,
            groupMode = vault.groupMode,
            autoCommitEach = vault.autoCommitEach,
            autoCommitLights = vault.autoCommitLights,
            selectedModel = vault.selectedModel,
            concurrency = vault.concurrency,
            needsLogin = vault.load()?.isConfigured != true
        )
    )
    val state: StateFlow<GraderUiState> = _state.asStateFlow()

    private var pollJob: Job? = null
    private var tgBindPollJob: Job? = null
    private var lastLogSeq: Int = 0
    private var lastCompletedStudents: Int = 0
    private var lastAutoCommitted: Int = 0
    private var lastBatchDoneCount: Int = 0
    private var lastRefreshZid: String = ""
    private var didBootstrap = false

    fun bearerToken(): String = api.currentBearerToken()

    fun resolveWorkfileUrl(relativePath: String): String = api.resolveWorkfileUrl(relativePath)

    fun consumeToast() {
        _state.update { it.copy(toastMessage = null) }
    }

    private fun toast(msg: String) {
        _state.update { it.copy(toastMessage = msg) }
    }

    fun onScreenOpened() {
        _state.update { it.copy(hasLocalAiwenCreds = aiwenVault.hasCredentials()) }
        if (didBootstrap && _state.value.isConnected) {
            return
        }
        val cfg = vault.load()
        if (cfg != null && cfg.isConfigured) {
            didBootstrap = true
            bootstrapWorkspace()
        } else {
            _state.update { it.copy(needsLogin = true, isConnected = false) }
        }
    }

    fun loginToServer(serverUrl: String, username: String, password: String) {
        if (_state.value.isLoggingIn) return
        val normUrl = vault.normalizeServerUrl(serverUrl)
        if (normUrl.isBlank()) {
            toast("请输入云端工作台服务器地址")
            return
        }
        if (username.isBlank() || password.isBlank()) {
            toast("请输入工作台账号和密码")
            return
        }
        _state.update { it.copy(isLoggingIn = true, serverUrl = normUrl, savedUsername = username.trim()) }
        viewModelScope.launch {
            try {
                api.login(normUrl, username.trim(), password)
                _state.update { it.copy(isLoggingIn = false, needsLogin = false) }
                didBootstrap = true
                bootstrapWorkspace()
                toast("已连接到云端工作台")
            } catch (e: Exception) {
                _state.update { it.copy(isLoggingIn = false) }
                toast("登录失败：${e.message ?: "请检查地址与账密"}")
            }
        }
    }

    fun logoutFromServer() {
        stopPolling()
        tgBindPollJob?.cancel()
        tgBindPollJob = null
        didBootstrap = false
        viewModelScope.launch {
            api.logout()
            _state.update {
                it.copy(
                    isConnected = false,
                    needsLogin = true,
                    user = null,
                    homeworks = emptyList(),
                    ignoredCount = 0,
                    ignoredHomeworks = emptyList(),
                    selectedHomework = null,
                    showAnalytics = false,
                    analyticsHomework = null,
                    analyticsClass = null,
                    analyticsStudent = null,
                    review = null,
                    dirtyEdits = emptyMap(),
                    activeJob = null,
                    jobLogs = emptyList()
                )
            }
            toast("已退出工作台账号")
        }
    }

    fun bootstrapWorkspace() {
        if (_state.value.isInitializing) return
        _state.update { it.copy(isInitializing = true, homeworksError = null) }
        viewModelScope.launch {
            try {
                val init = api.fetchInit()
                val preferredModel = when {
                    !init.user.isAdmin -> init.defaultModel
                    vault.selectedModel.isNotBlank() && init.models.any { it.id == vault.selectedModel } -> vault.selectedModel
                    init.defaultModel.isNotBlank() -> init.defaultModel
                    else -> init.models.firstOrNull()?.id.orEmpty()
                }
                _state.update {
                    it.copy(
                        isInitializing = false,
                        isConnected = true,
                        needsLogin = false,
                        user = init.user,
                        auth = init.auth,
                        models = init.models,
                        selectedModel = preferredModel,
                        learnedKeys = init.learnedKeys,
                        answerFiles = init.answerFiles,
                        watcher = init.watcher,
                        hasLocalAiwenCreds = aiwenVault.hasCredentials()
                    )
                }
                if (init.activeJob != null && init.activeJob.status == "running") {
                    val aj = init.activeJob
                    val title = if (aj.kind == "run_batch") {
                        "批量批改 (${aj.batchTotal} 份)"
                    } else {
                        "批改中 · ${aj.currentLabel.ifBlank { aj.zuoyeId }}"
                    }
                    startPollingJob(aj.id, title)
                }
                refreshHomeworks(forceRefresh = false)
            } catch (e: GraderApiClient.AuthRequiredException) {
                _state.update { it.copy(isInitializing = false, isConnected = false, needsLogin = true) }
                toast(e.message ?: "登录已失效，请重新登录")
            } catch (e: Exception) {
                _state.update { it.copy(isInitializing = false, homeworksError = e.message ?: "连接失败") }
                toast("初始化失败：${e.message}")
            }
        }
    }

    fun refreshHomeworks(forceRefresh: Boolean = true, silent: Boolean = false) {
        val cur = _state.value
        if (!cur.isConnected && !cur.isInitializing) return
        if (!silent) {
            _state.update { it.copy(isLoadingHomeworks = true, homeworksError = null) }
        }
        viewModelScope.launch {
            try {
                val res = api.fetchHomeworksWithMeta(
                    days = _state.value.lookbackDays,
                    includeAll = _state.value.includeAllHomeworks,
                    forceRefresh = forceRefresh
                )
                val items = res.items
                _state.update { st ->
                    val validIds = items.map { it.zuoyeId }.toSet()
                    val keptMulti = st.multiSelectedIds.filter { it in validIds }.toSet()
                    val updatedSelected = st.selectedHomework?.let { sel ->
                        items.find { it.zuoyeId == sel.zuoyeId }
                            ?: if (!st.includeAllHomeworks) sel.copy(ungraded = 0) else sel
                    }
                    st.copy(
                        homeworks = items,
                        ignoredCount = res.ignoredCount,
                        isLoadingHomeworks = false,
                        homeworksError = null,
                        multiSelectedIds = keptMulti,
                        selectedHomework = updatedSelected
                    )
                }
            } catch (e: GraderApiClient.AuthRequiredException) {
                _state.update { it.copy(isLoadingHomeworks = false, needsLogin = true, isConnected = false) }
                toast("登录已失效，请重新登录")
            } catch (e: Exception) {
                _state.update { it.copy(isLoadingHomeworks = false, homeworksError = e.message) }
                if (!silent) toast("拉取作业列表失败：${e.message}")
            }
        }
    }

    fun setLookbackDays(days: Int) {
        vault.lookbackDays = days
        _state.update { it.copy(lookbackDays = days) }
        refreshHomeworks(forceRefresh = true)
    }

    fun setIncludeAllHomeworks(includeAll: Boolean) {
        vault.includeAllHomeworks = includeAll
        _state.update { it.copy(includeAllHomeworks = includeAll) }
        refreshHomeworks(forceRefresh = false)
    }

    fun setGroupMode(mode: String) {
        val norm = if (mode == "task") "task" else "class"
        vault.groupMode = norm
        _state.update { it.copy(groupMode = norm) }
    }

    fun setSearchQuery(q: String) {
        _state.update { it.copy(searchQuery = q) }
    }

    fun setCourseFilter(courseCode: String) {
        _state.update { it.copy(courseFilter = courseCode) }
    }

    fun toggleMultiSelectMode() {
        _state.update {
            val next = !it.multiSelectMode
            it.copy(
                multiSelectMode = next,
                multiSelectedIds = if (next) it.multiSelectedIds else emptySet()
            )
        }
    }

    fun toggleMultiSelectHomework(zuoyeId: String) {
        _state.update { st ->
            val next = st.multiSelectedIds.toMutableSet()
            if (!next.add(zuoyeId)) next.remove(zuoyeId)
            st.copy(multiSelectedIds = next)
        }
    }

    fun selectAllVisiblePending(visible: List<GraderHomework>) {
        val pending = visible.filter { it.ungraded > 0 }
        val targets = if (pending.isNotEmpty()) pending else visible
        _state.update { it.copy(multiSelectedIds = it.multiSelectedIds + targets.map { hw -> hw.zuoyeId }) }
    }

    fun clearMultiSelection() {
        _state.update { it.copy(multiSelectedIds = emptySet()) }
    }

    fun selectHomework(hw: GraderHomework) {
        val matchedKey = findMatchedLearnedKey(hw, _state.value.learnedKeys)
        _state.update {
            it.copy(
                selectedHomework = hw,
                selectedAnswerKeyId = matchedKey?.keyId.orEmpty(),
                extraInstructions = "",
                review = null,
                dirtyEdits = emptyMap(),
                lightFilter = GraderLightFilter.ALL,
                collapsedCardSids = emptySet(),
                archiveExpandedZid = "",
                configExpanded = !hw.hasDrafts
            )
        }
        // 并行加载作业布置原文与本地草稿
        viewModelScope.launch {
            if (hw.assignmentPrompt.isBlank()) {
                try {
                    val prompt = api.fetchHomeworkPrompt(hw.zuoyeId)
                    if (prompt.isNotBlank()) {
                        _state.update { st ->
                            val curSel = st.selectedHomework
                            st.copy(
                                selectedHomework = if (curSel?.zuoyeId == hw.zuoyeId) curSel.copy(assignmentPrompt = prompt) else curSel,
                                homeworks = st.homeworks.map { item ->
                                    if (item.zuoyeId == hw.zuoyeId) item.copy(assignmentPrompt = prompt) else item
                                }
                            )
                        }
                    }
                } catch (_: Exception) {
                }
            }
        }
        loadReview(hw.zuoyeId, preserveFilter = false, preserveDirty = false)
    }

    fun closeHomeworkDetail() {
        _state.update {
            it.copy(
                selectedHomework = null,
                review = null,
                dirtyEdits = emptyMap(),
                lightFilter = GraderLightFilter.ALL
            )
        }
    }

    fun setSelectedAnswerKey(keyId: String) {
        _state.update { it.copy(selectedAnswerKeyId = keyId) }
    }

    fun setSelectedModel(modelId: String) {
        if (_state.value.user?.isAdmin == false) return
        vault.selectedModel = modelId
        _state.update { it.copy(selectedModel = modelId) }
    }

    fun setConcurrency(n: Int) {
        val clamped = n.coerceIn(1, 3)
        vault.concurrency = clamped
        _state.update { it.copy(concurrency = clamped) }
    }

    fun setExtraInstructions(text: String) {
        _state.update { it.copy(extraInstructions = text) }
    }

    fun toggleConfigExpanded() {
        _state.update { it.copy(configExpanded = !it.configExpanded) }
    }

    fun toggleLogsExpanded() {
        _state.update { it.copy(logsExpanded = !it.logsExpanded) }
    }

    fun toggleAutoCommitEach() {
        val next = !_state.value.autoCommitEach
        vault.autoCommitEach = next
        _state.update { it.copy(autoCommitEach = next) }
        pushAutoCommitUpdateIfRunning(next, _state.value.autoCommitLights)
    }

    fun toggleAutoCommitLight(light: String) {
        val cur = _state.value.autoCommitLights.toMutableList()
        if (light in cur) {
            if (cur.size <= 1) {
                toast("至少保留一种自动提交灯色")
                return
            }
            cur.remove(light)
        } else {
            cur.add(light)
        }
        val ordered = listOf("green", "yellow", "red").filter { it in cur }
        vault.autoCommitLights = ordered
        _state.update { it.copy(autoCommitLights = ordered) }
        pushAutoCommitUpdateIfRunning(_state.value.autoCommitEach, ordered)
    }

    private fun pushAutoCommitUpdateIfRunning(enabled: Boolean, lights: List<String>) {
        val job = _state.value.activeJob ?: return
        if (job.status != "running" || (job.kind != "run" && job.kind != "run_batch")) return
        viewModelScope.launch {
            try {
                api.updateJobAutoCommit(job.id, enabled, lights)
                toast(if (enabled) "已开启运行中自动提交" else "已关闭运行中自动提交")
            } catch (e: Exception) {
                toast("同步自动提交设置失败：${e.message}")
            }
        }
    }

    fun loadReview(zuoyeId: String, preserveFilter: Boolean = true, preserveDirty: Boolean = false, silent: Boolean = false) {
        if (!silent) {
            _state.update { it.copy(isLoadingReview = true) }
        }
        viewModelScope.launch {
            try {
                val rev = api.fetchReview(zuoyeId)
                _state.update { st ->
                    val sameHw = st.review?.zuoyeId == zuoyeId
                    val keepDirty = sameHw && preserveDirty
                    st.copy(
                        review = rev,
                        isLoadingReview = false,
                        dirtyEdits = if (keepDirty) st.dirtyEdits else emptyMap(),
                        lightFilter = if (sameHw && preserveFilter) st.lightFilter else GraderLightFilter.ALL,
                        configExpanded = if (!silent && rev.exists && rev.cards.isNotEmpty()) false else st.configExpanded
                    )
                }
            } catch (e: Exception) {
                _state.update { it.copy(isLoadingReview = false) }
                if (!silent) toast("加载草稿失败：${e.message}")
            }
        }
    }

    fun setLightFilter(filter: GraderLightFilter) {
        _state.update { it.copy(lightFilter = filter) }
    }

    fun toggleCollapseGreen() {
        _state.update { it.copy(collapseGreen = !it.collapseGreen) }
    }

    fun toggleCardCollapsed(studentId: String) {
        _state.update { st ->
            val next = st.collapsedCardSids.toMutableSet()
            if (!next.add(studentId)) next.remove(studentId)
            st.copy(collapsedCardSids = next)
        }
    }

    fun toggleArchiveExpanded(zuoyeId: String) {
        _state.update { st ->
            st.copy(archiveExpandedZid = if (st.archiveExpandedZid == zuoyeId) "" else zuoyeId)
        }
    }

    fun effectiveCard(card: GraderReviewCard): GraderReviewCard {
        val edit = _state.value.dirtyEdits[card.studentId] ?: return card
        val cCnt = edit.questions.count { it.verdict == "correct" }
        val hCnt = edit.questions.count { it.verdict == "half" || it.verdict == "partial" }
        val wCnt = edit.questions.count { it.verdict == "wrong" || it.verdict == "missing" }
        val updatedPreviews = card.previews.map { pg ->
            val rot = edit.pageRotations[pg.page]
            if (rot != null) pg.copy(rotateDeg = rot) else pg
        }
        return card.copy(
            skip = edit.skip,
            score = edit.score,
            grade = edit.grade,
            needsRevision = edit.needsRevision,
            comment = edit.comment,
            questions = edit.questions,
            previews = updatedPreviews,
            correctCount = if (edit.questions.isNotEmpty()) cCnt else card.correctCount,
            halfCount = if (edit.questions.isNotEmpty()) hCnt else card.halfCount,
            wrongCount = if (edit.questions.isNotEmpty()) wCnt else card.wrongCount
        )
    }

    private fun baseEditFor(card: GraderReviewCard): GraderCardEdit {
        return _state.value.dirtyEdits[card.studentId] ?: GraderCardEdit(
            studentId = card.studentId,
            skip = card.skip,
            score = card.score,
            autoScore = card.autoScore,
            scoreManual = false,
            grade = card.grade,
            needsRevision = card.needsRevision,
            comment = card.comment,
            questions = card.questions,
            pageRotations = card.previews.associate { it.page to it.rotateDeg }
        )
    }

    fun updateCardEdit(card: GraderReviewCard, transform: (GraderCardEdit) -> GraderCardEdit) {
        if (card.isCommitted) return
        val next = transform(baseEditFor(card))
        _state.update { st ->
            st.copy(dirtyEdits = st.dirtyEdits + (card.studentId to next))
        }
    }

    fun updateQuestionVerdict(card: GraderReviewCard, qIndex: Int, newVerdict: String) {
        updateCardEdit(card) { ed ->
            val updatedQs = ed.questions.map { q ->
                if (q.index == qIndex) q.copy(verdict = newVerdict) else q
            }
            val cCnt = updatedQs.count { it.verdict == "correct" }
            val hCnt = updatedQs.count { it.verdict == "half" || it.verdict == "partial" }
            val wCnt = updatedQs.count { it.verdict == "wrong" || it.verdict == "missing" }
            val calc = GraderCardEdit.calcOfficialScore(cCnt, wCnt, hCnt)
            ed.copy(
                questions = updatedQs,
                score = if (!ed.scoreManual && calc >= 0) calc else ed.score
            )
        }
    }

    fun rotateCardPage(card: GraderReviewCard, pageNo: Int) {
        updateCardEdit(card) { ed ->
            val curRot = ed.pageRotations[pageNo] ?: 0
            val nextRot = (curRot + 90) % 360
            ed.copy(pageRotations = ed.pageRotations + (pageNo to nextRot))
        }
        toast("第 $pageNo 页已标记旋转，点击「保存修改」重新生成预演")
    }

    fun savePendingEdits(onSaved: (() -> Unit)? = null) {
        val rev = _state.value.review ?: return
        val edits = _state.value.dirtyEdits.values.toList()
        if (edits.isEmpty()) {
            onSaved?.invoke()
            return
        }
        if (_state.value.isSavingReview) return
        _state.update { it.copy(isSavingReview = true) }
        viewModelScope.launch {
            try {
                val updated = api.savePlanEdits(rev.zuoyeId, edits)
                _state.update {
                    it.copy(
                        review = updated,
                        dirtyEdits = emptyMap(),
                        isSavingReview = false
                    )
                }
                toast("已保存 ${edits.size} 位学生的修改并重建草稿")
                onSaved?.invoke()
            } catch (e: Exception) {
                _state.update { it.copy(isSavingReview = false) }
                toast("保存失败：${e.message}")
            }
        }
    }

    // ---------------------------------------------------------------- 启动批改 / 批量批改 / 提交

    fun startSingleRun() {
        val st = _state.value
        val hw = st.selectedHomework ?: return
        if (st.isJobRunning) return
        viewModelScope.launch {
            try {
                val jid = api.startRun(
                    hw = hw,
                    answerKeyId = st.selectedAnswerKeyId,
                    answerFiles = emptyList(),
                    extraInstructions = st.extraInstructions,
                    model = st.selectedModel,
                    concurrency = st.concurrency,
                    autoCommitEach = st.autoCommitEach,
                    autoCommitLights = st.autoCommitLights
                )
                val title = if (st.autoCommitEach) {
                    "批改并自动提交 · ${hw.groupName.ifBlank { hw.title }}"
                } else {
                    "批改中 · ${hw.groupName.ifBlank { hw.title }}"
                }
                _state.update { it.copy(configExpanded = false) }
                startPollingJob(jid, title, runZuoyeId = hw.zuoyeId)
            } catch (e: Exception) {
                toast("启动批改失败：${e.message}")
            }
        }
    }

    fun startBatchRun(selectedList: List<GraderHomework>) {
        val st = _state.value
        if (selectedList.isEmpty() || st.isJobRunning) return
        viewModelScope.launch {
            try {
                val jid = api.startBatchRun(
                    items = selectedList,
                    matchedKeyIdProvider = { hw -> findMatchedLearnedKey(hw, st.learnedKeys)?.keyId.orEmpty() },
                    extraInstructions = st.extraInstructions,
                    model = st.selectedModel,
                    concurrency = st.concurrency,
                    autoCommitEach = st.autoCommitEach,
                    autoCommitLights = st.autoCommitLights
                )
                _state.update { it.copy(multiSelectMode = false, multiSelectedIds = emptySet()) }
                startPollingJob(jid, "批量批改 (${selectedList.size} 份)")
            } catch (e: Exception) {
                toast("启动批量批改失败：${e.message}")
            }
        }
    }

    fun commitStudents(
        studentId: String = "",
        studentName: String = "",
        filterGreenOnly: Boolean = false
    ) {
        val st = _state.value
        val rev = st.review ?: return
        if (st.isJobRunning) return

        val executeCommit: () -> Unit = {
            val latestRev = _state.value.review ?: rev
            val effCards = latestRev.cards.map { effectiveCard(it) }
            val targetIds = if (filterGreenOnly) {
                effCards.filter { !it.skip && !it.isCommitted && it.trafficLight == "green" }.map { it.studentId }
            } else {
                emptyList()
            }
            if (filterGreenOnly && targetIds.isEmpty()) {
                toast("当前没有待提交的绿灯学生")
            } else {
                val label = when {
                    studentId.isNotBlank() -> "提交 · ${studentName.ifBlank { studentId }}"
                    filterGreenOnly -> "提交绿灯 (${targetIds.size} 人)"
                    else -> "提交本班 · ${latestRev.title}"
                }
                viewModelScope.launch {
                    try {
                        val jid = api.startCommit(
                            zuoyeId = latestRev.zuoyeId,
                            studentId = studentId,
                            studentName = studentName,
                            studentIds = targetIds
                        )
                        startPollingJob(jid, label, commitZuoyeId = latestRev.zuoyeId)
                    } catch (e: Exception) {
                        toast("启动提交失败：${e.message}")
                    }
                }
            }
        }

        if (st.dirtyEdits.isNotEmpty()) {
            savePendingEdits(onSaved = executeCommit)
        } else {
            executeCommit()
        }
    }

    fun cancelActiveJob() {
        val jid = _state.value.activeJob?.id ?: return
        viewModelScope.launch {
            try {
                api.cancelJob(jid)
                toast("已发送取消指令")
            } catch (e: Exception) {
                toast("取消失败：${e.message}")
            }
        }
    }

    private fun applyLocalCommittedDelta(zuoyeId: String, delta: Int) {
        if (zuoyeId.isBlank() || delta <= 0) return
        _state.update { st ->
            st.copy(
                homeworks = st.homeworks.map { hw ->
                    if (hw.zuoyeId == zuoyeId) {
                        hw.copy(ungraded = max(0, hw.ungraded - delta), graded = hw.graded + delta)
                    } else hw
                },
                selectedHomework = st.selectedHomework?.let { sel ->
                    if (sel.zuoyeId == zuoyeId) {
                        sel.copy(ungraded = max(0, sel.ungraded - delta), graded = sel.graded + delta)
                    } else sel
                }
            )
        }
    }

    private fun startPollingJob(
        jobId: String,
        title: String,
        runZuoyeId: String = "",
        commitZuoyeId: String = ""
    ) {
        stopPolling()
        lastLogSeq = 0
        lastCompletedStudents = 0
        lastAutoCommitted = 0
        lastBatchDoneCount = 0
        lastRefreshZid = ""
        _state.update {
            it.copy(
                jobTitle = title,
                jobLogs = emptyList(),
                activeJob = GraderJobStatus(id = jobId, kind = "run", zuoyeId = runZuoyeId.ifBlank { commitZuoyeId }, status = "running")
            )
        }

        pollJob = viewModelScope.launch {
            var consecutiveErrors = 0
            while (isActive) {
                try {
                    val job = api.pollJob(jobId, since = if (lastLogSeq > 0) lastLogSeq else null)
                    consecutiveErrors = 0
                    val mergedLogs = if (job.incremental) {
                        (_state.value.jobLogs + job.logs).takeLast(400)
                    } else {
                        job.logs.takeLast(400)
                    }
                    lastLogSeq = job.logSeq
                    _state.update { it.copy(activeJob = job, jobLogs = mergedLogs) }

                    val batchDone = job.batchQueue.count { it.status == "done" }
                    if (job.status == "running" && (job.autoCommittedCount > lastAutoCommitted || batchDone > lastBatchDoneCount)) {
                        val acDelta = max(0, job.autoCommittedCount - lastAutoCommitted)
                        lastAutoCommitted = job.autoCommittedCount
                        lastBatchDoneCount = batchDone
                        if (acDelta > 0 && job.currentZuoyeId.isNotBlank()) {
                            applyLocalCommittedDelta(job.currentZuoyeId, acDelta)
                        }
                        refreshHomeworks(forceRefresh = true, silent = true)
                    }

                    // 逐生完成时静默刷新审阅卡片（有未保存编辑时不打断）
                    val selZid = _state.value.selectedHomework?.zuoyeId.orEmpty()
                    if (job.status == "running" &&
                        job.currentZuoyeId.isNotBlank() &&
                        job.currentZuoyeId == selZid &&
                        job.completedStudents > 0 &&
                        (job.currentZuoyeId != lastRefreshZid || job.completedStudents > lastCompletedStudents) &&
                        _state.value.dirtyEdits.isEmpty()
                    ) {
                        lastRefreshZid = job.currentZuoyeId
                        lastCompletedStudents = job.completedStudents
                        loadReview(job.currentZuoyeId, preserveFilter = true, preserveDirty = true, silent = true)
                    }

                    if (job.status != "running") {
                        handleJobFinished(job, title, runZuoyeId, commitZuoyeId)
                        break
                    }
                } catch (e: Exception) {
                    consecutiveErrors += 1
                    if (consecutiveErrors >= 5) {
                        toast("轮询中断（后台任务可能仍在运行，可刷新恢复）：${e.message}")
                        _state.update { it.copy(activeJob = it.activeJob?.copy(status = "error", error = e.message.orEmpty())) }
                        break
                    }
                }
                delay(950L)
            }
        }
    }

    private fun handleJobFinished(
        job: GraderJobStatus,
        title: String,
        runZuoyeId: String,
        commitZuoyeId: String
    ) {
        when (job.status) {
            "done" -> {
                val msg = when {
                    job.kind == "commit" -> "$title 完成（成功 ${job.commitOkCount} 人）"
                    job.autoCommitResultCount > 0 -> "$title 完成，自动提交 ${job.autoCommitResultCount} 人"
                    else -> "$title 完成"
                }
                toast(msg)
            }
            "cancelled" -> toast("任务已取消")
            else -> toast("任务异常：${job.error.ifBlank { job.status }}")
        }

        if (job.kind == "commit" && commitZuoyeId.isNotBlank() && job.commitOkCount > 0) {
            applyLocalCommittedDelta(commitZuoyeId, job.commitOkCount)
        } else if (job.kind == "run" && runZuoyeId.isNotBlank() && job.autoCommitResultCount > 0) {
            applyLocalCommittedDelta(runZuoyeId, job.autoCommitResultCount)
        }

        val targetZid = commitZuoyeId.ifBlank { runZuoyeId }.ifBlank { job.firstSuccessZuoyeId }
        if (targetZid.isNotBlank() && _state.value.selectedHomework?.zuoyeId == targetZid) {
            loadReview(targetZid, preserveFilter = true, preserveDirty = false)
        }
        refreshHomeworks(forceRefresh = true, silent = true)
    }

    private fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    // ---------------------------------------------------------------- 爱问云登录联动 / 上传答案 / 巡检

    fun syncLocalAiwenAccountToServer(deviceType: String = "") {
        val creds = aiwenVault.load()
        if (creds == null || !creds.isComplete) {
            toast("本机尚未保存爱问云账号，请先在「设置」中填写或手动输入")
            return
        }
        val effDevice = deviceType.ifBlank { aiwenVault.deviceType }
        loginAiwenOnServer(creds.username, creds.password, effDevice)
    }

    fun loginAiwenOnServer(username: String, password: String, deviceType: String = "android") {
        if (username.isBlank() || password.isBlank()) {
            toast("请输入爱问云账号和密码")
            return
        }
        val normDevice = AiwenCredentialVault.normalizeDeviceType(deviceType)
        _state.update { it.copy(isSyncingAiwenAuth = true) }
        viewModelScope.launch {
            try {
                val st = api.loginAiwenOnServer(username.trim(), password, normDevice)
                _state.update { it.copy(isSyncingAiwenAuth = false, auth = st, selectedHomework = null, review = null) }
                val devLabel = st.deviceShortLabel.ifBlank { normDevice }
                toast(if (st.loggedIn) "服务器爱问云登录成功（$devLabel）" else st.message.ifBlank { "登录未成功" })
                if (st.loggedIn) refreshHomeworks(forceRefresh = true)
            } catch (e: Exception) {
                _state.update { it.copy(isSyncingAiwenAuth = false) }
                toast("爱问云登录失败：${e.message}")
            }
        }
    }

    fun switchAiwenDeviceOnServer(deviceType: String) {
        val normDevice = AiwenCredentialVault.normalizeDeviceType(deviceType)
        _state.update { it.copy(isSyncingAiwenAuth = true) }
        viewModelScope.launch {
            try {
                val st = api.updateAiwenDeviceOnServer(normDevice)
                _state.update { it.copy(isSyncingAiwenAuth = false, auth = st) }
                val devLabel = st.deviceShortLabel.ifBlank { normDevice }
                toast(if (st.loggedIn) "已切换为「$devLabel」并重新验证登录" else "模拟设备已切换为「$devLabel」")
                if (st.loggedIn) refreshHomeworks(forceRefresh = true)
            } catch (e: Exception) {
                _state.update { it.copy(isSyncingAiwenAuth = false) }
                toast("切换模拟设备失败：${e.message}")
            }
        }
    }

    fun logoutAiwenOnServer() {
        _state.update { it.copy(isSyncingAiwenAuth = true) }
        viewModelScope.launch {
            try {
                val st = api.logoutAiwenOnServer()
                _state.update {
                    it.copy(
                        isSyncingAiwenAuth = false,
                        auth = st,
                        homeworks = emptyList(),
                        selectedHomework = null,
                        review = null,
                        dirtyEdits = emptyMap()
                    )
                }
                toast("已退出服务器当前爱问云账号")
            } catch (e: Exception) {
                _state.update { it.copy(isSyncingAiwenAuth = false) }
                toast("退出爱问云失败：${e.message}")
            }
        }
    }

    fun uploadAnswerUri(uri: Uri) {
        _state.update { it.copy(isUploadingAnswer = true) }
        viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                val (filename, bytes) = withContext(Dispatchers.IO) {
                    var name = "answer_upload.pdf"
                    app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) {
                            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) name = c.getString(idx) ?: name
                        }
                    }
                    val data = app.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("无法读取所选文件")
                    name to data
                }
                val files = api.uploadAnswerFile(filename, bytes)
                _state.update { it.copy(isUploadingAnswer = false, answerFiles = files) }
                toast("已上传答案文件：$filename")
            } catch (e: Exception) {
                _state.update { it.copy(isUploadingAnswer = false) }
                toast("上传答案失败：${e.message}")
            }
        }
    }

    fun refreshWatcher() {
        _state.update { it.copy(isUpdatingWatcher = true) }
        viewModelScope.launch {
            try {
                val snap = api.fetchWatcherStatus()
                _state.update { it.copy(isUpdatingWatcher = false, watcher = snap) }
            } catch (e: Exception) {
                _state.update { it.copy(isUpdatingWatcher = false) }
                toast("刷新巡检状态失败：${e.message}")
            }
        }
    }

    fun saveWatcherConfig(config: GraderWatcherConfig) {
        _state.update { it.copy(isUpdatingWatcher = true) }
        viewModelScope.launch {
            try {
                val snap = api.saveWatcherConfig(config)
                _state.update { it.copy(isUpdatingWatcher = false, watcher = snap) }
                toast("自动巡检配置已保存")
            } catch (e: Exception) {
                _state.update { it.copy(isUpdatingWatcher = false) }
                toast("保存巡检配置失败：${e.message}")
            }
        }
    }

    fun runWatcherNow(dryRun: Boolean = false) {
        _state.update { it.copy(isUpdatingWatcher = true) }
        viewModelScope.launch {
            try {
                val snap = api.triggerWatcherRunNow(dryRun)
                _state.update { it.copy(isUpdatingWatcher = false, watcher = snap) }
                toast(if (dryRun) "已触发巡检预演" else "已触发立即巡检")
            } catch (e: Exception) {
                _state.update { it.copy(isUpdatingWatcher = false) }
                toast("触发巡检失败：${e.message}")
            }
        }
    }

    fun testWatcherWebhook(webhookUrl: String) {
        if (_state.value.isTestingWebhook) return
        _state.update { it.copy(isTestingWebhook = true) }
        viewModelScope.launch {
            try {
                val msg = api.testWatcherWebhook(webhookUrl)
                _state.update { it.copy(isTestingWebhook = false) }
                toast(msg)
            } catch (e: Exception) {
                _state.update { it.copy(isTestingWebhook = false) }
                toast("测试推送失败：${e.message}")
            }
        }
    }

    fun startTgDeepLinkBind(onOpenUrl: (String) -> Unit) {
        if (_state.value.isBindingTg) return
        _state.update { it.copy(isBindingTg = true) }
        viewModelScope.launch {
            try {
                val link = api.createTgBindLink()
                _state.update { it.copy(isBindingTg = false) }
                if (link.url.isBlank()) {
                    toast("未获取到 Telegram 绑定链接")
                    return@launch
                }
                onOpenUrl(link.url)
                toast("已打开 Telegram，请在对话中点击 Start 完成绑定")
                tgBindPollJob?.cancel()
                tgBindPollJob = viewModelScope.launch {
                    repeat(45) {
                        delay(2500L)
                        try {
                            val snap = api.fetchWatcherStatus()
                            _state.update { it.copy(watcher = snap) }
                            if (snap.tgBinding.bound) {
                                toast("Telegram 账号绑定成功")
                                return@launch
                            }
                        } catch (_: Exception) {
                        }
                    }
                }
            } catch (e: Exception) {
                _state.update { it.copy(isBindingTg = false) }
                toast("生成绑定链接失败：${e.message}")
            }
        }
    }

    fun unbindTg() {
        if (_state.value.isBindingTg) return
        _state.update { it.copy(isBindingTg = true) }
        viewModelScope.launch {
            try {
                val snap = api.unbindTg()
                _state.update { it.copy(isBindingTg = false, watcher = snap) }
                toast("已解除 Telegram 绑定")
            } catch (e: Exception) {
                _state.update { it.copy(isBindingTg = false) }
                toast("解绑失败：${e.message}")
            }
        }
    }

    fun testTgBinding() {
        if (_state.value.isTestingTg) return
        _state.update { it.copy(isTestingTg = true) }
        viewModelScope.launch {
            try {
                val msg = api.testTgBinding()
                _state.update { it.copy(isTestingTg = false) }
                toast(msg)
            } catch (e: Exception) {
                _state.update { it.copy(isTestingTg = false) }
                toast("TG 推送测试失败：${e.message}")
            }
        }
    }

    // ---------------------------------------------------------------- 永久忽略作业管理

    fun loadIgnoredHomeworks() {
        _state.update { it.copy(isLoadingIgnored = true) }
        viewModelScope.launch {
            try {
                val items = api.fetchIgnoredHomeworks()
                _state.update { it.copy(isLoadingIgnored = false, ignoredHomeworks = items, ignoredCount = items.size) }
            } catch (e: Exception) {
                _state.update { it.copy(isLoadingIgnored = false) }
                toast("读取已忽略列表失败：${e.message}")
            }
        }
    }

    fun ignoreHomeworks(targets: List<GraderHomework>) {
        if (targets.isEmpty()) return
        val ids = targets.map { it.zuoyeId }.toSet()
        viewModelScope.launch {
            try {
                val ignored = api.ignoreHomeworks(targets)
                _state.update { st ->
                    st.copy(
                        homeworks = st.homeworks.filter { it.zuoyeId !in ids },
                        ignoredHomeworks = ignored,
                        ignoredCount = ignored.size,
                        multiSelectedIds = st.multiSelectedIds - ids,
                        multiSelectMode = false,
                        selectedHomework = if (st.selectedHomework?.zuoyeId in ids) null else st.selectedHomework
                    )
                }
                toast("已永久忽略 ${targets.size} 份作业")
            } catch (e: Exception) {
                toast("忽略作业失败：${e.message}")
            }
        }
    }

    fun restoreIgnoredHomeworks(zuoyeIds: List<String> = emptyList(), clearAll: Boolean = false) {
        viewModelScope.launch {
            try {
                val remaining = api.unignoreHomeworks(zuoyeIds = zuoyeIds, clearAll = clearAll)
                _state.update { it.copy(ignoredHomeworks = remaining, ignoredCount = remaining.size) }
                toast(if (clearAll) "已恢复全部被忽略的作业" else "已恢复所选作业")
                refreshHomeworks(forceRefresh = true, silent = true)
            } catch (e: Exception) {
                toast("恢复失败：${e.message}")
            }
        }
    }

    // ---------------------------------------------------------------- 学情与班级错题分析

    fun openAnalytics(initialZuoyeId: String? = null) {
        _state.update { st ->
            st.copy(
                showAnalytics = true,
                analyticsTab = GraderAnalyticsTab.HOMEWORK,
                selectedAnalyticsZid = initialZuoyeId?.takeIf { it.isNotBlank() } ?: st.selectedAnalyticsZid,
                expandedAnalyticsQids = emptySet(),
                analyticsError = null
            )
        }
        refreshAnalyticsOverview(forceRefresh = false)
    }

    fun closeAnalytics() {
        _state.update { it.copy(showAnalytics = false) }
    }

    fun refreshAnalyticsOverview(forceRefresh: Boolean = false) {
        _state.update { it.copy(isLoadingAnalytics = true, analyticsError = null) }
        viewModelScope.launch {
            try {
                val ov = api.fetchAnalyticsOverview(forceRefresh = forceRefresh)
                val cur = _state.value
                val nextZid = cur.selectedAnalyticsZid.ifBlank { ov.homeworks.firstOrNull()?.zuoyeId.orEmpty() }
                val nextSid = cur.selectedAnalyticsStudentId.ifBlank { ov.students.firstOrNull()?.studentId.orEmpty() }
                _state.update {
                    it.copy(
                        analyticsOverview = ov,
                        selectedAnalyticsZid = nextZid,
                        selectedAnalyticsStudentId = nextSid,
                        isLoadingAnalytics = false
                    )
                }
                if (forceRefresh) toast("已重新扫描并同步本地历史批改记录")
                loadCurrentAnalyticsTab()
            } catch (e: Exception) {
                _state.update { it.copy(isLoadingAnalytics = false, analyticsError = e.message ?: "加载学情目录失败") }
                toast("加载学情目录失败：${e.message}")
            }
        }
    }

    fun switchAnalyticsTab(tab: GraderAnalyticsTab) {
        _state.update { it.copy(analyticsTab = tab, analyticsError = null) }
        loadCurrentAnalyticsTab()
    }

    private fun loadCurrentAnalyticsTab() {
        val st = _state.value
        when (st.analyticsTab) {
            GraderAnalyticsTab.HOMEWORK -> {
                val zid = st.selectedAnalyticsZid.ifBlank { st.analyticsOverview.homeworks.firstOrNull()?.zuoyeId.orEmpty() }
                if (zid.isNotBlank()) selectAnalyticsHomework(zid, refreshRemote = false)
                else _state.update { it.copy(analyticsHomework = null, isLoadingAnalytics = false) }
            }
            GraderAnalyticsTab.CLASS -> {
                selectAnalyticsClass(st.selectedAnalyticsClass)
            }
            GraderAnalyticsTab.STUDENT -> {
                val sid = st.selectedAnalyticsStudentId.ifBlank { st.analyticsOverview.students.firstOrNull()?.studentId.orEmpty() }
                if (sid.isNotBlank()) selectAnalyticsStudent(sid)
                else _state.update { it.copy(analyticsStudent = null, isLoadingAnalytics = false) }
            }
        }
    }

    fun selectAnalyticsHomework(zuoyeId: String, refreshRemote: Boolean = false) {
        if (zuoyeId.isBlank()) return
        _state.update {
            it.copy(
                analyticsTab = GraderAnalyticsTab.HOMEWORK,
                selectedAnalyticsZid = zuoyeId,
                expandedAnalyticsQids = if (it.selectedAnalyticsZid == zuoyeId) it.expandedAnalyticsQids else emptySet(),
                isLoadingAnalytics = true,
                analyticsError = null
            )
        }
        viewModelScope.launch {
            try {
                val data = api.fetchHomeworkAnalytics(
                    zuoyeId = zuoyeId,
                    groupMode = _state.value.analyticsGroupMode,
                    refreshRemote = refreshRemote
                )
                _state.update { it.copy(analyticsHomework = data, isLoadingAnalytics = false) }
                if (refreshRemote) toast("已从爱问云同步最新覆盖率与未交名单")
            } catch (e: Exception) {
                _state.update { it.copy(isLoadingAnalytics = false, analyticsError = e.message ?: "加载失败") }
            }
        }
    }

    fun selectAnalyticsClass(groupName: String) {
        _state.update {
            it.copy(
                analyticsTab = GraderAnalyticsTab.CLASS,
                selectedAnalyticsClass = groupName,
                isLoadingAnalytics = true,
                analyticsError = null
            )
        }
        viewModelScope.launch {
            try {
                val data = api.fetchClassAnalytics(
                    groupName = groupName,
                    days = _state.value.analyticsClassDays,
                    groupMode = _state.value.analyticsGroupMode
                )
                _state.update { it.copy(analyticsClass = data, isLoadingAnalytics = false) }
            } catch (e: Exception) {
                _state.update { it.copy(isLoadingAnalytics = false, analyticsError = e.message ?: "加载失败") }
            }
        }
    }

    fun selectAnalyticsStudent(studentId: String) {
        if (studentId.isBlank()) return
        _state.update {
            it.copy(
                analyticsTab = GraderAnalyticsTab.STUDENT,
                selectedAnalyticsStudentId = studentId,
                isLoadingAnalytics = true,
                analyticsError = null
            )
        }
        viewModelScope.launch {
            try {
                val data = api.fetchStudentAnalytics(studentId)
                _state.update { it.copy(analyticsStudent = data, isLoadingAnalytics = false) }
            } catch (e: Exception) {
                _state.update { it.copy(isLoadingAnalytics = false, analyticsError = e.message ?: "加载失败") }
            }
        }
    }

    fun setAnalyticsGroupMode(mode: String) {
        val norm = if (mode == "major") "major" else "sub"
        if (_state.value.analyticsGroupMode == norm) return
        _state.update { it.copy(analyticsGroupMode = norm, expandedAnalyticsQids = emptySet()) }
        loadCurrentAnalyticsTab()
    }

    fun setAnalyticsClassDays(days: Int) {
        if (_state.value.analyticsClassDays == days) return
        _state.update { it.copy(analyticsClassDays = days) }
        if (_state.value.analyticsTab == GraderAnalyticsTab.CLASS) {
            selectAnalyticsClass(_state.value.selectedAnalyticsClass)
        }
    }

    fun setAnalyticsExportAnonymous(anonymous: Boolean) {
        _state.update { it.copy(analyticsExportAnonymous = anonymous) }
    }

    fun toggleAnalyticsQuestionExpanded(qid: String) {
        _state.update { st ->
            val next = st.expandedAnalyticsQids.toMutableSet()
            if (!next.add(qid)) next.remove(qid)
            st.copy(expandedAnalyticsQids = next)
        }
    }

    fun runAnalyticsAiDiagnosis(modelOverride: String = "") {
        val st = _state.value
        if (st.isRunningAnalyticsAi) return
        val scope = if (st.analyticsTab == GraderAnalyticsTab.CLASS) "class" else "homework"
        if (scope == "homework" && st.selectedAnalyticsZid.isBlank()) return
        _state.update { it.copy(isRunningAnalyticsAi = true) }
        viewModelScope.launch {
            try {
                api.generateAnalyticsAiDiagnosis(
                    scopeType = scope,
                    zuoyeId = if (scope == "homework") st.selectedAnalyticsZid else "",
                    groupName = if (scope == "class") st.selectedAnalyticsClass else "",
                    days = st.analyticsClassDays,
                    groupMode = st.analyticsGroupMode,
                    model = modelOverride.ifBlank { st.selectedModel },
                    force = true
                )
                _state.update { it.copy(isRunningAnalyticsAi = false) }
                toast("AI 重难点与讲评建议已生成并缓存")
                loadCurrentAnalyticsTab()
            } catch (e: Exception) {
                _state.update { it.copy(isRunningAnalyticsAi = false) }
                toast("AI 诊断生成失败：${e.message}")
            }
        }
    }

    fun pushAnalyticsToTg() {
        val st = _state.value
        if (st.isPushingAnalyticsTg || st.selectedAnalyticsZid.isBlank()) return
        _state.update { it.copy(isPushingAnalyticsTg = true) }
        viewModelScope.launch {
            try {
                val msg = api.pushAnalyticsToTg(st.selectedAnalyticsZid, st.analyticsGroupMode)
                _state.update { it.copy(isPushingAnalyticsTg = false) }
                toast(msg)
            } catch (e: Exception) {
                _state.update { it.copy(isPushingAnalyticsTg = false) }
                toast("推送失败：${e.message}")
            }
        }
    }

    fun exportAnalyticsFile(format: String, onFileReady: (File, String) -> Unit) {
        val st = _state.value
        if (st.isExportingAnalytics || st.selectedAnalyticsZid.isBlank()) return
        _state.update { it.copy(isExportingAnalytics = true) }
        viewModelScope.launch {
            try {
                val (fileName, bytes) = api.downloadAnalyticsExport(
                    zuoyeId = st.selectedAnalyticsZid,
                    format = format,
                    groupMode = st.analyticsGroupMode,
                    anonymous = st.analyticsExportAnonymous
                )
                val outFile = withContext(Dispatchers.IO) {
                    val dir = File(getApplication<Application>().cacheDir, "grader_exports")
                    if (!dir.exists()) dir.mkdirs()
                    val safeName = fileName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                    File(dir, safeName).apply { writeBytes(bytes) }
                }
                val mime = if (format.lowercase() == "docx") {
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                } else {
                    "text/html"
                }
                _state.update { it.copy(isExportingAnalytics = false) }
                onFileReady(outFile, mime)
            } catch (e: Exception) {
                _state.update { it.copy(isExportingAnalytics = false) }
                toast("导出失败：${e.message}")
            }
        }
    }

    fun findMatchedLearnedKey(hw: GraderHomework, keys: List<GraderAnswerKey> = _state.value.learnedKeys): GraderAnswerKey? {
        if (keys.isEmpty()) return null
        if (hw.matchedAnswerKeyId.isNotBlank()) {
            keys.find { it.keyId == hw.matchedAnswerKeyId }?.let { return it }
        }
        val pool = if (hw.courseCode.isNotBlank()) {
            keys.filter { it.courseCode == hw.courseCode } + keys.filter { it.courseCode.isBlank() }
        } else keys
        if (hw.handoutTrack.isNotBlank() && hw.topicNum != null) {
            if (hw.homeworkKind.isNotBlank()) {
                pool.find { it.track == hw.handoutTrack && it.topicNum == hw.topicNum && it.homeworkKind == hw.homeworkKind }?.let { return it }
            }
            pool.find { it.track == hw.handoutTrack && it.topicNum == hw.topicNum && (hw.homeworkKind.isBlank() || it.homeworkKind.isBlank()) }?.let { return it }
        }
        if (hw.handoutTrack.isNotBlank() && hw.topic.isNotBlank()) {
            pool.find { it.track == hw.handoutTrack && it.topic == hw.topic }?.let { return it }
        }
        return null
    }

    override fun onCleared() {
        stopPolling()
        tgBindPollJob?.cancel()
        super.onCleared()
    }
}
