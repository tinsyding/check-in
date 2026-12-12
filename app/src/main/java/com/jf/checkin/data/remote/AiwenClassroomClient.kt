package com.jf.checkin.data.remote

import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream
import javax.net.ssl.HttpsURLConnection

/**
 * 爱问云 (aiwenyun.cn) 教师端接口客户端。
 *
 * 覆盖：教师登录、历史课堂分页查询、班级信息关联、上传历史课堂到机构后台、
 * 封面拉取与编辑（含标题修改）、板书生成轮询与下载。
 */
class AiwenClassroomClient {

    open class Problem(message: String) : IOException(message)
    class Expired : Problem("登录已失效，请重新登录")

    data class Lesson(
        val id: String,
        val recordId: String,
        val title: String,
        val teacherName: String,
        val longDesc: String,
        val directCoverUrl: String,
        val coverPath: String,
        val location: Any?,
        val editable: Boolean,
        val date: Long,
        val liveClassId: Long,
        val orgId: Long,
        val blockedReason: String,
        val uploaded: Boolean,
        val uncertain: Boolean = false,
        val groupName: String = ""
    ) {
        fun ready(): Boolean = blockedReason.isEmpty() && !uploaded && !uncertain

        fun label(): String = if (teacherName.isEmpty()) title else "$title（$teacherName）"

        val canEditTitle: Boolean
            get() = editable && recordId.isNotEmpty() && recordId != "null"

        val statusLabel: String
            get() = when {
                uploaded -> "已上传"
                uncertain -> "待核对"
                ready() -> "未上传"
                else -> blockedReason
            }
    }

    data class SessionInfo(
        val teacher: String,
        val org: String,
        val orgId: Long,
        val canUpload: Boolean,
        val credentialsVersion: Long
    )

    @Volatile
    private var token: String? = null

    @Volatile
    var sessionInfo: SessionInfo? = null
        private set

    private val locations = ConcurrentHashMap<String, JSONObject>()
    private val sentIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

    val isLoggedIn: Boolean
        get() = token != null && sessionInfo != null

    fun hasValidSessionFor(credentialsVersion: Long): Boolean {
        val info = sessionInfo ?: return false
        return token != null && info.credentialsVersion == credentialsVersion
    }

    fun clearSession() {
        token = null
        sessionInfo = null
        locations.clear()
        sentIds.clear()
    }

    companion object {
        private const val HOST = "https://www.aiwenyun.cn/"
        private const val VERSION = "5.74.1065"
        private const val MAX_RESPONSE_BYTES = 8 * 1024 * 1024
        private const val MAX_DOWNLOAD_BYTES = 32 * 1024 * 1024
        private val SAFE_MSG_REGEX = Regex("[\\u4e00-\\u9fff，。！、：\\s0-9（）]{1,64}")

        fun passwordDigest(password: String): String {
            val digest = MessageDigest.getInstance("MD5")
                .digest(password.toByteArray(StandardCharsets.UTF_8))
            val sb = StringBuilder(digest.size * 2)
            for (b in digest) {
                sb.append(String.format(Locale.ROOT, "%02x", b.toInt() and 0xFF))
            }
            return sb.toString()
        }

        private fun readStream(source: InputStream, limit: Int): ByteArray {
            BufferedInputStream(source).use { input ->
                input.mark(2)
                val b1 = input.read()
                val b2 = input.read()
                val isGzip = b1 == 31 && b2 == 139
                input.reset()
                val dataStream: InputStream = if (isGzip) GZIPInputStream(input) else input
                dataStream.use { data ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16384)
                    while (true) {
                        val n = data.read(buf)
                        if (n == -1) break
                        if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                        if (out.size() + n > limit) throw Problem("文件过大，请在电脑上导出")
                        out.write(buf, 0, n)
                    }
                    return out.toByteArray()
                }
            }
        }

        fun connect(url: String): HttpsURLConnection {
            val parsed = URL(url)
            if (parsed.protocol != "https" || parsed.userInfo != null) {
                throw Problem("资源地址无效")
            }
            val conn = parsed.openConnection() as HttpsURLConnection
            conn.connectTimeout = 15_000
            conn.readTimeout = 45_000
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            return conn
        }

        fun download(url: String): ByteArray {
            var current = url
            repeat(4) {
                val conn = connect(current)
                try {
                    val code = conn.responseCode
                    val location = conn.getHeaderField("Location")
                    if (code in 300..399 && location != null) {
                        current = URL(conn.url, location).toString()
                        return@repeat
                    }
                    if (code != 200) throw Problem("资源下载失败（HTTP $code）")
                    return readStream(conn.inputStream, MAX_DOWNLOAD_BYTES)
                } finally {
                    conn.disconnect()
                }
            }
            throw Problem("资源地址跳转过多")
        }

        internal fun parseLesson(
            row: JSONObject,
            accountOrgId: Long,
            canUpload: Boolean,
            sentIds: Set<String>
        ): Lesson {
            val file = row.optJSONObject("fileCommon") ?: JSONObject()
            val fileId = row.optString("fileId", "")
            val id = if (fileId.isEmpty() || fileId == "null") file.optString("_id", "") else fileId
            val title = row.optString("shortDesc", "未命名课堂").ifBlank { "未命名课堂" }
            val recordId = row.optString("_id", "")
            val teacherName = row.optString("teacherName", "")
            val longDesc = row.optString("longDesc", "")
            val direct = row.optString("imgUrl", "")
            val cover = file.optString("cover", "")
            val location = file.opt("locationPath")
            val date = file.optLong("createTime", row.optLong("createTime"))
            val live = row.optLong("liveclass")
            val orgId = row.optLong("orgId", file.optLong("orgId"))

            val reason = when {
                !canUpload -> "当前身份不可操作"
                orgId <= 0 || accountOrgId <= 0 -> "缺少机构信息"
                orgId != accountOrgId -> "所属机构不同"
                fileId.isEmpty() || fileId == "null" -> "缺少课堂编号"
                else -> ""
            }
            val editable = reason.isEmpty()
            val uploaded = file.optBoolean("uploadToOrg") ||
                file.optInt("uploadToOrg") == 1 ||
                sentIds.contains(id)
            val blocked = if (editable && (row.optInt("recordOption") and 1) != 0) {
                "替换课堂不可上传"
            } else {
                reason
            }

            return Lesson(
                id = id,
                recordId = recordId,
                title = title,
                teacherName = teacherName,
                longDesc = longDesc,
                directCoverUrl = direct,
                coverPath = cover,
                location = location,
                editable = editable,
                date = date,
                liveClassId = live,
                orgId = orgId,
                blockedReason = blocked,
                uploaded = uploaded
            )
        }
    }

    private fun post(path: String, body: JSONObject): JSONObject {
        val isLogin = path == "custom/usr/doLogin"
        val currentToken = token
        if (!isLogin && currentToken == null) throw Expired()

        val conn = connect(HOST + path)
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("access-token", if (isLogin) "previewToken" else currentToken)
            conn.setRequestProperty("platform", "ai")
            conn.setRequestProperty("device", "android")
            conn.setRequestProperty("version", VERSION)
            conn.setRequestProperty("plaso-requestid", UUID.randomUUID().toString().replace("-", ""))

            val bytes = body.toString().toByteArray(StandardCharsets.UTF_8)
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use { it.write(bytes) }

            val status = conn.responseCode
            if (!isLogin && status == 401) {
                clearSession()
                throw Expired()
            }
            if (status != 200) throw Problem("请求失败（HTTP $status）")

            val text = String(readStream(conn.inputStream, MAX_RESPONSE_BYTES), StandardCharsets.UTF_8)
            val result = JSONObject(text)
            val isWriting = path.endsWith("/uploadToOrg") ||
                path.endsWith("/updateRecord") ||
                path.endsWith("/updateFile")
            val defaultCode = if (!result.has("code") && result.has("obj") && !isWriting) 0 else -1
            val code = result.optInt("code", defaultCode)

            if (!isLogin && code == 2) {
                clearSession()
                throw Expired()
            }
            if (code != 0) {
                var msg = result.optString("msg", "")
                if (!SAFE_MSG_REGEX.matches(msg)) {
                    msg = if (isLogin) "登录失败，请检查账号、密码和验证要求" else "平台未确认操作"
                }
                throw Problem("$msg（$code）")
            }

            val objArray = result.optJSONArray("obj")
            if (objArray != null) {
                return JSONObject().put("list", objArray)
            }
            return result.optJSONObject("obj") ?: JSONObject()
        } finally {
            conn.disconnect()
        }
    }

    fun login(
        username: String,
        password: String,
        deviceId: String,
        credentialsVersion: Long
    ): SessionInfo {
        val os = "Android ${Build.VERSION.RELEASE ?: ""}".trim()
        val digest = passwordDigest(password)
        val user = post(
            "custom/usr/doLogin",
            JSONObject()
                .put("name", username)
                .put("rawName", username)
                .put("loginName", username)
                .put("role", 0)
                .put("passwd", digest)
                .put("deviceName", Build.MODEL ?: "Android")
                .put("deviceId", deviceId)
                .put("osInfo", os)
                .put("systemInfo", os)
                .put("clientVersion", VERSION)
                .put("version", VERSION)
        )
        val access = user.optString("access_token", user.optString("token", ""))
        if (access.isEmpty() || access == "null") {
            throw Problem("未收到登录凭证，请检查账号或验证要求")
        }
        if (user.optInt("mytype", 0) != 0) {
            throw Problem("请使用教师账号")
        }
        val school = user.optJSONObject("myOrg") ?: JSONObject()
        var orgId = user.optLong("org_id")
        if (orgId <= 0) {
            orgId = school.optLong("id", user.optLong("myOrgId", user.optLong("orgId")))
        }
        var orgName = school.optString("shortName", school.optString("name", ""))
        if (orgName.isEmpty()) orgName = "机构 $orgId"
        val teacherName = user.optString("name", username)
        val canUpload = user.optInt("userType", -1) != 302 &&
            (user.optInt("mytype", -1) == 0 || user.optInt("userType", -1) == 0)

        val info = SessionInfo(
            teacher = teacherName,
            org = orgName,
            orgId = orgId,
            canUpload = canUpload,
            credentialsVersion = credentialsVersion
        )
        locations.clear()
        sentIds.clear()
        token = access
        sessionInfo = info
        return info
    }

    fun list(fromMillis: Long, toMillis: Long): List<Lesson> {
        val info = sessionInfo ?: throw Expired()
        val rows = ArrayList<Lesson>()
        val seenIds = HashSet<String>()
        var index = 0
        while (true) {
            if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
            if (index >= 10_000) throw Problem("课堂太多，请缩小日期范围")
            val page = post(
                "liveclassgo/api/v1/history/listRecord",
                JSONObject()
                    .put("dateFrom", fromMillis)
                    .put("dateTo", toMillis)
                    .put("indexStart", index)
                    .put("pageSize", 50)
                    .put("groupId", JSONObject.NULL)
                    .put("xx", "")
            )
            val items = page.getJSONArray("list")
            for (i in 0 until items.length()) {
                val lesson = parseLesson(items.getJSONObject(i), info.orgId, info.canUpload, sentIds)
                if (lesson.id.isEmpty() || seenIds.add(lesson.id)) {
                    rows.add(lesson)
                }
            }
            if (items.length() < 50 || index + 50 >= page.optInt("total", Int.MAX_VALUE)) {
                break
            }
            index += 50
        }
        rows.sortByDescending { it.date }
        return rows
    }

    fun fetchGroupNames(rows: List<Lesson>): Map<Long, String> {
        val liveIds = rows.mapNotNull { it.liveClassId.takeIf { id -> id > 0 } }.distinct()
        val result = LinkedHashMap<Long, String>()
        var i = 0
        while (i < liveIds.size) {
            val chunk = liveIds.subList(i, minOf(i + 50, liveIds.size))
            val obj = post("gt/servlet/liveClass/liveInfo", JSONObject().put("ids", JSONArray(chunk)))
            val info = if (obj.has("list")) {
                obj.optJSONArray("list")
            } else {
                obj.names()?.let { obj.toJSONArray(it) }
            }
            if (info != null) {
                for (j in 0 until info.length()) {
                    val item = info.optJSONObject(j) ?: continue
                    val id = item.optLong("id")
                    if (id <= 0) continue
                    var groupsObj: Any? = item.opt("groups")
                    if (groupsObj is JSONObject) {
                        groupsObj = groupsObj.names()?.let { groupsObj.toJSONArray(it) }
                    }
                    if (groupsObj !is JSONArray) continue
                    val names = LinkedHashSet<String>()
                    for (k in 0 until groupsObj.length()) {
                        val group = groupsObj.optJSONObject(k)
                        val label = if (group == null) {
                            groupsObj.optString(k, "")
                        } else {
                            group.optString("groupName", group.optString("name", ""))
                        }
                        if (label.isNotEmpty()) names.add(label)
                    }
                    if (names.isNotEmpty()) {
                        result[id] = names.joinToString("、")
                    }
                }
            }
            i += 50
        }
        return result
    }

    fun upload(lesson: Lesson) {
        if (!lesson.ready()) {
            throw Problem(lesson.blockedReason.ifEmpty { "请刷新上传状态" })
        }
        post(
            "yxt/servlet/bigDir/uploadToOrg",
            JSONObject()
                .put("orgId", lesson.orgId)
                .put("fileId", lesson.id)
                .put("tag", JSONArray())
                .put("record", 1)
        )
        sentIds.add(lesson.id)
    }

    fun cover(lesson: Lesson): ByteArray? {
        if (lesson.directCoverUrl.startsWith("https://")) return download(lesson.directCoverUrl)
        if (lesson.coverPath.startsWith("https://")) return download(lesson.coverPath)
        if (lesson.location == null || lesson.location === JSONObject.NULL || lesson.coverPath.isEmpty()) {
            return null
        }
        val key = lesson.location.toString()
        var loc = locations[key]
        if (loc == null) {
            val result = post(
                "yxt/servlet/file/nc/getLocationPathInfo",
                JSONObject().put("ids", JSONArray().put(lesson.location))
            )
            loc = when {
                result.has("path") -> result
                result.optJSONObject(key) != null -> result.optJSONObject(key)
                else -> result.optJSONArray("list")?.optJSONObject(0)
            }
            if (loc == null || !loc.has("path")) return null
            locations[key] = loc
        }
        return download(AiwenCoverStore.address(loc, lesson.coverPath))
    }

    fun edit(lesson: Lesson, newTitle: String, newCoverJpeg: ByteArray?) {
        if (!lesson.editable) throw Problem("当前账号无编辑权限")
        val titleChanged = newTitle != lesson.title
        if (titleChanged && !lesson.canEditTitle) {
            throw Problem("缺少课堂编号，无法修改标题")
        }
        if (newCoverJpeg != null) {
            val ticket = post("yxt/servlet/sts/uploadToken", JSONObject().put("id", "temp"))
            val path = AiwenCoverStore.put(ticket.getJSONObject("stsToken"), newCoverJpeg)
            post(
                "yxt/servlet/bigDir/updateFile",
                JSONObject()
                    .put("fileId", lesson.id)
                    .put("location", path)
                    .put("uploadToken", ticket.getString("uploadToken"))
                    .put("type", 3)
            )
        }
        if (titleChanged) {
            try {
                post(
                    "yxt/servlet/record/updateRecord",
                    JSONObject()
                        .put("recordId", lesson.recordId)
                        .put("shortDesc", newTitle)
                        .put("longDesc", lesson.longDesc)
                )
            } catch (e: Exception) {
                if (newCoverJpeg != null) {
                    throw Problem("封面已保存，标题修改未确认，请刷新核对")
                }
                throw e
            }
        }
    }

    fun board(lesson: Lesson): JSONObject {
        if (lesson.id.isEmpty()) throw Problem("缺少课堂文件编号")
        val sign = post(
            "yxt/servlet/sign/getBsSign",
            JSONObject()
                .put("fileCommonId", lesson.id)
                .put("genBsType", 0)
        )
        val signature = sign.getString("signature")
        sign.remove("signature")
        sign.put("signature", signature)
        for (waitMs in intArrayOf(0, 2500, 4000, 6000, 8000, 10000, 12000)) {
            if (waitMs > 0) Thread.sleep(waitMs.toLong())
            val info = post("upime/bs/genBs", sign)
            if (info.optInt("status") == 2) {
                val raw = String(download(info.getString("url")), StandardCharsets.UTF_8)
                return JSONObject(raw).put("pathprefix", info.optString("pathprefix"))
            }
        }
        throw Problem("板书仍在生成，请稍后重试")
    }
}
