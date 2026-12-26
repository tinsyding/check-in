package com.jf.checkin.data.remote

import android.util.Base64
import com.jf.checkin.data.model.GraderAiDifficulty
import com.jf.checkin.data.model.GraderAiReport
import com.jf.checkin.data.model.GraderAiStudentTier
import com.jf.checkin.data.model.GraderAnalyticsClass
import com.jf.checkin.data.model.GraderAnalyticsClassEntry
import com.jf.checkin.data.model.GraderAnalyticsCommonWrong
import com.jf.checkin.data.model.GraderAnalyticsHardQuestion
import com.jf.checkin.data.model.GraderAnalyticsHomework
import com.jf.checkin.data.model.GraderAnalyticsHomeworkEntry
import com.jf.checkin.data.model.GraderAnalyticsOverview
import com.jf.checkin.data.model.GraderAnalyticsQuestionStat
import com.jf.checkin.data.model.GraderAnalyticsQuestionStudent
import com.jf.checkin.data.model.GraderAnalyticsStudent
import com.jf.checkin.data.model.GraderAnalyticsStudentEntry
import com.jf.checkin.data.model.GraderAnalyticsStudentHistory
import com.jf.checkin.data.model.GraderAnalyticsStudentMistake
import com.jf.checkin.data.model.GraderAnalyticsStudentRank
import com.jf.checkin.data.model.GraderAnalyticsStudentRow
import com.jf.checkin.data.model.GraderAnalyticsTrendRow
import com.jf.checkin.data.model.GraderAnswerFile
import com.jf.checkin.data.model.GraderAnswerKey
import com.jf.checkin.data.model.GraderAuthStatus
import com.jf.checkin.data.model.GraderBatchQueueItem
import com.jf.checkin.data.model.GraderCardEdit
import com.jf.checkin.data.model.GraderHomework
import com.jf.checkin.data.model.GraderHomeworksResult
import com.jf.checkin.data.model.GraderIgnoredHomework
import com.jf.checkin.data.model.GraderInitInfo
import com.jf.checkin.data.model.GraderJobStatus
import com.jf.checkin.data.model.GraderModelOption
import com.jf.checkin.data.model.GraderPreviewPage
import com.jf.checkin.data.model.GraderQuestionItem
import com.jf.checkin.data.model.GraderReview
import com.jf.checkin.data.model.GraderReviewCard
import com.jf.checkin.data.model.GraderStudentAudit
import com.jf.checkin.data.model.GraderTgBindLink
import com.jf.checkin.data.model.GraderTgBinding
import com.jf.checkin.data.model.GraderUserInfo
import com.jf.checkin.data.model.GraderWatcherConfig
import com.jf.checkin.data.model.GraderWatcherSnapshot
import com.jf.checkin.data.repository.GraderCredentialVault
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * 爱问云 AI 批改云端工作台原生 HTTPS/HTTP REST 客户端。
 *
 * 使用 Bearer Token（优先）鉴权，遇到 401 时自动利用本地加密保存的账号密码静默续签一次。
 */
class GraderApiClient(
    private val vault: GraderCredentialVault
) {
    class AuthRequiredException(message: String) : IOException(message)
    class ApiException(val statusCode: Int, message: String) : IOException(message)

    companion object {
        private const val CONNECT_TIMEOUT_MS = 12_000
        private const val READ_TIMEOUT_MS = 45_000
    }

    fun currentServerUrl(): String = vault.load()?.serverUrl ?: vault.serverUrl

    fun currentBearerToken(): String = vault.load()?.token ?: ""

    fun resolveWorkfileUrl(relativePath: String): String {
        if (relativePath.isBlank()) return ""
        if (relativePath.startsWith("http://") || relativePath.startsWith("https://")) return relativePath
        val base = currentServerUrl().trimEnd('/')
        if (base.isEmpty()) return ""
        val path = if (relativePath.startsWith("/")) relativePath else "/$relativePath"
        return "$base$path"
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    suspend fun login(serverUrl: String, username: String, password: String): String = withContext(Dispatchers.IO) {
        val base = vault.normalizeServerUrl(serverUrl)
        if (base.isEmpty()) throw ApiException(0, "请先填写工作台服务器地址")
        val body = JSONObject()
            .put("username", username.trim())
            .put("password", password)
            .put("return_token", true)
        val resp = rawRequest(
            baseUrl = base,
            method = "POST",
            path = "/api/admin/login",
            jsonBody = body,
            token = ""
        )
        val token = resp.optString("token", "").trim()
        vault.save(base, username.trim(), password, token)
        token
    }

    suspend fun logout() = withContext(Dispatchers.IO) {
        try {
            val cfg = vault.load()
            if (cfg != null && cfg.serverUrl.isNotBlank()) {
                rawRequest(cfg.serverUrl, "POST", "/api/admin/logout", JSONObject(), cfg.token)
            }
        } catch (_: Exception) {
        } finally {
            vault.clearSession()
        }
    }

    suspend fun fetchInit(): GraderInitInfo = withContext(Dispatchers.IO) {
        val obj = authedGet("/api/init")
        parseInitInfo(obj)
    }

    suspend fun fetchHomeworksWithMeta(
        days: Int,
        includeAll: Boolean,
        forceRefresh: Boolean = false
    ): GraderHomeworksResult = withContext(Dispatchers.IO) {
        val path = "/api/homeworks?days=$days&all=${if (includeAll) 1 else 0}&limit=0&prompts=0" +
            if (forceRefresh) "&refresh=1" else ""
        val obj = authedGet(path)
        val arr = obj.optJSONArray("items") ?: JSONArray()
        val list = (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let { parseHomework(it) }
        }
        GraderHomeworksResult(
            items = list,
            ignoredCount = obj.optInt("ignored_count", 0)
        )
    }

    suspend fun fetchHomeworks(
        days: Int,
        includeAll: Boolean,
        forceRefresh: Boolean = false
    ): List<GraderHomework> = fetchHomeworksWithMeta(days, includeAll, forceRefresh).items

    suspend fun fetchIgnoredHomeworks(): List<GraderIgnoredHomework> = withContext(Dispatchers.IO) {
        val obj = authedGet("/api/homeworks/ignored")
        parseIgnoredList(obj.optJSONArray("items"))
    }

    suspend fun ignoreHomeworks(items: List<GraderHomework>): List<GraderIgnoredHomework> = withContext(Dispatchers.IO) {
        val arr = JSONArray()
        items.forEach { hw ->
            arr.put(
                JSONObject()
                    .put("zuoyeId", hw.zuoyeId)
                    .put("title", hw.title)
                    .put("groupName", hw.groupName)
            )
        }
        val resp = authedPost("/api/homeworks/ignore", JSONObject().put("items", arr))
        parseIgnoredList(resp.optJSONArray("ignored"))
    }

    suspend fun unignoreHomeworks(
        zuoyeIds: List<String> = emptyList(),
        clearAll: Boolean = false
    ): List<GraderIgnoredHomework> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("all", clearAll)
        if (!clearAll) {
            body.put("zuoyeIds", JSONArray(zuoyeIds))
        }
        val resp = authedPost("/api/homeworks/unignore", body)
        parseIgnoredList(resp.optJSONArray("ignored"))
    }

    suspend fun fetchHomeworkPrompt(zuoyeId: String): String = withContext(Dispatchers.IO) {
        val obj = authedGet("/api/homework-prompt?zuoyeId=${enc(zuoyeId)}")
        obj.optString("assignment_prompt", "")
    }

    suspend fun fetchReview(zuoyeId: String): GraderReview = withContext(Dispatchers.IO) {
        val obj = authedGet("/api/review?zuoyeId=${enc(zuoyeId)}")
        parseReview(obj)
    }

    suspend fun savePlanEdits(zuoyeId: String, edits: List<GraderCardEdit>): GraderReview = withContext(Dispatchers.IO) {
        val arr = JSONArray()
        edits.forEach { ed ->
            val qArr = JSONArray()
            ed.questions.forEach { q ->
                qArr.put(
                    JSONObject()
                        .put("index", q.index)
                        .put("qid", q.qid)
                        .put("verdict", q.verdict)
                )
            }
            val tfArr = JSONArray()
            ed.pageRotations.toSortedMap().forEach { (page, deg) ->
                tfArr.put(
                    JSONObject()
                        .put("page", page)
                        .put("rotate_deg", ((deg % 360) + 360) % 360)
                        .put("mirror", "")
                )
            }
            val item = JSONObject()
                .put("studentId", ed.studentId)
                .put("skip", ed.skip)
                .put("grade", ed.grade)
                .put("needs_revision", ed.needsRevision)
                .put("comment", ed.comment)
                .put("auto_score", ed.autoScore)
                .put("score_manual", ed.scoreManual)
                .put("questions", qArr)
            if (ed.score != null) {
                item.put("score", ed.score)
            }
            if (tfArr.length() > 0) {
                item.put("page_transforms", tfArr)
            }
            arr.put(item)
        }
        val body = JSONObject()
            .put("zuoyeId", zuoyeId)
            .put("edits", arr)
        val resp = authedPost("/api/save-plan", body)
        val revObj = resp.optJSONObject("review") ?: throw ApiException(500, "服务端未返回审阅结果")
        parseReview(revObj)
    }

    suspend fun startRun(
        hw: GraderHomework,
        answerKeyId: String,
        answerFiles: List<String>,
        extraInstructions: String,
        model: String,
        concurrency: Int,
        autoCommitEach: Boolean,
        autoCommitLights: List<String>,
        resume: Boolean = true
    ): String = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("zuoyeId", hw.zuoyeId)
            .put("groupName", hw.groupName)
            .put("course_code", hw.courseCode)
            .put("homework_kind", hw.homeworkKind)
            .put("assignment_prompt", hw.assignmentPrompt)
            .put("answer_key_id", answerKeyId)
            .put("answer_files", JSONArray(answerFiles))
            .put("auto_cache_answer", true)
            .put("topic", hw.topic)
            .put("track", hw.handoutTrack)
            .put("extra_instructions", extraInstructions)
            .put("model", model)
            .put("concurrency", concurrency.coerceIn(1, 3))
            .put("resume", resume)
            .put("skip_pull", false)
            .put("auto_commit_each", autoCommitEach)
            .put("auto_commit_lights", JSONArray(autoCommitLights))
        val resp = authedPost("/api/run", body)
        resp.optString("job_id", "").ifBlank { throw ApiException(500, "未返回任务 ID") }
    }

    suspend fun startBatchRun(
        items: List<GraderHomework>,
        matchedKeyIdProvider: (GraderHomework) -> String,
        extraInstructions: String,
        model: String,
        concurrency: Int,
        autoCommitEach: Boolean,
        autoCommitLights: List<String>
    ): String = withContext(Dispatchers.IO) {
        val arr = JSONArray()
        items.forEach { hw ->
            arr.put(
                JSONObject()
                    .put("zuoyeId", hw.zuoyeId)
                    .put("title", hw.title)
                    .put("groupName", hw.groupName)
                    .put("course_code", hw.courseCode)
                    .put("homework_kind", hw.homeworkKind)
                    .put("topic", hw.topic)
                    .put("track", hw.handoutTrack)
                    .put("assignment_prompt", hw.assignmentPrompt)
                    .put("answer_key_id", matchedKeyIdProvider(hw))
                    .put("answer_files", JSONArray())
            )
        }
        val body = JSONObject()
            .put("items", arr)
            .put("auto_cache_answer", true)
            .put("extra_instructions", extraInstructions)
            .put("model", model)
            .put("concurrency", concurrency.coerceIn(1, 3))
            .put("resume", true)
            .put("skip_pull", false)
            .put("auto_commit_each", autoCommitEach)
            .put("auto_commit_lights", JSONArray(autoCommitLights))
        val resp = authedPost("/api/run-batch", body)
        resp.optString("job_id", "").ifBlank { throw ApiException(500, "未返回批量任务 ID") }
    }

    suspend fun pollJob(jobId: String, since: Int? = null): GraderJobStatus = withContext(Dispatchers.IO) {
        val qs = buildString {
            append("/api/job?id=").append(enc(jobId))
            if (since != null && since > 0) append("&since=").append(since)
        }
        val obj = authedGet(qs)
        parseJobStatus(obj)
    }

    suspend fun cancelJob(jobId: String) = withContext(Dispatchers.IO) {
        authedPost("/api/job/cancel", JSONObject().put("id", jobId))
    }

    suspend fun updateJobAutoCommit(
        jobId: String,
        enabled: Boolean,
        lights: List<String>
    ) = withContext(Dispatchers.IO) {
        authedPost(
            "/api/job/auto-commit",
            JSONObject()
                .put("id", jobId)
                .put("enabled", enabled)
                .put("lights", JSONArray(lights))
        )
    }

    suspend fun startCommit(
        zuoyeId: String,
        studentId: String = "",
        studentName: String = "",
        studentIds: List<String> = emptyList()
    ): String = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("zuoyeId", zuoyeId)
            .put("mode", "commit")
            .put("confirm_commit", true)
        if (studentId.isNotBlank()) {
            body.put("student_id", studentId)
            body.put("student", studentName)
        } else if (studentIds.isNotEmpty()) {
            body.put("student_ids", JSONArray(studentIds))
        }
        val resp = authedPost("/api/commit", body)
        resp.optString("job_id", "").ifBlank { throw ApiException(500, "未返回提交任务 ID") }
    }

    suspend fun loginAiwenOnServer(
        username: String,
        password: String,
        deviceType: String = "android"
    ): GraderAuthStatus = withContext(Dispatchers.IO) {
        val resp = authedPost(
            "/api/auth/login",
            JSONObject()
                .put("username", username.trim())
                .put("password", password)
                .put("auth_mode", "password")
                .put("device_type", deviceType)
        )
        parseAuthStatus(resp.optJSONObject("auth"))
    }

    suspend fun updateAiwenDeviceOnServer(deviceType: String): GraderAuthStatus = withContext(Dispatchers.IO) {
        val resp = authedPost(
            "/api/auth/mode",
            JSONObject()
                .put("auth_mode", "password")
                .put("device_type", deviceType)
        )
        parseAuthStatus(resp.optJSONObject("auth"))
    }

    suspend fun logoutAiwenOnServer(): GraderAuthStatus = withContext(Dispatchers.IO) {
        val resp = authedPost("/api/auth/logout", JSONObject())
        parseAuthStatus(resp.optJSONObject("auth"))
    }

    suspend fun uploadAnswerFile(filename: String, bytes: ByteArray): List<GraderAnswerFile> = withContext(Dispatchers.IO) {
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val resp = authedPost(
            "/api/upload-answer",
            JSONObject()
                .put("filename", filename)
                .put("content_base64", b64)
        )
        val arr = resp.optJSONArray("answers") ?: JSONArray()
        (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { parseAnswerFile(it) } }
    }

    suspend fun fetchWatcherStatus(): GraderWatcherSnapshot = withContext(Dispatchers.IO) {
        val resp = authedGet("/api/watcher/status")
        parseWatcherSnapshot(resp.optJSONObject("watcher"))
    }

    suspend fun saveWatcherConfig(config: GraderWatcherConfig): GraderWatcherSnapshot = withContext(Dispatchers.IO) {
        val resp = authedPost(
            "/api/watcher/config",
            JSONObject()
                .put("enabled", config.enabled)
                .put("interval_minutes", config.intervalMinutes)
                .put("lookback_days", config.lookbackDays)
                .put("model", config.model)
                .put("auto_submit_lights", JSONArray(config.autoSubmitLights))
                .put("webhook_url", config.webhookUrl)
                .put("dry_run", config.dryRun)
        )
        parseWatcherSnapshot(resp.optJSONObject("watcher"))
    }

    suspend fun triggerWatcherRunNow(dryRun: Boolean? = null): GraderWatcherSnapshot = withContext(Dispatchers.IO) {
        val body = JSONObject()
        if (dryRun != null) body.put("dry_run", dryRun)
        val resp = authedPost("/api/watcher/run-now", body)
        parseWatcherSnapshot(resp.optJSONObject("watcher"))
    }

    suspend fun testWatcherWebhook(webhookUrl: String): String = withContext(Dispatchers.IO) {
        val resp = authedPost("/api/watcher/test-webhook", JSONObject().put("webhook_url", webhookUrl))
        resp.optString("message", "测试推送已发送")
    }

    suspend fun createTgBindLink(): GraderTgBindLink = withContext(Dispatchers.IO) {
        val resp = authedPost("/api/watcher/tg-bind-link", JSONObject())
        GraderTgBindLink(
            botUsername = resp.optString("bot_username", ""),
            code = resp.optString("code", ""),
            url = resp.optString("url", ""),
            expiresIn = resp.optInt("expires_in", 600)
        )
    }

    suspend fun unbindTg(): GraderWatcherSnapshot = withContext(Dispatchers.IO) {
        val resp = authedPost("/api/watcher/tg-unbind", JSONObject())
        parseWatcherSnapshot(resp.optJSONObject("watcher"))
    }

    suspend fun testTgBinding(): String = withContext(Dispatchers.IO) {
        val resp = authedPost("/api/watcher/tg-test", JSONObject())
        resp.optString("message", "Telegram 测试推送已发送")
    }

    // ---------------------------------------------------------------- 学情与班级错题分析 API

    suspend fun fetchAnalyticsOverview(forceRefresh: Boolean = false): GraderAnalyticsOverview = withContext(Dispatchers.IO) {
        val path = "/api/analytics/overview" + if (forceRefresh) "?refresh=1" else ""
        val obj = authedGet(path)
        parseAnalyticsOverview(obj)
    }

    suspend fun fetchHomeworkAnalytics(
        zuoyeId: String,
        groupMode: String = "sub",
        refreshRemote: Boolean = false
    ): GraderAnalyticsHomework = withContext(Dispatchers.IO) {
        val qs = "/api/analytics/homework?zuoyeId=${enc(zuoyeId)}&group_mode=${enc(groupMode)}&refresh=${if (refreshRemote) 1 else 0}"
        val obj = authedGet(qs)
        parseAnalyticsHomework(obj)
    }

    suspend fun fetchClassAnalytics(
        groupName: String,
        days: Int = 30,
        groupMode: String = "sub"
    ): GraderAnalyticsClass = withContext(Dispatchers.IO) {
        val qs = "/api/analytics/class?group_name=${enc(groupName)}&days=$days&group_mode=${enc(groupMode)}"
        val obj = authedGet(qs)
        parseAnalyticsClass(obj)
    }

    suspend fun fetchStudentAnalytics(studentId: String): GraderAnalyticsStudent = withContext(Dispatchers.IO) {
        val obj = authedGet("/api/analytics/student?student_id=${enc(studentId)}")
        parseAnalyticsStudent(obj)
    }

    suspend fun generateAnalyticsAiDiagnosis(
        scopeType: String,
        zuoyeId: String = "",
        groupName: String = "",
        days: Int = 30,
        groupMode: String = "sub",
        model: String = "",
        force: Boolean = true
    ): GraderAiReport? = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("scope_type", scopeType)
            .put("zuoyeId", zuoyeId)
            .put("group_name", groupName)
            .put("days", days)
            .put("group_mode", groupMode)
            .put("model", model)
            .put("force", force)
        val resp = authedPost("/api/analytics/ai-diagnose", body)
        parseAiReport(resp.optJSONObject("aiReport"))
    }

    suspend fun pushAnalyticsToTg(zuoyeId: String, groupMode: String = "sub"): String = withContext(Dispatchers.IO) {
        val resp = authedPost(
            "/api/analytics/push-tg",
            JSONObject()
                .put("zuoyeId", zuoyeId)
                .put("group_mode", groupMode)
        )
        resp.optString("message", "已推送班级错题报告至 Telegram")
    }

    suspend fun downloadAnalyticsExport(
        zuoyeId: String,
        format: String,
        groupMode: String = "sub",
        anonymous: Boolean = true
    ): Pair<String, ByteArray> = withContext(Dispatchers.IO) {
        val fmt = if (format.lowercase() == "docx") "docx" else "html"
        val path = "/api/analytics/export?zuoyeId=${enc(zuoyeId)}&format=$fmt&group_mode=${enc(groupMode)}&anonymous=${if (anonymous) 1 else 0}"
        val bytes = authedGetBytes(path)
        val tag = if (anonymous) "匿名投屏版" else "教师内部版"
        val ext = if (fmt == "docx") "docx" else "html"
        "错题讲评单_${zuoyeId}_${tag}.$ext" to bytes
    }

    // ---------------------------------------------------------------- HTTP 传输与自动续签

    private fun authedGet(path: String): JSONObject = authedRequest("GET", path, null)

    private fun authedPost(path: String, body: JSONObject): JSONObject = authedRequest("POST", path, body)

    private fun authedGetBytes(path: String): ByteArray {
        val cfg = vault.load()
            ?: throw AuthRequiredException("请先配置并登录云端批改工作台")
        if (cfg.serverUrl.isBlank()) {
            throw AuthRequiredException("请先填写云端工作台服务器地址")
        }
        return try {
            rawGetBytes(cfg.serverUrl, path, cfg.token)
        } catch (ex: AuthRequiredException) {
            if (cfg.username.isBlank() || cfg.password.isEmpty()) throw ex
            val loginResp = rawRequest(
                cfg.serverUrl,
                "POST",
                "/api/admin/login",
                JSONObject()
                    .put("username", cfg.username)
                    .put("password", cfg.password)
                    .put("return_token", true),
                ""
            )
            val newToken = loginResp.optString("token", "").trim()
            if (newToken.isBlank()) throw ex
            vault.updateToken(newToken)
            rawGetBytes(cfg.serverUrl, path, newToken)
        }
    }

    private fun rawGetBytes(baseUrl: String, path: String, token: String): ByteArray {
        val fullUrl = "${baseUrl.trimEnd('/')}$path"
        val conn = (URL(fullUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = 60_000
            useCaches = false
            doInput = true
            if (token.isNotBlank()) {
                setRequestProperty("Authorization", "Bearer $token")
            }
        }
        try {
            val code = conn.responseCode
            if (code == 401) {
                throw AuthRequiredException("登录已失效，请重新登录")
            }
            if (code !in 200..299) {
                val errText = conn.errorStream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
                val msg = try {
                    JSONObject(errText).optString("error", "")
                } catch (_: Exception) {
                    ""
                }.ifBlank { "导出失败（HTTP $code）" }
                throw ApiException(code, msg)
            }
            return conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    private fun authedRequest(method: String, path: String, jsonBody: JSONObject?): JSONObject {
        val cfg = vault.load()
            ?: throw AuthRequiredException("请先配置并登录云端批改工作台")
        if (cfg.serverUrl.isBlank()) {
            throw AuthRequiredException("请先填写云端工作台服务器地址")
        }
        return try {
            rawRequest(cfg.serverUrl, method, path, jsonBody, cfg.token)
        } catch (ex: AuthRequiredException) {
            if (cfg.username.isBlank() || cfg.password.isEmpty()) throw ex
            // 自动利用本地加密账密重新签发 Bearer Token 后重试一次
            val loginResp = rawRequest(
                cfg.serverUrl,
                "POST",
                "/api/admin/login",
                JSONObject()
                    .put("username", cfg.username)
                    .put("password", cfg.password)
                    .put("return_token", true),
                ""
            )
            val newToken = loginResp.optString("token", "").trim()
            if (newToken.isBlank()) throw ex
            vault.updateToken(newToken)
            rawRequest(cfg.serverUrl, method, path, jsonBody, newToken)
        }
    }

    private fun rawRequest(
        baseUrl: String,
        method: String,
        path: String,
        jsonBody: JSONObject?,
        token: String
    ): JSONObject {
        val fullUrl = "${baseUrl.trimEnd('/')}$path"
        val conn = (URL(fullUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            useCaches = false
            doInput = true
            setRequestProperty("Accept", "application/json")
            if (token.isNotBlank()) {
                setRequestProperty("Authorization", "Bearer $token")
            }
            if (jsonBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (jsonBody != null) {
                val bytes = jsonBody.toString().toByteArray(StandardCharsets.UTF_8)
                conn.outputStream.use { it.write(bytes) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val rawText = if (stream != null) {
                BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8)).use { it.readText() }
            } else {
                ""
            }
            val parsed = try {
                if (rawText.trimStart().startsWith("{")) JSONObject(rawText) else JSONObject()
            } catch (_: Exception) {
                JSONObject()
            }
            if (code == 401) {
                throw AuthRequiredException(parsed.optString("error", "登录已失效，请重新登录"))
            }
            if (code !in 200..299) {
                val msg = parsed.optString("error", "").ifBlank { "请求失败（HTTP $code）" }
                throw ApiException(code, msg)
            }
            val err = parsed.optString("error", "")
            if (err.isNotBlank()) {
                throw ApiException(code, err)
            }
            return parsed
        } finally {
            conn.disconnect()
        }
    }

    // ---------------------------------------------------------------- JSON 解析

    private fun parseInitInfo(obj: JSONObject): GraderInitInfo {
        val uObj = obj.optJSONObject("user") ?: JSONObject()
        val user = GraderUserInfo(
            username = uObj.optString("username", ""),
            displayName = uObj.optString("display_name", uObj.optString("username", "")),
            role = uObj.optString("role", "teacher"),
            isAdmin = uObj.optBoolean("is_admin", false),
            assignedModel = uObj.optString("assigned_model", "")
        )
        val envObj = obj.optJSONObject("env") ?: JSONObject()
        val auth = parseAuthStatus(envObj.optJSONObject("auth"))
        val mArr = obj.optJSONArray("models") ?: JSONArray()
        val models = (0 until mArr.length()).mapNotNull { i ->
            mArr.optJSONObject(i)?.let {
                GraderModelOption(
                    id = it.optString("id", ""),
                    label = it.optString("label", it.optString("id", "")),
                    engine = it.optString("engine", "agy")
                )
            }
        }
        val kArr = obj.optJSONArray("learned_keys") ?: JSONArray()
        val keys = (0 until kArr.length()).mapNotNull { i -> kArr.optJSONObject(i)?.let { parseAnswerKey(it) } }
        val aArr = obj.optJSONArray("answers") ?: JSONArray()
        val files = (0 until aArr.length()).mapNotNull { i -> aArr.optJSONObject(i)?.let { parseAnswerFile(it) } }
        val watcher = parseWatcherSnapshot(obj.optJSONObject("watcher"))
        val activeJob = obj.optJSONObject("active_job")?.let { parseJobStatus(it) }
        return GraderInitInfo(
            user = user,
            auth = auth,
            models = models,
            defaultModel = obj.optString("default_model", user.assignedModel),
            learnedKeys = keys,
            answerFiles = files,
            watcher = watcher,
            activeJob = activeJob
        )
    }

    private fun parseAuthStatus(obj: JSONObject?): GraderAuthStatus {
        if (obj == null) return GraderAuthStatus(loggedIn = false)
        return GraderAuthStatus(
            loggedIn = obj.optBoolean("logged_in", false),
            username = obj.optString("username", ""),
            teacherName = obj.optString("teacher_name", ""),
            orgName = obj.optString("org_name", ""),
            source = obj.optString("source", ""),
            deviceType = obj.optString("device_type", "android").ifBlank { "android" },
            deviceLabel = obj.optString("device_label", ""),
            deviceShortLabel = obj.optString("device_short_label", ""),
            message = obj.optString("message", ""),
            hasSavedCredentials = obj.optBoolean("has_saved_credentials", false)
        )
    }

    private fun parseAnswerKey(obj: JSONObject): GraderAnswerKey {
        val cc = obj.optJSONArray("covered_classes")
        val classes = if (cc != null) (0 until cc.length()).map { cc.optString(it) }.filter { it.isNotBlank() } else emptyList()
        val tNum = if (obj.isNull("topic_num")) null else obj.optInt("topic_num")
        return GraderAnswerKey(
            keyId = obj.optString("key_id", ""),
            title = obj.optString("title", ""),
            courseCode = obj.optString("course_code", ""),
            courseLabel = obj.optString("course_label", ""),
            track = obj.optString("track", ""),
            topic = obj.optString("topic", ""),
            topicNum = tNum,
            homeworkKind = obj.optString("homework_kind", ""),
            questionCount = obj.optInt("question_count", 0),
            sizeKb = obj.optDouble("size_kb", 0.0),
            coveredClasses = classes
        )
    }

    private fun parseAnswerFile(obj: JSONObject): GraderAnswerFile {
        val tNum = if (obj.isNull("detected_topic_num")) null else obj.optInt("detected_topic_num")
        return GraderAnswerFile(
            name = obj.optString("name", ""),
            relPath = obj.optString("rel_path", ""),
            absPath = obj.optString("abs_path", ""),
            sizeKb = obj.optDouble("size_kb", 0.0),
            detectedCourse = obj.optString("detected_course", ""),
            detectedTrack = obj.optString("detected_track", ""),
            detectedTopicNum = tNum
        )
    }

    private fun parseWatcherSnapshot(obj: JSONObject?): GraderWatcherSnapshot {
        if (obj == null) return GraderWatcherSnapshot()
        val cfgObj = obj.optJSONObject("config") ?: JSONObject()
        val stObj = obj.optJSONObject("state") ?: JSONObject()
        val lightsArr = cfgObj.optJSONArray("auto_submit_lights")
        val lights = if (lightsArr != null) {
            (0 until lightsArr.length()).map { lightsArr.optString(it) }.filter { it.isNotBlank() }
        } else {
            listOf("green", "yellow")
        }
        val logsArr = stObj.optJSONArray("logs")
        val logs = if (logsArr != null) {
            (0 until logsArr.length()).map { logsArr.optString(it) }
        } else {
            emptyList()
        }
        val tgObj = obj.optJSONObject("tg_binding")
        val tgBinding = if (tgObj != null) {
            GraderTgBinding(
                bound = tgObj.optBoolean("bound", false),
                chatId = tgObj.optString("chat_id", ""),
                tgUsername = tgObj.optString("tg_username", ""),
                tgDisplayName = tgObj.optString("tg_display_name", ""),
                boundAtText = tgObj.optString("bound_at_text", ""),
                botConfigured = tgObj.optBoolean("bot_configured", false),
                botUsername = tgObj.optString("bot_username", "")
            )
        } else {
            GraderTgBinding()
        }
        return GraderWatcherSnapshot(
            running = stObj.optBoolean("running", false),
            lastStatus = stObj.optString("last_status", ""),
            lastSummary = stObj.optString("last_summary", ""),
            lastFinishText = stObj.optString("last_finish_text", ""),
            nextRunText = stObj.optString("next_run_text", ""),
            logs = logs,
            config = GraderWatcherConfig(
                enabled = cfgObj.optBoolean("enabled", false),
                intervalMinutes = cfgObj.optInt("interval_minutes", 60),
                lookbackDays = cfgObj.optInt("lookback_days", 14),
                model = cfgObj.optString("model", ""),
                autoSubmitLights = lights.ifEmpty { listOf("green", "yellow") },
                webhookUrl = cfgObj.optString("webhook_url", ""),
                dryRun = cfgObj.optBoolean("dry_run", false)
            ),
            tgBinding = tgBinding
        )
    }

    private fun parseIgnoredList(arr: JSONArray?): List<GraderIgnoredHomework> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let {
                GraderIgnoredHomework(
                    zuoyeId = it.optString("zuoyeId", ""),
                    title = it.optString("title", ""),
                    groupName = it.optString("groupName", ""),
                    ignoredText = it.optString("ignored_text", "")
                )
            }
        }
    }

    private fun parseHomework(obj: JSONObject): GraderHomework {
        val tNum = if (obj.isNull("topic_num")) null else obj.optInt("topic_num")
        return GraderHomework(
            zuoyeId = obj.optString("zuoyeId", ""),
            groupId = obj.opt("groupId")?.toString().orEmpty(),
            groupName = obj.optString("groupName", ""),
            title = obj.optString("title", "未命名作业"),
            createTime = obj.optLong("createTime", 0L),
            createTimeText = obj.optString("createTimeText", ""),
            ungraded = obj.optInt("ungraded", 0),
            ungradedInitial = obj.optInt("ungraded_initial", obj.optInt("ungraded", 0)),
            ungradedRevision = obj.optInt("ungraded_revision", 0),
            submitted = obj.optInt("submitted", 0),
            graded = obj.optInt("graded", 0),
            total = obj.optInt("total", 0),
            assignmentPrompt = obj.optString("assignment_prompt", ""),
            hasManifest = obj.optBoolean("has_manifest", false),
            hasDrafts = obj.optBoolean("has_drafts", false),
            draftAllCommitted = obj.optBoolean("draft_all_committed", false),
            courseCode = obj.optString("course_code", ""),
            courseLabel = obj.optString("course_label", ""),
            classType = obj.optString("class_type", ""),
            handoutTrack = obj.optString("handout_track", ""),
            handoutTrackLabel = obj.optString("handout_track_label", ""),
            topic = obj.optString("topic", ""),
            topicNum = tNum,
            homeworkKind = obj.optString("homework_kind", ""),
            homeworkKindLabel = obj.optString("homework_kind_label", ""),
            matchedAnswerKeyId = obj.optString("matched_answer_key_id", ""),
            matchedAnswerKeyTitle = obj.optString("matched_answer_key_title", "")
        )
    }

    private fun parseJobStatus(obj: JSONObject): GraderJobStatus {
        val logsArr = obj.optJSONArray("logs")
        val logs = if (logsArr != null) (0 until logsArr.length()).map { logsArr.optString(it) } else emptyList()
        val lightsArr = obj.optJSONArray("auto_commit_lights")
        val lights = if (lightsArr != null) {
            (0 until lightsArr.length()).map { lightsArr.optString(it) }.filter { it.isNotBlank() }
        } else {
            listOf("green", "yellow")
        }
        val qArr = obj.optJSONArray("batch_queue")
        val queue = if (qArr != null) {
            (0 until qArr.length()).mapNotNull { i ->
                qArr.optJSONObject(i)?.let {
                    GraderBatchQueueItem(
                        zuoyeId = it.optString("zuoyeId", ""),
                        title = it.optString("title", ""),
                        groupName = it.optString("groupName", ""),
                        status = it.optString("status", "pending"),
                        completedStudents = it.optInt("completed_students", 0),
                        totalStudents = it.optInt("total_students", 0),
                        autoCommitted = it.optInt("auto_committed", 0),
                        currentStudentName = it.optString("current_student_name", ""),
                        error = it.optString("error", "")
                    )
                }
            }
        } else {
            emptyList()
        }

        val resObj = obj.optJSONObject("result")
        var commitOk = 0
        var autoCommitSub = 0
        var firstSuccess = ""
        var usedKey = ""
        if (resObj != null) {
            val resultsArr = resObj.optJSONArray("results")
            if (resultsArr != null) {
                for (i in 0 until resultsArr.length()) {
                    val item = resultsArr.optJSONObject(i) ?: continue
                    val err = item.optString("error", "")
                    val skipped = item.optBoolean("skipped", false)
                    val code = item.optInt("code", 0)
                    if (err.isBlank() && !skipped && code == 0) commitOk += 1
                }
            }
            val acObj = resObj.optJSONObject("auto_commit")
            if (acObj != null) {
                autoCommitSub = acObj.optJSONArray("submitted")?.length() ?: 0
            }
            firstSuccess = resObj.optString("first_success_zuoye_id", "")
            usedKey = resObj.optString("answer_key_id", "")
        }

        return GraderJobStatus(
            id = obj.optString("id", ""),
            kind = obj.optString("kind", ""),
            zuoyeId = obj.optString("zuoyeId", ""),
            currentZuoyeId = obj.optString("current_zuoye_id", ""),
            currentLabel = obj.optString("current_label", ""),
            currentStudentName = obj.optString("current_student_name", ""),
            autoCommitEach = obj.optBoolean("auto_commit_each", false),
            autoCommitLights = lights.ifEmpty { listOf("green", "yellow") },
            completedStudents = obj.optInt("completed_students", 0),
            totalStudents = obj.optInt("total_students", 0),
            autoCommittedCount = obj.optInt("auto_committed_count", 0),
            batchIndex = obj.optInt("batch_index", 0),
            batchTotal = obj.optInt("batch_total", 0),
            batchQueue = queue,
            status = obj.optString("status", "running"),
            logs = logs,
            logSeq = obj.optInt("log_seq", logs.size),
            incremental = obj.optBoolean("incremental", false),
            error = obj.optString("error", ""),
            elapsedSeconds = obj.optDouble("elapsed_s", 0.0),
            commitOkCount = commitOk,
            autoCommitResultCount = autoCommitSub,
            firstSuccessZuoyeId = firstSuccess,
            usedAnswerKeyId = usedKey
        )
    }

    private fun parseReview(obj: JSONObject): GraderReview {
        val exists = obj.optBoolean("exists", false)
        val zid = obj.optString("zuoyeId", "")
        if (!exists) return GraderReview(exists = false, zuoyeId = zid)
        val qcArr = obj.optJSONArray("quick_comments")
        val quickComments = if (qcArr != null) {
            (0 until qcArr.length()).map { qcArr.optString(it) }.filter { it.isNotBlank() }
        } else {
            emptyList()
        }
        val cArr = obj.optJSONArray("cards") ?: JSONArray()
        val cards = (0 until cArr.length()).mapNotNull { i ->
            cArr.optJSONObject(i)?.let { parseReviewCard(it) }
        }
        return GraderReview(
            exists = true,
            zuoyeId = zid,
            title = obj.optString("title", zid),
            hasDrafts = obj.optBoolean("has_drafts", false),
            quickComments = quickComments,
            cards = cards,
            auditCount = obj.optInt("audit_count", 0)
        )
    }

    private fun parseReviewCard(obj: JSONObject): GraderReviewCard {
        val countsObj = obj.optJSONObject("counts") ?: JSONObject()
        val flagsArr = obj.optJSONArray("flags")
        val flags = if (flagsArr != null) (0 until flagsArr.length()).map { flagsArr.optString(it) }.filter { it.isNotBlank() } else emptyList()
        val qArr = obj.optJSONArray("questions")
        val questions = if (qArr != null) {
            (0 until qArr.length()).mapNotNull { i ->
                qArr.optJSONObject(i)?.let {
                    val rawV = it.optString("verdict", "wrong").lowercase()
                    val normV = if (rawV == "partial") "half" else rawV
                    GraderQuestionItem(
                        index = i,
                        qid = it.optString("qid", "${i + 1}"),
                        verdict = normV,
                        studentAnswer = it.optString("student_answer", ""),
                        note = it.optString("note", "")
                    )
                }
            }
        } else {
            emptyList()
        }
        val pArr = obj.optJSONArray("previews")
        val previews = if (pArr != null) {
            (0 until pArr.length()).mapNotNull { i ->
                pArr.optJSONObject(i)?.let {
                    GraderPreviewPage(
                        page = it.optInt("page", i + 1),
                        previewUrl = it.optString("preview_url", ""),
                        rawUrl = it.optString("raw_url", ""),
                        rotateDeg = it.optInt("rotate_deg", 0)
                    )
                }
            }
        } else {
            emptyList()
        }
        val auditObj = obj.optJSONObject("audit")
        val audit = auditObj?.let {
            GraderStudentAudit(
                code = it.optInt("code", -1),
                scoreAfter = if (it.isNull("score_after")) null else it.optInt("score_after"),
                statusAfter = if (it.isNull("status_after")) null else it.optInt("status_after")
            )
        }
        val scoreVal = if (obj.isNull("score")) null else obj.optInt("score")
        return GraderReviewCard(
            studentId = obj.opt("studentId")?.toString().orEmpty(),
            studentName = obj.optString("studentName", ""),
            zuoyesId = obj.optString("zuoyesId", ""),
            trafficLight = obj.optString("traffic_light", "green").lowercase(),
            skip = obj.optBoolean("skip", false),
            isRevision = obj.optBoolean("is_revision", false),
            score = scoreVal,
            autoScore = obj.optInt("auto_score", -1),
            correctCount = countsObj.optInt("correct", 0),
            wrongCount = countsObj.optInt("wrong", 0),
            halfCount = countsObj.optInt("half", 0),
            grade = obj.optString("grade", "-").ifBlank { "-" },
            needsRevision = obj.optBoolean("needs_revision", false),
            comment = obj.optString("comment", ""),
            flags = flags,
            questions = questions,
            previews = previews,
            audit = audit
        )
    }

    // ---------------------------------------------------------------- 学情分析 JSON 解析

    private fun optNullableDouble(obj: JSONObject, key: String): Double? {
        if (obj.isNull(key)) return null
        val v = obj.optDouble(key, Double.NaN)
        return if (v.isNaN()) null else v
    }

    private fun optNullableInt(obj: JSONObject, key: String): Int? {
        if (obj.isNull(key)) return null
        return obj.optInt(key)
    }

    private fun parseStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).map { arr.optString(it, "") }.filter { it.isNotBlank() }
    }

    private fun parseFirstPreviewUrl(arr: JSONArray?): String {
        if (arr == null || arr.length() == 0) return ""
        return arr.optJSONObject(0)?.optString("url", "").orEmpty()
    }

    private fun parseCommonWrongs(arr: JSONArray?): List<GraderAnalyticsCommonWrong> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let {
                GraderAnalyticsCommonWrong(
                    answer = it.optString("answer", ""),
                    count = it.optInt("count", 0)
                )
            }
        }
    }

    private fun parseAnalyticsOverview(obj: JSONObject): GraderAnalyticsOverview {
        val hwArr = obj.optJSONArray("homeworks") ?: JSONArray()
        val homeworks = (0 until hwArr.length()).mapNotNull { i ->
            hwArr.optJSONObject(i)?.let {
                GraderAnalyticsHomeworkEntry(
                    zuoyeId = it.optString("zuoyeId", ""),
                    title = it.optString("title", ""),
                    groupName = it.optString("groupName", ""),
                    gradedCount = it.optInt("gradedCount", 0),
                    totalStudents = it.optInt("totalStudents", 0),
                    avgScore = optNullableDouble(it, "avgScore")
                )
            }
        }
        val clsArr = obj.optJSONArray("classes") ?: JSONArray()
        val classes = (0 until clsArr.length()).mapNotNull { i ->
            clsArr.optJSONObject(i)?.let {
                GraderAnalyticsClassEntry(
                    groupName = it.optString("groupName", ""),
                    homeworkCount = it.optInt("homeworkCount", 0)
                )
            }
        }
        val stuArr = obj.optJSONArray("students") ?: JSONArray()
        val students = (0 until stuArr.length()).mapNotNull { i ->
            stuArr.optJSONObject(i)?.let {
                GraderAnalyticsStudentEntry(
                    studentId = it.optString("studentId", ""),
                    studentName = it.optString("studentName", ""),
                    groupName = it.optString("groupName", ""),
                    hwCount = it.optInt("hwCount", 0),
                    avgScore = optNullableDouble(it, "avgScore"),
                    totalWrong = it.optInt("totalWrong", 0)
                )
            }
        }
        return GraderAnalyticsOverview(
            homeworks = homeworks,
            classes = classes,
            students = students,
            isAdmin = obj.optBoolean("is_admin", false),
            models = parseStringList(obj.optJSONArray("models")),
            defaultModel = obj.optString("default_model", "")
        )
    }

    private fun parseAiReport(obj: JSONObject?): GraderAiReport? {
        if (obj == null) return null
        val rep = obj.optJSONObject("report") ?: return null
        val kdArr = rep.optJSONArray("key_difficulties")
        val kds = if (kdArr != null) {
            (0 until kdArr.length()).mapNotNull { i ->
                kdArr.optJSONObject(i)?.let {
                    GraderAiDifficulty(
                        qid = it.optString("qid", ""),
                        title = it.optString("title", ""),
                        lossRate = it.optString("loss_rate", ""),
                        commonMistakes = it.optString("common_mistakes", ""),
                        rootCauses = it.optString("root_causes", ""),
                        teachingTip = it.optString("teaching_tip", "")
                    )
                }
            }
        } else {
            emptyList()
        }
        val lp = rep.optJSONObject("lecture_plan")
        fun joinStrOrArr(o: JSONObject?, k: String): String {
            if (o == null || o.isNull(k)) return ""
            val arr = o.optJSONArray(k)
            return if (arr != null) parseStringList(arr).joinToString("；") else o.optString(k, "")
        }
        val tArr = rep.optJSONArray("student_tiers")
        val tiers = if (tArr != null) {
            (0 until tArr.length()).mapNotNull { i ->
                tArr.optJSONObject(i)?.let {
                    val sArr = it.optJSONArray("students")
                    val stus = if (sArr != null) {
                        parseStringList(sArr)
                    } else {
                        it.optString("students", "").split("、", ",", "，").map { s -> s.trim() }.filter { s -> s.isNotBlank() }
                    }
                    GraderAiStudentTier(
                        label = it.optString("label", it.optString("tier", "重点关注")),
                        students = stus,
                        focus = it.optString("focus", ""),
                        action = it.optString("action", "")
                    )
                }
            }
        } else {
            emptyList()
        }
        val report = GraderAiReport(
            updatedText = obj.optString("updated_text", ""),
            model = obj.optString("model", ""),
            stale = obj.optBoolean("stale", false),
            overview = rep.optString("overview", ""),
            keyDifficulties = kds,
            mustExplain = joinStrOrArr(lp, "must_explain"),
            briefMention = joinStrOrArr(lp, "brief_mention"),
            pacingTip = lp?.optString("pacing_tip", "").orEmpty(),
            studentTiers = tiers
        )
        return if (report.hasContent) report else null
    }

    private fun parseQuestionStudents(arr: JSONArray?): List<GraderAnalyticsQuestionStudent> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            arr.optJSONObject(i)?.let {
                GraderAnalyticsQuestionStudent(
                    studentId = it.optString("studentId", ""),
                    studentName = it.optString("studentName", ""),
                    verdict = it.optString("verdict", ""),
                    studentAnswer = it.optString("student_answer", ""),
                    note = it.optString("note", ""),
                    previewUrl = parseFirstPreviewUrl(it.optJSONArray("previews"))
                )
            }
        }
    }

    private fun parseAnalyticsHomework(obj: JSONObject): GraderAnalyticsHomework {
        val sm = obj.optJSONObject("summary") ?: JSONObject()
        val lights = sm.optJSONObject("lights") ?: JSONObject()
        val distObj = sm.optJSONObject("scoreDist") ?: JSONObject()
        val distMap = linkedMapOf<String, Int>()
        listOf("90-100", "80-89", "70-79", "60-69", "<60").forEach { k ->
            distMap[k] = distObj.optInt(k, 0)
        }
        val qArr = obj.optJSONArray("questions") ?: JSONArray()
        val questions = (0 until qArr.length()).mapNotNull { i ->
            qArr.optJSONObject(i)?.let {
                GraderAnalyticsQuestionStat(
                    qid = it.optString("qid", ""),
                    weightedLossRate = it.optDouble("weighted_loss_rate", 0.0),
                    errorRate = it.optDouble("error_rate", 0.0),
                    halfRate = it.optDouble("half_rate", 0.0),
                    wrongCount = it.optInt("wrong_count", 0),
                    missingCount = it.optInt("missing_count", 0),
                    halfCount = it.optInt("half_count", 0),
                    correctCount = it.optInt("correct_count", 0),
                    attempted = it.optInt("attempted", 0),
                    standardAnswer = it.optString("standard_answer", ""),
                    keySteps = it.optString("key_steps", ""),
                    commonWrongAnswers = parseCommonWrongs(it.optJSONArray("common_wrong_answers")),
                    wrongStudents = parseQuestionStudents(it.optJSONArray("wrong_students")),
                    halfStudents = parseQuestionStudents(it.optJSONArray("half_students")),
                    missingStudents = parseQuestionStudents(it.optJSONArray("missing_students"))
                )
            }
        }
        val sArr = obj.optJSONArray("students") ?: JSONArray()
        val students = (0 until sArr.length()).mapNotNull { i ->
            sArr.optJSONObject(i)?.let {
                GraderAnalyticsStudentRow(
                    studentId = it.optString("studentId", ""),
                    studentName = it.optString("studentName", ""),
                    score = optNullableInt(it, "score"),
                    committed = it.optBoolean("committed", false),
                    isRevision = it.optBoolean("isRevision", false),
                    needsRevision = it.optBoolean("needsRevision", false),
                    wrongQids = parseStringList(it.optJSONArray("wrongQids")),
                    halfQids = parseStringList(it.optJSONArray("halfQids")),
                    previewUrl = parseFirstPreviewUrl(it.optJSONArray("previews"))
                )
            }
        }
        val uArr = obj.optJSONArray("unsubmitted") ?: JSONArray()
        val unsub = (0 until uArr.length()).mapNotNull { i ->
            uArr.optJSONObject(i)?.let {
                it.optString("studentName", it.optString("studentId", "")).takeIf { n -> n.isNotBlank() }
            }
        }
        return GraderAnalyticsHomework(
            zuoyeId = obj.optString("zuoyeId", ""),
            title = obj.optString("title", ""),
            groupName = obj.optString("groupName", ""),
            gradedCount = sm.optInt("gradedCount", 0),
            totalStudents = sm.optInt("totalStudents", 0),
            coveragePct = sm.optDouble("coveragePct", 0.0),
            committedCount = sm.optInt("committedCount", 0),
            draftCount = sm.optInt("draftCount", 0),
            avgScore = optNullableDouble(sm, "avgScore"),
            maxScore = optNullableInt(sm, "maxScore"),
            minScore = optNullableInt(sm, "minScore"),
            needsRevisionCount = sm.optInt("needsRevisionCount", 0),
            unsubmittedCount = sm.optInt("unsubmittedCount", 0),
            questionCount = sm.optInt("questionCount", 0),
            greenCount = lights.optInt("green", 0),
            yellowCount = lights.optInt("yellow", 0),
            redCount = lights.optInt("red", 0),
            scoreDist = distMap,
            questions = questions,
            students = students,
            unsubmittedNames = unsub,
            aiReport = parseAiReport(obj.optJSONObject("aiReport"))
        )
    }

    private fun parseAnalyticsClass(obj: JSONObject): GraderAnalyticsClass {
        val sm = obj.optJSONObject("summary") ?: JSONObject()
        val hArr = obj.optJSONArray("topHardQuestions") ?: JSONArray()
        val hardQs = (0 until hArr.length()).mapNotNull { i ->
            hArr.optJSONObject(i)?.let {
                GraderAnalyticsHardQuestion(
                    zuoyeId = it.optString("zuoyeId", ""),
                    hwTitle = it.optString("hwTitle", ""),
                    qid = it.optString("qid", ""),
                    weightedLossRate = it.optDouble("weighted_loss_rate", 0.0),
                    errorCount = it.optInt("error_count", 0),
                    halfCount = it.optInt("half_count", 0),
                    attempted = it.optInt("attempted", 0),
                    commonWrongAnswers = parseCommonWrongs(it.optJSONArray("common_wrong_answers"))
                )
            }
        }
        val tArr = obj.optJSONArray("homeworkTrend") ?: JSONArray()
        val trends = (0 until tArr.length()).mapNotNull { i ->
            tArr.optJSONObject(i)?.let {
                GraderAnalyticsTrendRow(
                    zuoyeId = it.optString("zuoyeId", ""),
                    title = it.optString("title", ""),
                    groupName = it.optString("groupName", ""),
                    gradedCount = it.optInt("gradedCount", 0),
                    totalStudents = it.optInt("totalStudents", 0),
                    avgScore = optNullableDouble(it, "avgScore"),
                    topWrongQid = it.optString("topWrongQid", ""),
                    topLossRate = it.optDouble("topLossRate", 0.0),
                    updatedText = it.optString("updatedText", "")
                )
            }
        }
        val rArr = obj.optJSONArray("studentRanking") ?: JSONArray()
        val ranks = (0 until rArr.length()).mapNotNull { i ->
            rArr.optJSONObject(i)?.let {
                GraderAnalyticsStudentRank(
                    studentId = it.optString("studentId", ""),
                    studentName = it.optString("studentName", ""),
                    hwCount = it.optInt("hwCount", 0),
                    avgScore = optNullableDouble(it, "avgScore"),
                    wrongTotal = it.optInt("wrongTotal", 0),
                    halfTotal = it.optInt("halfTotal", 0),
                    needsRevisionCount = it.optInt("needsRevisionCount", 0)
                )
            }
        }
        return GraderAnalyticsClass(
            groupName = obj.optString("groupName", "全部班级"),
            homeworkCount = sm.optInt("homeworkCount", 0),
            studentCount = sm.optInt("studentCount", 0),
            submissionCount = sm.optInt("submissionCount", 0),
            overallAvgScore = optNullableDouble(sm, "overallAvgScore"),
            topHardQuestions = hardQs,
            homeworkTrend = trends,
            studentRanking = ranks,
            aiReport = parseAiReport(obj.optJSONObject("aiReport"))
        )
    }

    private fun parseAnalyticsStudent(obj: JSONObject): GraderAnalyticsStudent {
        val sm = obj.optJSONObject("summary") ?: JSONObject()
        val mArr = obj.optJSONArray("mistakes") ?: JSONArray()
        val mistakes = (0 until mArr.length()).mapNotNull { i ->
            mArr.optJSONObject(i)?.let {
                GraderAnalyticsStudentMistake(
                    zuoyeId = it.optString("zuoyeId", ""),
                    hwTitle = it.optString("hwTitle", ""),
                    qid = it.optString("qid", ""),
                    verdict = it.optString("verdict", ""),
                    studentAnswer = it.optString("student_answer", ""),
                    note = it.optString("note", ""),
                    standardAnswer = it.optString("standard_answer", ""),
                    keySteps = it.optString("key_steps", ""),
                    gradedText = it.optString("gradedText", ""),
                    previewUrl = parseFirstPreviewUrl(it.optJSONArray("previews"))
                )
            }
        }
        val hArr = obj.optJSONArray("history") ?: JSONArray()
        val history = (0 until hArr.length()).mapNotNull { i ->
            hArr.optJSONObject(i)?.let {
                GraderAnalyticsStudentHistory(
                    zuoyeId = it.optString("zuoyeId", ""),
                    title = it.optString("title", ""),
                    score = optNullableInt(it, "score"),
                    correctNum = it.optInt("correctNum", 0),
                    halfNum = it.optInt("halfNum", 0),
                    wrongNum = it.optInt("wrongNum", 0),
                    needsRevision = it.optBoolean("needsRevision", false),
                    gradedText = it.optString("gradedText", ""),
                    previewUrl = parseFirstPreviewUrl(it.optJSONArray("previews"))
                )
            }
        }
        return GraderAnalyticsStudent(
            studentId = obj.optString("studentId", ""),
            studentName = obj.optString("studentName", ""),
            groupName = obj.optString("groupName", ""),
            homeworkCount = sm.optInt("homeworkCount", 0),
            avgScore = optNullableDouble(sm, "avgScore"),
            maxScore = optNullableInt(sm, "maxScore"),
            minScore = optNullableInt(sm, "minScore"),
            unresolvedWrongCount = sm.optInt("unresolvedWrongCount", 0),
            unresolvedHalfCount = sm.optInt("unresolvedHalfCount", 0),
            mistakes = mistakes,
            history = history
        )
    }
}
