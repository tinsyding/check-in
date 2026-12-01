package com.jf.checkin.ui.rollcall

import android.content.Context
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.jf.checkin.data.model.AttendanceRecord
import com.jf.checkin.data.model.AttendanceStatus
import com.jf.checkin.data.model.Student
import com.jf.checkin.data.parser.StudentCsvParser
import com.jf.checkin.data.remote.JfCsvClient
import com.jf.checkin.data.remote.TmsAttendanceService
import com.jf.checkin.data.remote.TmsAttendanceMapper
import com.jf.checkin.data.remote.TmsCourseResult
import com.jf.checkin.data.remote.TmsCredentials
import com.jf.checkin.data.remote.TmsMissingReport
import com.jf.checkin.data.remote.TmsSyncPreview
import com.jf.checkin.data.repository.HistoryRepository
import com.jf.checkin.data.repository.ScheduledTmsSync
import com.jf.checkin.data.repository.StudentRepository
import com.jf.checkin.data.repository.UserPrefRepository
import com.jf.checkin.logic.TableImageGenerator
import com.jf.checkin.logic.TimeMatcher
import com.jf.checkin.logic.TmsReminderPlanner
import com.jf.checkin.logic.TmsScheduledSyncScheduler
import com.jf.checkin.util.ShareUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

sealed interface TmsSyncState {
    data object Idle : TmsSyncState
    data object Loading : TmsSyncState
    data class Preview(val preview: TmsSyncPreview) : TmsSyncState
    data object Submitting : TmsSyncState
    data class Success(val results: List<TmsCourseResult>) : TmsSyncState
    data class Scheduled(
        val classCode: String,
        val date: String,
        val startTime: String,
        val scheduledTime: String
    ) : TmsSyncState
    data class Error(val message: String, val needsSettings: Boolean = false) : TmsSyncState
}

sealed interface TmsCheckState {
    data object Idle : TmsCheckState
    data object Loading : TmsCheckState
    data class Report(val report: TmsMissingReport) : TmsCheckState
    data object Submitting : TmsCheckState
    data class Success(val results: List<TmsCourseResult>) : TmsCheckState
    data class Error(val message: String, val needsSettings: Boolean = false) : TmsCheckState
}

sealed interface CsvImportState {
    data object Idle : CsvImportState
    data class Loading(val message: String = "正在登录 JF 系统并获取学期列表…") : CsvImportState
    data class SelectingTerm(val terms: List<JfCsvClient.JfTerm>) : CsvImportState
    data class Success(val offlineCount: Int, val onlineCount: Int) : CsvImportState
    data class Error(val message: String) : CsvImportState
}

data class ClassInfo(
    val classCode: String,
    val classTime: String,
    val totalCount: Int,
    val presentCount: Int,
    val onlineCount: Int = 0
) {
    val offlineCount: Int get() = (totalCount - onlineCount).coerceAtLeast(0)
}

class RollCallViewModel(
    private val studentRepository: StudentRepository,
    private val prefRepository: UserPrefRepository,
    private val historyRepository: HistoryRepository
) : ViewModel() {

    val allStudents: StateFlow<List<Student>> = studentRepository.students

    private val _selectedClassCode = MutableStateFlow<String?>(null)
    val selectedClassCode: StateFlow<String?> = _selectedClassCode.asStateFlow()

    private val _isExporting = MutableStateFlow(false)
    val isExporting: StateFlow<Boolean> = _isExporting.asStateFlow()

    private val _teacherName = MutableStateFlow(prefRepository.teacherName)
    val teacherName: StateFlow<String> = _teacherName.asStateFlow()

    private val _printerIp = MutableStateFlow(prefRepository.printerIp)
    val printerIp: StateFlow<String> = _printerIp.asStateFlow()

    private val _printerPort = MutableStateFlow(prefRepository.printerPort.toString())
    val printerPort: StateFlow<String> = _printerPort.asStateFlow()

    private val _printerSimplex = MutableStateFlow(prefRepository.printerSimplex)
    val printerSimplex: StateFlow<Boolean> = _printerSimplex.asStateFlow()

    private val _printerProfiles = MutableStateFlow(prefRepository.getPrinterProfiles())
    val printerProfiles: StateFlow<List<com.jf.checkin.data.model.PrinterProfile>> = _printerProfiles.asStateFlow()

    private val _selectedPrinterId = MutableStateFlow(
        prefRepository.selectedPrinterId.ifBlank { _printerProfiles.value.firstOrNull()?.id ?: "" }
    )
    val selectedPrinterId: StateFlow<String> = _selectedPrinterId.asStateFlow()

    private val _nameplateFontStyle = MutableStateFlow(com.jf.checkin.logic.NameplateFontStyle.BOLD_STANDARD)
    val nameplateFontStyle: StateFlow<com.jf.checkin.logic.NameplateFontStyle> = _nameplateFontStyle.asStateFlow()

    private val tmsService = TmsAttendanceService()
    private val _tmsSyncState = MutableStateFlow<TmsSyncState>(TmsSyncState.Idle)
    val tmsSyncState: StateFlow<TmsSyncState> = _tmsSyncState.asStateFlow()
    private var lastTmsPreview: TmsSyncPreview? = null

    private val _tmsCheckState = MutableStateFlow<TmsCheckState>(TmsCheckState.Idle)
    val tmsCheckState: StateFlow<TmsCheckState> = _tmsCheckState.asStateFlow()
    private var lastMissingReport: TmsMissingReport? = null

    private val _scheduledSync = MutableStateFlow<ScheduledTmsSync?>(null)
    val scheduledSync: StateFlow<ScheduledTmsSync?> = _scheduledSync.asStateFlow()

    private val _csvImportState = MutableStateFlow<CsvImportState>(CsvImportState.Idle)
    val csvImportState: StateFlow<CsvImportState> = _csvImportState.asStateFlow()

    fun refreshScheduledSync() {
        val code = _selectedClassCode.value
        _scheduledSync.value = if (code != null) prefRepository.getScheduledTmsSync(code) else null
    }

    fun setNameplateFontStyle(style: com.jf.checkin.logic.NameplateFontStyle) {
        _nameplateFontStyle.value = style
    }

    fun reloadPrinterProfiles() {
        val list = prefRepository.getPrinterProfiles()
        _printerProfiles.value = list
        val currentId = prefRepository.selectedPrinterId
        val active = list.find { it.id == currentId } ?: list.firstOrNull()
        val savedIp = prefRepository.printerIp
        if (savedIp.isNotBlank()) {
            _printerIp.value = savedIp
            _printerPort.value = prefRepository.printerPort.toString()
        } else if (active != null) {
            _printerIp.value = active.ip
            _printerPort.value = active.port.toString()
        }
        if (active != null) {
            _selectedPrinterId.value = active.id
        }
        _printerSimplex.value = prefRepository.printerSimplex
    }

    fun getEffectiveTeacherName(): String {
        val prefName = prefRepository.teacherName
        if (prefName.isNotBlank() && _teacherName.value != prefName) {
            _teacherName.value = prefName
        }
        return _teacherName.value.ifBlank { prefName }
    }

    fun reloadSettings() {
        val prefName = prefRepository.teacherName
        _teacherName.value = prefName
        _printerSimplex.value = prefRepository.printerSimplex
        reloadPrinterProfiles()
    }

    fun selectPrinterProfile(profile: com.jf.checkin.data.model.PrinterProfile) {
        _selectedPrinterId.value = profile.id
        prefRepository.selectedPrinterId = profile.id
        _printerIp.value = profile.ip
        _printerPort.value = profile.port.toString()
        prefRepository.printerIp = profile.ip
        prefRepository.printerPort = profile.port
    }

    fun updatePrinterSettings(ip: String, portStr: String, simplex: Boolean) {
        _printerIp.value = ip
        _printerPort.value = portStr
        _printerSimplex.value = simplex
        prefRepository.printerIp = ip
        prefRepository.printerPort = portStr.toIntOrNull() ?: 9100
        prefRepository.printerSimplex = simplex
    }

    // 所有班级列表与统计
    val classList: StateFlow<List<ClassInfo>> = allStudents.combine(_selectedClassCode) { students, _ ->
        students.groupBy { it.classCode }.map { (code, list) ->
            ClassInfo(
                classCode = code,
                classTime = list.firstOrNull()?.classTime ?: "",
                totalCount = list.size,
                presentCount = list.count { it.status == AttendanceStatus.PRESENT },
                onlineCount = list.count { it.status == AttendanceStatus.ONLINE }
            )
        }.sortedWith(
            compareBy<ClassInfo> { TimeMatcher.scheduleSortKey(it.classTime) }
                .thenBy { it.classTime }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // 当前选中班级的学生名单
    val currentStudents: StateFlow<List<Student>> = combine(allStudents, _selectedClassCode) { students, selectedCode ->
        if (selectedCode == null) {
            emptyList()
        } else {
            students.filter { it.classCode == selectedCode }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // 当前班级线下需签到学生是否已经全到
    val isAllPresent: StateFlow<Boolean> = currentStudents.map { list ->
        val offlineStudents = list.filter { it.status != AttendanceStatus.ONLINE }
        offlineStudents.isNotEmpty() && offlineStudents.all { it.status == AttendanceStatus.PRESENT }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    /** 全校所有处于临时调动中的学生（人在外班，原班有显示、现班有来源） */
    val movedStudents: StateFlow<List<Student>> = allStudents.map { list ->
        list.filter { it.originalClassCode.isNotBlank() && it.originalClassCode != it.classCode }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        // 监听学生列表变化：未选班或当前班级已不存在时，重新匹配/兜底选择
        viewModelScope.launch {
            allStudents.collect { students ->
                if (students.isEmpty()) {
                    _selectedClassCode.value = null
                    return@collect
                }

                val current = _selectedClassCode.value
                if (current == null || students.none { it.classCode == current }) {
                    val matched = TimeMatcher.findMatchingClass(students)
                    _selectedClassCode.value = matched ?: students.first().classCode
                }
            }
        }
    }

    fun selectClass(classCode: String) {
        _selectedClassCode.value = classCode
        _scheduledSync.value = prefRepository.getScheduledTmsSync(classCode)
    }

    fun updateTeacherName(name: String) {
        _teacherName.value = name
        prefRepository.teacherName = name
    }

    fun toggleCheckIn(studentId: String) {
        studentRepository.toggleStudentCheckIn(studentId)
    }

    fun setStatus(studentId: String, status: AttendanceStatus) {
        studentRepository.setStudentStatus(studentId, status)
    }

    /** 手动加人：null=成功，否则为失败原因。 */
    fun addManualStudent(studentId: String, name: String, remark: String = ""): String? {
        val currentCode = _selectedClassCode.value ?: return "请先选择班级"
        return studentRepository.addManualStudent(studentId, name, currentCode, remark)
    }

    fun updateStudentRemark(studentId: String, remark: String) {
        studentRepository.updateStudentRemark(studentId, remark)
    }

    fun deleteManualStudent(studentId: String): Boolean {
        return studentRepository.deleteManualStudent(studentId)
    }

    /** 跨班调动：null=成功，否则为失败原因；调空原班级后自动切到目标班。 */
    fun moveStudent(studentId: String, targetClassCode: String): String? {
        val error = studentRepository.moveStudent(studentId, targetClassCode)
        if (error == null) {
            autoSelectIfCurrentEmpty()
        }
        return error
    }

    /** 调回原班：null=成功，否则为失败原因；调空当前班后自动跟随。 */
    fun returnMovedStudent(studentId: String): String? {
        val error = studentRepository.returnMovedStudent(studentId)
        if (error == null) {
            autoSelectIfCurrentEmpty()
        }
        return error
    }

    private fun autoSelectIfCurrentEmpty() {
        val currentCode = _selectedClassCode.value
        if (currentCode != null && allStudents.value.none { it.classCode == currentCode }) {
            _selectedClassCode.value = allStudents.value.firstOrNull()?.classCode
        }
    }

    /**
     * 动态切换：若已全到，则取消全到；若未全到，则一键全到
     */
    fun toggleAllPresent() {
        val currentCode = _selectedClassCode.value ?: return
        if (isAllPresent.value) {
            studentRepository.resetClass(currentCode)
        } else {
            studentRepository.markAllPresent(currentCode)
        }
    }

    fun resetCurrentClass() {
        val currentCode = _selectedClassCode.value ?: return
        studentRepository.resetClass(currentCode)
    }

    /** 清空全校所有班级的签到状态 */
    fun resetAllStatuses() {
        studentRepository.resetAllStatuses()
    }

    /**
     * 把一条历史记录恢复回主界面：切到对应班级并还原每个学生的签到状态。
     * @return null 表示成功，否则为失败原因
     */
    fun restoreRecord(record: AttendanceRecord): String? {
        if (allStudents.value.none { it.classCode == record.classCode }) {
            return "班级 ${record.classCode} 已不在当前名单中"
        }
        if (record.statusSnapshot.isEmpty()) {
            return "该历史记录未保存状态快照，无法恢复"
        }
        _selectedClassCode.value = record.classCode
        studentRepository.applyStatuses(record.statusSnapshot)
        return null
    }

    fun autoMatchClassNow(): Boolean {
        val students = allStudents.value
        if (students.isEmpty()) return false
        val matched = TimeMatcher.findMatchingClass(students)
        return if (matched != null) {
            _selectedClassCode.value = matched
            true
        } else {
            false
        }
    }

    /**
     * 登录校管家并把当前班级的点名状态匹配到当天课程，结果先进入预览，确认后才提交。
     * @param date 默认今天；补课或跨天点名时可在预览弹窗中修改后重新匹配。
     */
    fun startTmsSync(date: LocalDate = LocalDate.now()) {
        val currentState = _tmsSyncState.value
        if (currentState is TmsSyncState.Loading || currentState is TmsSyncState.Submitting) return
        val classCode = _selectedClassCode.value
        if (classCode.isNullOrBlank()) {
            _tmsSyncState.value = TmsSyncState.Error("请先选择班级")
            return
        }
        val students = allStudents.value.filter { it.classCode == classCode }
        if (students.isEmpty()) {
            _tmsSyncState.value = TmsSyncState.Error("当前班级暂无学生数据")
            return
        }

        val username = prefRepository.tmsUsername
        val password = prefRepository.tmsPassword
        if (username.isBlank() || password.isBlank()) {
            _tmsSyncState.value = TmsSyncState.Error(
                "请先在设置中填写校管家（TMS）账号和密码",
                needsSettings = true
            )
            return
        }

        _tmsSyncState.value = TmsSyncState.Loading
        viewModelScope.launch {
            try {
                val preview = tmsService.preview(
                    students = students,
                    classCode = classCode,
                    date = date,
                    credentials = TmsCredentials(username, password)
                )
                lastTmsPreview = preview
                recordAlreadyPointed(preview)
                _tmsSyncState.value = TmsSyncState.Preview(preview)
            } catch (e: Exception) {
                lastTmsPreview = null
                _tmsSyncState.value = TmsSyncState.Error(
                    e.localizedMessage ?: "匹配校管家课程失败"
                )
            }
        }
    }

    /**
     * 确认预览后，把可同步的课程提交到校管家。
     * 若尚未到达上课时间，则在后台等待至上课开始时间自动提交。
     * @param force 名单对不上时强行提交：只提交已匹配学员，未匹配的本地学员跳过。
     */
    fun submitTmsSync(context: Context? = null, force: Boolean = false) {
        val preview = lastTmsPreview ?: return
        val eligible = if (force) {
            preview.plans.any { it.canSubmit || it.canForceSubmit }
        } else {
            preview.canSubmit
        }
        if (!eligible) return

        val username = prefRepository.tmsUsername
        val password = prefRepository.tmsPassword
        if (username.isBlank() || password.isBlank()) {
            _tmsSyncState.value = TmsSyncState.Error(
                "请先在设置中填写校管家（TMS）账号和密码",
                needsSettings = true
            )
            return
        }

        // 检查是否在上课开始前：普通考勤可预约等待；强行考勤由老师明确操作，立即提交。
        val futureStart = preview.earliestFutureStartTime()
        if (!force && futureStart != null && context != null) {
            val currentCode = _selectedClassCode.value ?: preview.plans.firstOrNull()?.className ?: return
            val date = runCatching { LocalDate.parse(preview.date) }.getOrNull() ?: LocalDate.now()
            TmsScheduledSyncScheduler.schedule(context, currentCode, date, futureStart)
            refreshScheduledSync()
            val timeStr = futureStart.format(DateTimeFormatter.ofPattern("HH:mm"))
            _tmsSyncState.value = TmsSyncState.Scheduled(
                classCode = currentCode,
                date = preview.date,
                startTime = timeStr,
                scheduledTime = timeStr
            )
            return
        }

        _tmsSyncState.value = TmsSyncState.Submitting
        viewModelScope.launch {
            try {
                val results = tmsService.submit(
                    preview,
                    TmsCredentials(username, password),
                    force = force
                )
                val date = runCatching { LocalDate.parse(preview.date) }.getOrNull()
                if (date != null) {
                    val syncedNames = results.filter { it.success }.map { it.className } +
                        preview.plans.filter { it.alreadyPointed }.map { it.className }
                    prefRepository.markTmsSynced(date, syncedNames)
                }
                _tmsSyncState.value = TmsSyncState.Success(results)
            } catch (e: Exception) {
                _tmsSyncState.value = TmsSyncState.Error(
                    e.localizedMessage ?: "同步校管家考勤失败"
                )
            }
        }
    }

    /**
     * 检查最近 [days] 天（含今天）还有哪些本地班级没有在校管家点名。
     */
    fun startTmsCheck(days: Int = 1) {
        val currentState = _tmsCheckState.value
        if (currentState is TmsCheckState.Loading || currentState is TmsCheckState.Submitting) return
        val classNames = allStudents.value
            .groupBy { it.classCode }
            .values
            .flatMap { TmsReminderPlanner.classNamesFor(it) }
            .distinct()
        if (classNames.isEmpty()) {
            _tmsCheckState.value = TmsCheckState.Error("当前名单没有可检查的班级")
            return
        }

        val username = prefRepository.tmsUsername
        val password = prefRepository.tmsPassword
        if (username.isBlank() || password.isBlank()) {
            _tmsCheckState.value = TmsCheckState.Error(
                "请先在设置中填写校管家（TMS）账号和密码",
                needsSettings = true
            )
            return
        }

        _tmsCheckState.value = TmsCheckState.Loading
        viewModelScope.launch {
            try {
                val report = tmsService.checkMissingAttendance(
                    classNames = classNames,
                    days = days,
                    credentials = TmsCredentials(username, password)
                )
                lastMissingReport = report
                _tmsCheckState.value = TmsCheckState.Report(report)
            } catch (e: Exception) {
                lastMissingReport = null
                _tmsCheckState.value = TmsCheckState.Error(
                    e.localizedMessage ?: "检查校管家考勤失败"
                )
            }
        }
    }

    /** 对检查结果中勾选的未考勤学员一键考勤：按校管家名单标记出勤并计费。 */
    fun submitMissingAttendance(selectedStudentIdsByCourse: Map<String, Set<String>>) {
        val report = lastMissingReport ?: return
        if (!report.canSubmit) return
        val hasAnySelected = report.submittableCourses.any {
            !selectedStudentIdsByCourse[it.courseId].isNullOrEmpty()
        }
        if (!hasAnySelected) return

        val username = prefRepository.tmsUsername
        val password = prefRepository.tmsPassword
        if (username.isBlank() || password.isBlank()) {
            _tmsCheckState.value = TmsCheckState.Error(
                "请先在设置中填写校管家（TMS）账号和密码",
                needsSettings = true
            )
            return
        }

        _tmsCheckState.value = TmsCheckState.Submitting
        viewModelScope.launch {
            try {
                val results = tmsService.submitMissingAttendance(
                    report,
                    TmsCredentials(username, password),
                    selectedStudentIdsByCourse
                )
                val syncedByDate = results.filter { it.success && it.date.isNotBlank() }
                    .groupBy { it.date }
                for ((dateText, dateResults) in syncedByDate) {
                    val date = runCatching { LocalDate.parse(dateText) }.getOrNull() ?: continue
                    prefRepository.markTmsSynced(date, dateResults.map { it.className })
                }
                lastMissingReport = null
                _tmsCheckState.value = TmsCheckState.Success(results)
            } catch (e: Exception) {
                _tmsCheckState.value = TmsCheckState.Error(
                    e.localizedMessage ?: "一键考勤失败"
                )
            }
        }
    }

    fun clearTmsCheckState() {
        _tmsCheckState.value = TmsCheckState.Idle
        lastMissingReport = null
    }

    fun cancelScheduledSync(context: Context, classCode: String) {
        TmsScheduledSyncScheduler.cancel(context, classCode)
        refreshScheduledSync()
        if (_tmsSyncState.value is TmsSyncState.Scheduled) {
            _tmsSyncState.value = TmsSyncState.Idle
        }
    }

    fun clearTmsSyncState() {
        _tmsSyncState.value = TmsSyncState.Idle
        lastTmsPreview = null
    }

    fun hasTmsCredentials(): Boolean = prefRepository.hasTmsCredentials()

    fun hasJfCredentials(): Boolean =
        prefRepository.username.isNotBlank() && prefRepository.password.isNotBlank()

    private var pendingJfSession: JfCsvClient.JfSession? = null

    /**
     * 配置过网页账号密码时，直接登录 JF 系统并获取可选学期列表；
     * 若网站存在学期筛选则弹出给用户选择，否则直接下载 CSV。
     * 失败后由界面回退到网页版，仍可手动导出。
     */
    fun autoImportCsvFromJf() {
        if (_csvImportState.value is CsvImportState.Loading) return

        val user = prefRepository.username
        val pass = prefRepository.password
        if (user.isBlank() || pass.isBlank()) {
            _csvImportState.value = CsvImportState.Error("未配置网页账号密码")
            return
        }

        viewModelScope.launch {
            pendingJfSession = null
            _csvImportState.value = CsvImportState.Loading("正在登录 JF 系统并获取学期列表…")
            try {
                val session = JfCsvClient.loginAndFetchTerms(user, pass)
                if (session.terms.isNotEmpty()) {
                    pendingJfSession = session
                    _csvImportState.value = CsvImportState.SelectingTerm(session.terms)
                } else {
                    downloadAndApplyCsv(session, null)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                pendingJfSession = null
                _csvImportState.value = CsvImportState.Error(
                    error.message?.takeIf { it.isNotBlank() } ?: "未知错误"
                )
            }
        }
    }

    /** 用户选定学期后，复用已登录会话下载该学期的全量 CSV。 */
    fun confirmImportTerm(term: JfCsvClient.JfTerm) {
        if (_csvImportState.value is CsvImportState.Loading) return
        val session = pendingJfSession
        if (session == null) {
            _csvImportState.value = CsvImportState.Error("登录会话已过期，请重试")
            return
        }

        viewModelScope.launch {
            _csvImportState.value = CsvImportState.Loading("正在下载 ${term.label} 名单…")
            try {
                downloadAndApplyCsv(session, term.value)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                pendingJfSession = null
                _csvImportState.value = CsvImportState.Error(
                    error.message?.takeIf { it.isNotBlank() } ?: "未知错误"
                )
            }
        }
    }

    private suspend fun downloadAndApplyCsv(session: JfCsvClient.JfSession, prefix: String?) {
        val csv = JfCsvClient.downloadCsv(session, prefix)
        pendingJfSession = null
        studentRepository.loadFromCsv(csv)
        val imported = studentRepository.students.value
        val offline = imported.count { StudentCsvParser.isOfflineStudent(it) }
        _csvImportState.value = CsvImportState.Success(
            offlineCount = offline,
            onlineCount = imported.size - offline
        )
    }

    fun clearCsvImportState() {
        pendingJfSession = null
        _csvImportState.value = CsvImportState.Idle
    }

    /** 分享长图后是否需要提示同步校管家：当前班今天还有班型没有同步记录。 */
    fun shouldPromptTmsSync(): Boolean {
        val classCode = _selectedClassCode.value ?: return false
        val students = allStudents.value.filter { it.classCode == classCode }
        if (students.isEmpty()) return false
        val classNames = TmsReminderPlanner.classNamesFor(students)
        if (classNames.isEmpty()) return false
        val synced = prefRepository.getTmsSyncedClassNames(LocalDate.now())
            .map { TmsAttendanceMapper.classNameKey(it) }
            .toSet()
        return classNames.any { TmsAttendanceMapper.classNameKey(it) !in synced }
    }

    private fun recordAlreadyPointed(preview: TmsSyncPreview) {
        val alreadyPointed = preview.plans.filter { it.alreadyPointed }.map { it.className }
        if (alreadyPointed.isEmpty()) return
        val date = runCatching { LocalDate.parse(preview.date) }.getOrNull() ?: return
        prefRepository.markTmsSynced(date, alreadyPointed)
    }

    /**
     * 保存长图到系统相册并记录到历史
     */
    fun downloadAndSaveImage(context: Context) {
        val currentCode = _selectedClassCode.value ?: return
        val inStudents = currentStudents.value
        val movedOut = allStudents.value.filter {
            it.originalClassCode == currentCode && it.classCode != currentCode
        }
        if (inStudents.isEmpty() && movedOut.isEmpty()) {
            Toast.makeText(context, "当前班级暂无学生数据", Toast.LENGTH_SHORT).show()
            return
        }
        val exportStudents = inStudents + movedOut

        viewModelScope.launch {
            _isExporting.value = true
            try {
                val classTime = inStudents.firstOrNull()?.classTime ?: movedOut.firstOrNull()?.classTime ?: ""
                val currentTeacher = getEffectiveTeacherName()
                val success = withContext(Dispatchers.IO) {
                    // 只绘制一次 Bitmap，同时用于历史缓存文件与相册保存
                    val bitmap = TableImageGenerator.createTableBitmap(currentCode, classTime, currentTeacher, exportStudents)
                    try {
                        val cacheFile = TableImageGenerator.generateTableImageFile(
                            context, currentCode, classTime, currentTeacher, exportStudents, bitmap
                        )
                        saveHistory(cacheFile, currentCode, classTime, inStudents, movedOut.size)
                        TableImageGenerator.saveToGallery(
                            context, currentCode, classTime, currentTeacher, exportStudents, bitmap
                        )
                    } finally {
                        bitmap.recycle()
                    }
                }
                if (success) {
                    Toast.makeText(context, "签到长图已保存至相册（Pictures/班级签到表）", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(context, "保存到相册失败，请检查存储权限", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(context, "保存图片失败: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            } finally {
                _isExporting.value = false
            }
        }
    }

    /**
     * 生成长图并调起系统“发送给”（微信等），并记录到历史
     */
    fun exportAndShare(context: Context, onShared: () -> Unit = {}) {
        val currentCode = _selectedClassCode.value ?: return
        val inStudents = currentStudents.value
        val movedOut = allStudents.value.filter {
            it.originalClassCode == currentCode && it.classCode != currentCode
        }
        if (inStudents.isEmpty() && movedOut.isEmpty()) {
            Toast.makeText(context, "当前班级暂无学生数据", Toast.LENGTH_SHORT).show()
            return
        }
        val exportStudents = inStudents + movedOut

        viewModelScope.launch {
            _isExporting.value = true
            try {
                val classTime = inStudents.firstOrNull()?.classTime ?: movedOut.firstOrNull()?.classTime ?: ""
                val currentTeacher = getEffectiveTeacherName()
                val imageFile = withContext(Dispatchers.IO) {
                    val bitmap = TableImageGenerator.createTableBitmap(currentCode, classTime, currentTeacher, exportStudents)
                    try {
                        val file = TableImageGenerator.generateTableImageFile(
                            context, currentCode, classTime, currentTeacher, exportStudents, bitmap
                        )
                        saveHistory(file, currentCode, classTime, inStudents, movedOut.size)
                        file
                    } finally {
                        bitmap.recycle()
                    }
                }
                ShareUtil.shareImage(context, imageFile, "$currentCode 线下签到表")
                onShared()
            } catch (e: Exception) {
                Toast.makeText(context, "生成签到长图失败: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            } finally {
                _isExporting.value = false
            }
        }
    }

    /**
     * 生成席卡 PDF 并调起系统“发送给”（发微信、发送至打印机等）
     */
    fun exportAndShareNameplatePdf(context: Context) {
        val currentCode = _selectedClassCode.value ?: return
        val students = currentStudents.value
        if (students.isEmpty()) {
            Toast.makeText(context, "当前班级暂无学生数据", Toast.LENGTH_SHORT).show()
            return
        }

        viewModelScope.launch {
            _isExporting.value = true
            try {
                val pdfFile = withContext(Dispatchers.IO) {
                    com.jf.checkin.logic.NameplatePdfGenerator.generatePdfFile(
                        context, currentCode, students, fontStyle = _nameplateFontStyle.value
                    )
                }
                ShareUtil.sharePdf(context, pdfFile, "$currentCode 班级席卡(A4打印)")
            } catch (e: Exception) {
                Toast.makeText(context, "生成席卡 PDF 失败: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            } finally {
                _isExporting.value = false
            }
        }
    }

    /**
     * 下载席卡 PDF 保存到系统 Downloads/班级席卡 文件夹
     */
    fun downloadNameplatePdf(context: Context) {
        val currentCode = _selectedClassCode.value ?: return
        val students = currentStudents.value
        if (students.isEmpty()) {
            Toast.makeText(context, "当前班级暂无学生数据", Toast.LENGTH_SHORT).show()
            return
        }

        viewModelScope.launch {
            _isExporting.value = true
            try {
                val success = withContext(Dispatchers.IO) {
                    com.jf.checkin.logic.NameplatePdfGenerator.savePdfToDownloads(
                        context, currentCode, students, fontStyle = _nameplateFontStyle.value
                    )
                }
                if (success) {
                    Toast.makeText(context, "席卡 PDF 已下载至“下载 (Download/班级席卡)”目录", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(context, "保存 PDF 失败，请检查存储权限", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(context, "下载席卡 PDF 失败: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            } finally {
                _isExporting.value = false
            }
        }
    }

    /**
     * 局域网直连打印机开始打印 (RAW 9100 端口流式直发)
     * @param isTestOneSheet 为 true 时仅打印第 1 位学生的一张纸测试席卡
     */
    fun directPrintNameplatePdf(
        context: Context,
        ip: String = _printerIp.value,
        portStr: String = _printerPort.value,
        forceSimplex: Boolean = _printerSimplex.value,
        isTestOneSheet: Boolean = false,
        onComplete: (() -> Unit)? = null
    ) {
        val currentCode = _selectedClassCode.value ?: return
        val students = currentStudents.value
        if (students.isEmpty()) {
            Toast.makeText(context, "当前班级暂无学生数据", Toast.LENGTH_SHORT).show()
            return
        }

        val port = portStr.toIntOrNull() ?: 9100
        updatePrinterSettings(ip, portStr, forceSimplex)

        viewModelScope.launch {
            _isExporting.value = true
            val countDesc = if (isTestOneSheet) "测试单页 (1张)" else "全班 (${students.size}张)"
            Toast.makeText(context, "正在连接打印机 $ip:$port 发送 $countDesc…", Toast.LENGTH_SHORT).show()
            try {
                val pdfFile = withContext(Dispatchers.IO) {
                    com.jf.checkin.logic.NameplatePdfGenerator.generatePdfFile(
                        context, currentCode, students, onlyFirstStudent = isTestOneSheet, fontStyle = _nameplateFontStyle.value
                    )
                }
                val result = withContext(Dispatchers.IO) {
                    com.jf.checkin.logic.LanPrinterHelper.printPdf(pdfFile, ip, port, forceSimplex)
                }
                result.fold(
                    onSuccess = {
                        val msg = if (isTestOneSheet) {
                            "席卡测试页 (1张) 已成功发送至打印机 $ip:$port"
                        } else {
                            "全班席卡 (共 ${students.size} 张) 已成功发送至打印机 $ip:$port"
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        onComplete?.invoke()
                    },
                    onFailure = { error ->
                        Toast.makeText(context, "发送打印失败: ${error.localizedMessage}\n请检查手机与打印机是否在同一局域网", Toast.LENGTH_LONG).show()
                    }
                )
            } catch (e: Exception) {
                Toast.makeText(context, "打印异常: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            } finally {
                _isExporting.value = false
            }
        }
    }

    /**
     * 调用系统打印服务 (Android PrintManager - 满血 600 DPI 驱动级渲染，推荐)
     */
    fun printViaSystem(context: Context, isTestOneSheet: Boolean = false) {
        val currentCode = _selectedClassCode.value ?: return
        val students = currentStudents.value
        if (students.isEmpty()) {
            Toast.makeText(context, "当前班级暂无学生数据", Toast.LENGTH_SHORT).show()
            return
        }

        viewModelScope.launch {
            _isExporting.value = true
            try {
                val pdfFile = withContext(Dispatchers.IO) {
                    com.jf.checkin.logic.NameplatePdfGenerator.generatePdfFile(
                        context, currentCode, students, onlyFirstStudent = isTestOneSheet, fontStyle = _nameplateFontStyle.value
                    )
                }
                val jobTitle = if (isTestOneSheet) "$currentCode 席卡测试单页" else "$currentCode 班级席卡"
                val pageCount = if (isTestOneSheet) 1 else students.size
                com.jf.checkin.util.SystemPrintUtil.printPdf(context, pdfFile, jobTitle, pageCount)
            } catch (e: Exception) {
                Toast.makeText(context, "调起系统打印失败: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            } finally {
                _isExporting.value = false
            }
        }
    }

    /**
     * 通过 LPR/LPD (RFC 1179, 端口 515) 协议发送打印作业
     */
    fun printViaLpr(
        context: Context,
        ip: String = _printerIp.value,
        portStr: String = "515",
        queue: String = "lp",
        isTestOneSheet: Boolean = false,
        onComplete: (() -> Unit)? = null
    ) {
        val currentCode = _selectedClassCode.value ?: return
        val students = currentStudents.value
        if (students.isEmpty()) {
            Toast.makeText(context, "当前班级暂无学生数据", Toast.LENGTH_SHORT).show()
            return
        }

        val port = portStr.toIntOrNull() ?: 515
        viewModelScope.launch {
            _isExporting.value = true
            val countDesc = if (isTestOneSheet) "测试单页 (1张)" else "全班 (${students.size}张)"
            Toast.makeText(context, "正在连接 LPR 打印机 $ip:$port 发送 $countDesc…", Toast.LENGTH_SHORT).show()
            try {
                val pdfFile = withContext(Dispatchers.IO) {
                    com.jf.checkin.logic.NameplatePdfGenerator.generatePdfFile(
                        context, currentCode, students, onlyFirstStudent = isTestOneSheet, fontStyle = _nameplateFontStyle.value
                    )
                }
                val result = withContext(Dispatchers.IO) {
                    com.jf.checkin.logic.LprPrinterHelper.printPdf(pdfFile, ip, port, queue)
                }
                result.fold(
                    onSuccess = {
                        val msg = if (isTestOneSheet) {
                            "LPR 席卡测试页 (1张) 已成功发送至打印机 $ip:$port"
                        } else {
                            "LPR 全班席卡 (共 ${students.size} 张) 已成功发送至打印机 $ip:$port"
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        onComplete?.invoke()
                    },
                    onFailure = { error ->
                        Toast.makeText(context, "LPR 打印失败: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
                    }
                )
            } catch (e: Exception) {
                Toast.makeText(context, "LPR 打印异常: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            } finally {
                _isExporting.value = false
            }
        }
    }

    /**
     * 通过 FTP (端口 21) 投递 PDF 打印任务
     */
    fun printViaFtp(
        context: Context,
        ip: String = _printerIp.value,
        portStr: String = "21",
        isTestOneSheet: Boolean = false,
        onComplete: (() -> Unit)? = null
    ) {
        val currentCode = _selectedClassCode.value ?: return
        val students = currentStudents.value
        if (students.isEmpty()) {
            Toast.makeText(context, "当前班级暂无学生数据", Toast.LENGTH_SHORT).show()
            return
        }

        val port = portStr.toIntOrNull() ?: 21
        viewModelScope.launch {
            _isExporting.value = true
            val countDesc = if (isTestOneSheet) "测试单页 (1张)" else "全班 (${students.size}张)"
            Toast.makeText(context, "正在通过 FTP 投递打印任务至 $ip:$port ($countDesc)…", Toast.LENGTH_SHORT).show()
            try {
                val pdfFile = withContext(Dispatchers.IO) {
                    com.jf.checkin.logic.NameplatePdfGenerator.generatePdfFile(
                        context, currentCode, students, onlyFirstStudent = isTestOneSheet, fontStyle = _nameplateFontStyle.value
                    )
                }
                val result = withContext(Dispatchers.IO) {
                    com.jf.checkin.logic.FtpPrinterHelper.printPdf(pdfFile, ip, port)
                }
                result.fold(
                    onSuccess = {
                        val msg = if (isTestOneSheet) {
                            "FTP 席卡测试页 (1张) 已成功投递至复合机 $ip"
                        } else {
                            "FTP 全班席卡 (共 ${students.size} 张) 已成功投递至复合机 $ip"
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        onComplete?.invoke()
                    },
                    onFailure = { error ->
                        Toast.makeText(context, "FTP 投递失败: ${error.localizedMessage}", Toast.LENGTH_LONG).show()
                    }
                )
            } catch (e: Exception) {
                Toast.makeText(context, "FTP 投递异常: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
            } finally {
                _isExporting.value = false
            }
        }
    }

    /**
     * 打开复合机内置 Web 管理后台 (直接打印页面)
     */
    fun openPrinterWeb(context: Context, ip: String = _printerIp.value) {
        try {
            val url = if (ip.startsWith("http://") || ip.startsWith("https://")) ip else "http://$ip"
            val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).apply {
                flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(intent)
            Toast.makeText(context, "已打开复合机网页后台，请在页面中上传 PDF 执行直接打印", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(context, "无法打开浏览器: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun saveHistory(
        imageFile: File,
        classCode: String,
        classTime: String,
        students: List<Student>,
        movedOutCount: Int = 0
    ) {
        val nowStr = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
        val record = AttendanceRecord(
            id = UUID.randomUUID().toString(),
            classCode = classCode,
            classTime = classTime,
            teacherName = _teacherName.value,
            recordTime = nowStr,
            totalCount = students.size,
            presentCount = students.count { it.status == AttendanceStatus.PRESENT },
            lateCount = students.count { it.status == AttendanceStatus.LATE },
            leaveCount = students.count { it.status.isLeave() },
            absentCount = students.count { it.status == AttendanceStatus.UNCHECKED },
            onlineCount = students.count { it.status == AttendanceStatus.ONLINE },
            movedOutCount = movedOutCount,
            imagePath = imageFile.absolutePath,
            statusSnapshot = students.associate { it.studentId to it.status.name }
        )
        historyRepository.addRecord(record)
    }
}
