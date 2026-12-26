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
    val deviceType: String = "android",
    val deviceLabel: String = "",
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

data class GraderTgBinding(
    val bound: Boolean = false,
    val chatId: String = "",
    val tgUsername: String = "",
    val tgDisplayName: String = "",
    val boundAtText: String = "",
    val botConfigured: Boolean = false,
    val botUsername: String = ""
)

data class GraderTgBindLink(
    val botUsername: String = "",
    val code: String = "",
    val url: String = "",
    val expiresIn: Int = 600
)

data class GraderWatcherSnapshot(
    val running: Boolean = false,
    val lastStatus: String = "",
    val lastSummary: String = "",
    val lastFinishText: String = "",
    val nextRunText: String = "",
    val logs: List<String> = emptyList(),
    val config: GraderWatcherConfig = GraderWatcherConfig(),
    val tgBinding: GraderTgBinding = GraderTgBinding()
)

data class GraderIgnoredHomework(
    val zuoyeId: String,
    val title: String = "",
    val groupName: String = "",
    val ignoredText: String = ""
)

data class GraderHomeworksResult(
    val items: List<GraderHomework> = emptyList(),
    val ignoredCount: Int = 0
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

// ---------------------------------------------------------------- 学情与班级错题分析模型

data class GraderAnalyticsHomeworkEntry(
    val zuoyeId: String,
    val title: String,
    val groupName: String,
    val gradedCount: Int = 0,
    val totalStudents: Int = 0,
    val avgScore: Double? = null
)

data class GraderAnalyticsClassEntry(
    val groupName: String,
    val homeworkCount: Int = 0
)

data class GraderAnalyticsStudentEntry(
    val studentId: String,
    val studentName: String,
    val groupName: String = "",
    val hwCount: Int = 0,
    val avgScore: Double? = null,
    val totalWrong: Int = 0
)

data class GraderAnalyticsOverview(
    val homeworks: List<GraderAnalyticsHomeworkEntry> = emptyList(),
    val classes: List<GraderAnalyticsClassEntry> = emptyList(),
    val students: List<GraderAnalyticsStudentEntry> = emptyList(),
    val isAdmin: Boolean = false,
    val models: List<String> = emptyList(),
    val defaultModel: String = ""
)

data class GraderAiDifficulty(
    val qid: String,
    val title: String = "",
    val lossRate: String = "",
    val commonMistakes: String = "",
    val rootCauses: String = "",
    val teachingTip: String = ""
)

data class GraderAiStudentTier(
    val label: String,
    val students: List<String> = emptyList(),
    val focus: String = "",
    val action: String = ""
)

data class GraderAiReport(
    val updatedText: String = "",
    val model: String = "",
    val stale: Boolean = false,
    val overview: String = "",
    val keyDifficulties: List<GraderAiDifficulty> = emptyList(),
    val mustExplain: String = "",
    val briefMention: String = "",
    val pacingTip: String = "",
    val studentTiers: List<GraderAiStudentTier> = emptyList()
) {
    val hasContent: Boolean
        get() = overview.isNotBlank() || keyDifficulties.isNotEmpty() || mustExplain.isNotBlank() || studentTiers.isNotEmpty()
}

data class GraderAnalyticsCommonWrong(
    val answer: String,
    val count: Int
)

data class GraderAnalyticsQuestionStudent(
    val studentId: String,
    val studentName: String,
    val verdict: String,
    val studentAnswer: String = "",
    val note: String = "",
    val previewUrl: String = ""
)

data class GraderAnalyticsQuestionStat(
    val qid: String,
    val weightedLossRate: Double = 0.0,
    val errorRate: Double = 0.0,
    val halfRate: Double = 0.0,
    val wrongCount: Int = 0,
    val missingCount: Int = 0,
    val halfCount: Int = 0,
    val correctCount: Int = 0,
    val attempted: Int = 0,
    val standardAnswer: String = "",
    val keySteps: String = "",
    val commonWrongAnswers: List<GraderAnalyticsCommonWrong> = emptyList(),
    val wrongStudents: List<GraderAnalyticsQuestionStudent> = emptyList(),
    val halfStudents: List<GraderAnalyticsQuestionStudent> = emptyList(),
    val missingStudents: List<GraderAnalyticsQuestionStudent> = emptyList()
)

data class GraderAnalyticsStudentRow(
    val studentId: String,
    val studentName: String,
    val score: Int? = null,
    val committed: Boolean = false,
    val isRevision: Boolean = false,
    val needsRevision: Boolean = false,
    val wrongQids: List<String> = emptyList(),
    val halfQids: List<String> = emptyList(),
    val previewUrl: String = ""
)

data class GraderAnalyticsHomework(
    val zuoyeId: String,
    val title: String,
    val groupName: String,
    val gradedCount: Int = 0,
    val totalStudents: Int = 0,
    val coveragePct: Double = 0.0,
    val committedCount: Int = 0,
    val draftCount: Int = 0,
    val avgScore: Double? = null,
    val maxScore: Int? = null,
    val minScore: Int? = null,
    val needsRevisionCount: Int = 0,
    val unsubmittedCount: Int = 0,
    val questionCount: Int = 0,
    val greenCount: Int = 0,
    val yellowCount: Int = 0,
    val redCount: Int = 0,
    val scoreDist: Map<String, Int> = emptyMap(),
    val questions: List<GraderAnalyticsQuestionStat> = emptyList(),
    val students: List<GraderAnalyticsStudentRow> = emptyList(),
    val unsubmittedNames: List<String> = emptyList(),
    val aiReport: GraderAiReport? = null
)

data class GraderAnalyticsHardQuestion(
    val zuoyeId: String,
    val hwTitle: String,
    val qid: String,
    val weightedLossRate: Double = 0.0,
    val errorCount: Int = 0,
    val halfCount: Int = 0,
    val attempted: Int = 0,
    val commonWrongAnswers: List<GraderAnalyticsCommonWrong> = emptyList()
)

data class GraderAnalyticsTrendRow(
    val zuoyeId: String,
    val title: String,
    val groupName: String,
    val gradedCount: Int = 0,
    val totalStudents: Int = 0,
    val avgScore: Double? = null,
    val topWrongQid: String = "",
    val topLossRate: Double = 0.0,
    val updatedText: String = ""
)

data class GraderAnalyticsStudentRank(
    val studentId: String,
    val studentName: String,
    val hwCount: Int = 0,
    val avgScore: Double? = null,
    val wrongTotal: Int = 0,
    val halfTotal: Int = 0,
    val needsRevisionCount: Int = 0
)

data class GraderAnalyticsClass(
    val groupName: String,
    val homeworkCount: Int = 0,
    val studentCount: Int = 0,
    val submissionCount: Int = 0,
    val overallAvgScore: Double? = null,
    val topHardQuestions: List<GraderAnalyticsHardQuestion> = emptyList(),
    val homeworkTrend: List<GraderAnalyticsTrendRow> = emptyList(),
    val studentRanking: List<GraderAnalyticsStudentRank> = emptyList(),
    val aiReport: GraderAiReport? = null
)

data class GraderAnalyticsStudentMistake(
    val zuoyeId: String,
    val hwTitle: String,
    val qid: String,
    val verdict: String,
    val studentAnswer: String = "",
    val note: String = "",
    val standardAnswer: String = "",
    val keySteps: String = "",
    val gradedText: String = "",
    val previewUrl: String = ""
)

data class GraderAnalyticsStudentHistory(
    val zuoyeId: String,
    val title: String,
    val score: Int? = null,
    val correctNum: Int = 0,
    val halfNum: Int = 0,
    val wrongNum: Int = 0,
    val needsRevision: Boolean = false,
    val gradedText: String = "",
    val previewUrl: String = ""
)

data class GraderAnalyticsStudent(
    val studentId: String,
    val studentName: String,
    val groupName: String = "",
    val homeworkCount: Int = 0,
    val avgScore: Double? = null,
    val maxScore: Int? = null,
    val minScore: Int? = null,
    val unresolvedWrongCount: Int = 0,
    val unresolvedHalfCount: Int = 0,
    val mistakes: List<GraderAnalyticsStudentMistake> = emptyList(),
    val history: List<GraderAnalyticsStudentHistory> = emptyList()
)
