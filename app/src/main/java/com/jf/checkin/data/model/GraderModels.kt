package com.jf.checkin.data.model

/**
 * 爱问云 AI 批改工作台（云端后端）数据模型。
 */

data class GraderUserInfo(
    val username: String,
    val displayName: String,
    val role: String,
    val isAdmin: Boolean,
    val assignedModel: String
)

data class GraderModelOption(
    val id: String,
    val label: String,
    val engine: String = "agy"
)

data class GraderAuthStatus(
    val loggedIn: Boolean,
    val username: String = "",
    val teacherName: String = "",
    val orgName: String = "",
    val source: String = "",
    val deviceShortLabel: String = "",
    val message: String = "",
    val hasSavedCredentials: Boolean = false
)

data class GraderAnswerKey(
    val keyId: String,
    val title: String,
    val courseCode: String = "",
    val courseLabel: String = "",
    val track: String = "",
    val topic: String = "",
    val topicNum: Int? = null,
    val homeworkKind: String = "",
    val questionCount: Int = 0,
    val sizeKb: Double = 0.0,
    val coveredClasses: List<String> = emptyList()
)

data class GraderAnswerFile(
    val name: String,
    val relPath: String,
    val absPath: String,
    val sizeKb: Double = 0.0,
    val detectedCourse: String = "",
    val detectedTrack: String = "",
    val detectedTopicNum: Int? = null
)

data class GraderWatcherConfig(
    val enabled: Boolean = false,
    val intervalMinutes: Int = 60,
    val lookbackDays: Int = 14,
    val model: String = "",
    val autoSubmitLights: List<String> = listOf("green", "yellow"),
    val webhookUrl: String = "",
    val dryRun: Boolean = false
)

data class GraderWatcherSnapshot(
    val running: Boolean = false,
    val lastStatus: String = "",
    val lastSummary: String = "",
    val lastFinishText: String = "",
    val nextRunText: String = "",
    val logs: List<String> = emptyList(),
    val config: GraderWatcherConfig = GraderWatcherConfig()
)

data class GraderInitInfo(
    val user: GraderUserInfo,
    val auth: GraderAuthStatus,
    val models: List<GraderModelOption>,
    val defaultModel: String,
    val learnedKeys: List<GraderAnswerKey>,
    val answerFiles: List<GraderAnswerFile>,
    val watcher: GraderWatcherSnapshot,
    val activeJob: GraderJobStatus?
)

data class GraderHomework(
    val zuoyeId: String,
    val groupId: String = "",
    val groupName: String = "",
    val title: String = "",
    val createTime: Long = 0L,
    val createTimeText: String = "",
    val ungraded: Int = 0,
    val ungradedInitial: Int = 0,
    val ungradedRevision: Int = 0,
    val submitted: Int = 0,
    val graded: Int = 0,
    val total: Int = 0,
    val assignmentPrompt: String = "",
    val hasManifest: Boolean = false,
    val hasDrafts: Boolean = false,
    val draftAllCommitted: Boolean = false,
    val courseCode: String = "",
    val courseLabel: String = "",
    val classType: String = "",
    val handoutTrack: String = "",
    val handoutTrackLabel: String = "",
    val topic: String = "",
    val topicNum: Int? = null,
    val homeworkKind: String = "",
    val homeworkKindLabel: String = "",
    val matchedAnswerKeyId: String = "",
    val matchedAnswerKeyTitle: String = ""
)

data class GraderBatchQueueItem(
    val zuoyeId: String,
    val title: String,
    val groupName: String,
    val status: String,
    val completedStudents: Int = 0,
    val totalStudents: Int = 0,
    val autoCommitted: Int = 0,
    val currentStudentName: String = "",
    val error: String = ""
)

data class GraderJobStatus(
    val id: String,
    val kind: String,
    val zuoyeId: String,
    val currentZuoyeId: String = "",
    val currentLabel: String = "",
    val currentStudentName: String = "",
    val autoCommitEach: Boolean = false,
    val autoCommitLights: List<String> = listOf("green", "yellow"),
    val completedStudents: Int = 0,
    val totalStudents: Int = 0,
    val autoCommittedCount: Int = 0,
    val batchIndex: Int = 0,
    val batchTotal: Int = 0,
    val batchQueue: List<GraderBatchQueueItem> = emptyList(),
    val status: String = "running",
    val logs: List<String> = emptyList(),
    val logSeq: Int = 0,
    val incremental: Boolean = false,
    val error: String = "",
    val elapsedSeconds: Double = 0.0,
    val commitOkCount: Int = 0,
    val autoCommitResultCount: Int = 0,
    val firstSuccessZuoyeId: String = "",
    val usedAnswerKeyId: String = ""
)

data class GraderPreviewPage(
    val page: Int,
    val previewUrl: String,
    val rawUrl: String,
    val rotateDeg: Int = 0
)

data class GraderQuestionItem(
    val index: Int,
    val qid: String,
    val verdict: String,
    val studentAnswer: String = "",
    val note: String = ""
)

data class GraderStudentAudit(
    val code: Int,
    val scoreAfter: Int?,
    val statusAfter: Int?
)

data class GraderReviewCard(
    val studentId: String,
    val studentName: String,
    val zuoyesId: String = "",
    val trafficLight: String = "green",
    val skip: Boolean = false,
    val isRevision: Boolean = false,
    val score: Int? = null,
    val autoScore: Int = -1,
    val correctCount: Int = 0,
    val wrongCount: Int = 0,
    val halfCount: Int = 0,
    val grade: String = "-",
    val needsRevision: Boolean = false,
    val comment: String = "",
    val flags: List<String> = emptyList(),
    val questions: List<GraderQuestionItem> = emptyList(),
    val previews: List<GraderPreviewPage> = emptyList(),
    val audit: GraderStudentAudit? = null
) {
    val isCommitted: Boolean
        get() = audit != null && audit.code == 0
}

data class GraderReview(
    val exists: Boolean,
    val zuoyeId: String,
    val title: String = "",
    val hasDrafts: Boolean = false,
    val quickComments: List<String> = emptyList(),
    val cards: List<GraderReviewCard> = emptyList(),
    val auditCount: Int = 0
)

data class GraderCardEdit(
    val studentId: String,
    val skip: Boolean,
    val score: Int?,
    val autoScore: Int,
    val scoreManual: Boolean,
    val grade: String,
    val needsRevision: Boolean,
    val comment: String,
    val questions: List<GraderQuestionItem>,
    val pageRotations: Map<Int, Int>
) {
    companion object {
        fun calcOfficialScore(correct: Int, wrong: Int, half: Int): Int {
            val total = correct + wrong + half
            if (total <= 0) return -1
            return kotlin.math.floor(((correct + 0.5 * half) / total) * 100.0 + 0.5).toInt()
        }
    }
}
