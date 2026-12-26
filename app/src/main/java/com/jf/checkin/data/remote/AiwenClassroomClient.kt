package com.jf.checkin.data.remote

import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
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
        val credentialsVersion: Long,
        val myFileDirId: String = "",
        val myMiniDirId: String = ""
    )

    data class CloudItem(
        val id: String,
        val name: String,
        val type: Int,
        val subType: Int,
        val size: Long,
        val duration: Long,
        val createTime: Long,
        val updateTime: Long,
        val locationPath: String,
        val location: String,
        val cover: String,
        val status: Int? = null
    ) {
        val isDir: Boolean
            get() = type == 0

        val isRecordedMini: Boolean
            get() = !isDir && (type == 3 || type == 4) && subType != 2

        val isVideoMini: Boolean
            get() = !isDir && (type == 2 || type == 10 || type == 20)

        val canExportMiniMp4: Boolean
            get() = isRecordedMini || isVideoMini

        val isDownloadable: Boolean
            get() = !isDir && location.isNotEmpty() && (location.startsWith("https://") || locationPath.isNotEmpty())

        val extension: String
            get() {
                val fromLoc = extractExt(location)
                if (fromLoc.isNotEmpty()) return fromLoc
                return extractExt(name)
            }

        val isPdf: Boolean
            get() = extension == "pdf"

        val downloadFileName: String
            get() {
                val base = name.ifBlank { "未命名文件" }
                val ext = extension
                if (ext.isEmpty()) return base
                return if (base.lowercase(Locale.ROOT).endsWith(".$ext")) base else "$base.$ext"
            }

        val typeLabel: String
            get() = when (type) {
                0 -> "文件夹"
                1 -> extension.uppercase(Locale.ROOT).ifEmpty { "文档" }
                2, 10, 20 -> "视频微课"
                3, 4 -> if (subType == 2) "微课书" else "微课"
                8 -> "音频"
                30 -> "板书"
                else -> "文件"
            }

        companion object {
            private fun extractExt(path: String): String {
                val clean = path.substringBefore('?').trim()
                val slash = clean.lastIndexOf('/')
                val file = if (slash >= 0) clean.substring(slash + 1) else clean
                val dot = file.lastIndexOf('.')
                if (dot <= 0 || dot >= file.length - 1) return ""
                val ext = file.substring(dot + 1).lowercase(Locale.ROOT)
                return if (ext.matches(Regex("[a-z0-9]{1,10}"))) ext else ""
            }
        }
    }

    data class ShareLinkResult(
        val url: String,
        val sfId: String
    )

    data class OssReadSts(
        val accessKeyId: String,
        val accessKeySecret: String,
        val securityToken: String,
        val bucket: String,
        val region: String,
        val pre: String,
        val expireEpochSec: Long
    ) {
        fun objectKey(relativePath: String): String {
            val cleanPre = pre.trim('/')
            val cleanRel = relativePath.trimStart('/')
            return when {
                cleanPre.isEmpty() -> cleanRel
                cleanRel.startsWith("$cleanPre/") -> cleanRel
                else -> "$cleanPre/$cleanRel"
            }
        }
    }

    data class MiniFileDetail(
        val id: String,
        val name: String,
        val type: Int,
        val subType: Int,
        val size: Long,
        val durationSec: Long,
        val locationPath: String,
        val location: String,
        val cover: String
    )

    @Volatile
    private var token: String? = null

    @Volatile
    private var activeDeviceType: String = "android"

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

        data class DeviceProfile(
            val id: String,
            val shortLabel: String,
            val fullLabel: String,
            val headerDevice: String,
            val deviceName: String,
            val osInfo: String,
            val userAgent: String
        )

        val DEVICE_PROFILES: List<DeviceProfile> = listOf(
            DeviceProfile(
                id = "android",
                shortLabel = "模拟安卓",
                fullLabel = "模拟安卓手机（Android 14 · 默认）",
                headerDevice = "android",
                deviceName = "23116PN5BC",
                osInfo = "Android 14",
                userAgent = "Aiwenyun/$VERSION (Linux; Android 14)"
            ),
            DeviceProfile(
                id = "ios",
                shortLabel = "模拟 iPhone",
                fullLabel = "模拟 iPhone（iOS 17.5）",
                headerDevice = "ios",
                deviceName = "iPhone 15 Pro",
                osInfo = "iOS 17.5",
                userAgent = "Aiwenyun/$VERSION (iPhone; iOS 17.5; Scale/3.00)"
            ),
            DeviceProfile(
                id = "ipad",
                shortLabel = "模拟 iPad",
                fullLabel = "模拟 iPad 平板（iPadOS 17.5）",
                headerDevice = "ipad",
                deviceName = "iPad Pro",
                osInfo = "iPadOS 17.5",
                userAgent = "Aiwenyun/$VERSION (iPad; iOS 17.5; Scale/2.00)"
            ),
            DeviceProfile(
                id = "pc",
                shortLabel = "模拟 PC",
                fullLabel = "模拟 Windows 桌面端（PC）",
                headerDevice = "pc",
                deviceName = "DESKTOP-AWY",
                osInfo = "Windows 11",
                userAgent = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
            )
        )

        fun profileFor(deviceType: String?): DeviceProfile {
            val norm = deviceType?.trim()?.lowercase().orEmpty()
            return DEVICE_PROFILES.find { it.id == norm } ?: DEVICE_PROFILES.first()
        }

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

        /**
         * 使用 OSS V1 Query 签名生成带临时 STS 凭证的只读 GET 下载地址。
         */
        fun buildOssSignedGetUrl(
            sts: OssReadSts,
            relativePath: String,
            expiresEpochSec: Long = System.currentTimeMillis() / 1000L + 600L
        ): String {
            val objectKey = sts.objectKey(relativePath)
            val resource = buildString {
                append('/').append(sts.bucket).append('/').append(objectKey)
                if (sts.securityToken.isNotEmpty()) {
                    append("?security-token=").append(sts.securityToken)
                }
            }
            val stringToSign = "GET\n\n\n$expiresEpochSec\n$resource"
            val mac = Mac.getInstance("HmacSHA1")
            mac.init(SecretKeySpec(sts.accessKeySecret.toByteArray(StandardCharsets.UTF_8), "HmacSHA1"))
            val signature = Base64.getEncoder().encodeToString(
                mac.doFinal(stringToSign.toByteArray(StandardCharsets.UTF_8))
            )

            fun encQuery(v: String): String = URLEncoder.encode(v, "UTF-8")
            val encodedPath = objectKey.split('/').joinToString("/") { seg ->
                URLEncoder.encode(seg, "UTF-8").replace("+", "%20")
            }
            val query = buildString {
                append("OSSAccessKeyId=").append(encQuery(sts.accessKeyId))
                append("&Expires=").append(expiresEpochSec)
                append("&Signature=").append(encQuery(signature))
                if (sts.securityToken.isNotEmpty()) {
                    append("&security-token=").append(encQuery(sts.securityToken))
                }
            }
            return "https://${sts.bucket}.${sts.region}.aliyuncs.com/$encodedPath?$query"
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
        val prof = profileFor(activeDeviceType)
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", prof.userAgent)
            conn.setRequestProperty("access-token", if (isLogin) "previewToken" else currentToken)
            conn.setRequestProperty("platform", "ai")
            conn.setRequestProperty("device", prof.headerDevice)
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
                path.endsWith("/updateFile") ||
                path.endsWith("/uploadMyFile") ||
                path.endsWith("/saveVideoFile") ||
                path.endsWith("/createUserDir")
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
            val objValue = result.opt("obj")
            return when (objValue) {
                is JSONObject -> objValue
                is String -> JSONObject().put("value", objValue)
                else -> JSONObject()
            }
        } finally {
            conn.disconnect()
        }
    }

    fun login(
        username: String,
        password: String,
        deviceId: String,
        credentialsVersion: Long,
        deviceType: String = "android"
    ): SessionInfo {
        val prof = profileFor(deviceType)
        activeDeviceType = prof.id
        val os = if (prof.id == "android") {
            "Android ${Build.VERSION.RELEASE ?: "14"}".trim()
        } else {
            prof.osInfo
        }
        val devName = if (prof.id == "android") {
            (Build.MODEL ?: "").ifBlank { prof.deviceName }
        } else {
            prof.deviceName
        }
        val digest = passwordDigest(password)
        val user = post(
            "custom/usr/doLogin",
            JSONObject()
                .put("name", username)
                .put("rawName", username)
                .put("loginName", username)
                .put("role", 0)
                .put("passwd", digest)
                .put("deviceName", devName)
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
        val myFileDirId = user.optString("myFile", "").takeUnless { it == "null" } ?: ""
        val myMiniDirId = user.optString("myMini", "").takeUnless { it == "null" } ?: ""

        val info = SessionInfo(
            teacher = teacherName,
            org = orgName,
            orgId = orgId,
            canUpload = canUpload,
            credentialsVersion = credentialsVersion,
            myFileDirId = myFileDirId,
            myMiniDirId = myMiniDirId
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

    private fun resolveLocationInfo(locationPathKey: String): JSONObject? {
        if (locationPathKey.isEmpty() || locationPathKey == "null") return null
        locations[locationPathKey]?.let { return it }
        val result = post(
            "yxt/servlet/file/nc/getLocationPathInfo",
            JSONObject().put("ids", JSONArray().put(locationPathKey))
        )
        val loc = when {
            result.has("path") -> result
            result.optJSONObject(locationPathKey) != null -> result.optJSONObject(locationPathKey)
            else -> result.optJSONArray("list")?.optJSONObject(0)
        }
        if (loc == null || !loc.has("path")) return null
        locations[locationPathKey] = loc
        return loc
    }

    fun listDir(dirId: String): List<CloudItem> {
        if (dirId.isEmpty()) throw Problem("缺少目录编号")
        val res = post("yxt/servlet/bigDir/getContent", JSONObject().put("id", dirId))
        val list = res.optJSONArray("list") ?: JSONArray()
        val items = ArrayList<CloudItem>(list.length())
        for (i in 0 until list.length()) {
            val row = list.optJSONObject(i) ?: continue
            val item = parseCloudItem(row)
            if (item.id.isNotEmpty()) items.add(item)
        }
        // 文件夹置顶，其余按更新时间/创建时间倒序
        items.sortWith(
            compareBy<CloudItem>({ if (it.isDir) 0 else 1 })
                .thenByDescending { maxOf(it.updateTime, it.createTime) }
                .thenBy { it.name }
        )
        return items
    }

    fun createUserDir(parentId: String, name: String): String {
        val trimmed = name.trim()
        if (parentId.isEmpty()) throw Problem("缺少父目录编号")
        if (trimmed.isEmpty()) throw Problem("文件夹名称不能为空")
        val res = post(
            "yxt/servlet/bigDir/createUserDir",
            JSONObject().put("name", trimmed).put("parentId", parentId)
        )
        return res.optString("value", res.optString("_id", ""))
    }

    fun resolveFileDownloadUrl(item: CloudItem): String {
        if (item.location.startsWith("https://")) return item.location
        if (item.location.isEmpty() || item.locationPath.isEmpty()) {
            throw Problem("该文件缺少下载地址")
        }
        val loc = resolveLocationInfo(item.locationPath)
            ?: throw Problem("未获取到文件存储位置信息")
        return AiwenCoverStore.address(loc, item.location)
    }

    fun downloadFileTo(
        url: String,
        targetFile: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ) {
        var current = url
        repeat(4) {
            val conn = connect(current)
            conn.readTimeout = 120_000
            try {
                val code = conn.responseCode
                val location = conn.getHeaderField("Location")
                if (code in 300..399 && location != null) {
                    current = URL(conn.url, location).toString()
                    return@repeat
                }
                if (code != 200) throw Problem("文件下载失败（HTTP $code）")
                val total = conn.contentLengthLong
                var success = false
                try {
                    BufferedInputStream(conn.inputStream).use { input ->
                        BufferedOutputStream(FileOutputStream(targetFile)).use { out ->
                            val buf = ByteArray(32 * 1024)
                            var downloaded = 0L
                            while (true) {
                                if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                                val n = input.read(buf)
                                if (n == -1) break
                                out.write(buf, 0, n)
                                downloaded += n
                                onProgress(downloaded, total)
                            }
                        }
                    }
                    success = true
                } finally {
                    if (!success) targetFile.delete()
                }
                return
            } finally {
                conn.disconnect()
            }
        }
        throw Problem("文件下载地址跳转过多")
    }

    fun uploadCloudFile(
        dirId: String,
        fileName: String,
        fileSize: Long,
        mimeType: String,
        openStream: () -> InputStream,
        onProgress: (uploadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ) {
        if (dirId.isEmpty()) throw Problem("缺少目标云盘目录")
        val ticket = post("yxt/servlet/sts/uploadToken", JSONObject().put("id", "temp"))
        val ossPath = AiwenOssUploader.uploadStream(
            sts = ticket.getJSONObject("stsToken"),
            openStream = openStream,
            fileSize = fileSize,
            fileName = fileName,
            contentType = mimeType,
            acl = "public-read",
            onProgress = onProgress
        )
        post(
            "yxt/servlet/bigDir/uploadMyFile",
            JSONObject()
                .put("dirId", dirId)
                .put("fileName", fileName)
                .put("location", ossPath)
                .put("size", fileSize)
                .put("uploadToken", ticket.getString("uploadToken"))
                .put("type", 1)
        )
    }

    fun uploadMiniVideo(
        dirId: String,
        normalizedMp4Name: String,
        fileSize: Long,
        originalFileName: String,
        openStream: () -> InputStream,
        onProgress: (uploadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> }
    ) {
        if (dirId.isEmpty()) throw Problem("缺少目标微课目录")
        val ticket = post("yxt/servlet/sts/getVideoUploadToken", JSONObject().put("id", "temp"))
        val ossPath = AiwenOssUploader.uploadStream(
            sts = ticket.getJSONObject("stsToken"),
            openStream = openStream,
            fileSize = fileSize,
            fileName = originalFileName.ifBlank { normalizedMp4Name },
            contentType = "video/mp4",
            acl = "private",
            fallbackExt = ".mp4",
            onProgress = onProgress
        )
        post(
            "yxt/servlet/bigDir/saveVideoFile",
            JSONObject()
                .put("dirId", dirId)
                .put("name", normalizedMp4Name)
                .put("size", fileSize)
                .put("location", ossPath)
                .put("videoProvide", "ossvideo")
        )
    }

    fun createShareLink(
        item: CloudItem,
        title: String,
        expireDay: Int
    ): ShareLinkResult {
        val currentToken = token ?: throw Expired()
        if (item.id.isEmpty()) throw Problem("缺少微课文件编号")
        fun enc(v: String): String = URLEncoder.encode(v, "UTF-8")
        val query = buildString {
            append("token=").append(enc(currentToken))
            append("&expireDay=").append(expireDay)
            append("&title=").append(enc(title.ifBlank { item.name }))
            append("&type=").append(item.type)
            append("&subType=").append(item.subType)
            append("&fileId=").append(enc(item.id))
        }
        val conn = connect("${HOST}sc/newShare?$query")
        val prof = profileFor(activeDeviceType)
        try {
            conn.requestMethod = "GET"
            conn.setRequestProperty("Accept", "application/json")
            conn.setRequestProperty("User-Agent", prof.userAgent)
            conn.setRequestProperty("access-token", currentToken)
            conn.setRequestProperty("platform", "ai")
            conn.setRequestProperty("device", prof.headerDevice)
            conn.setRequestProperty("version", VERSION)
            val status = conn.responseCode
            if (status == 401) {
                clearSession()
                throw Expired()
            }
            if (status != 200) throw Problem("生成分享链接失败（HTTP $status）")
            val text = String(readStream(conn.inputStream, MAX_RESPONSE_BYTES), StandardCharsets.UTF_8)
            val result = JSONObject(text)
            val code = result.optInt("code", -1)
            if (code == 2) {
                clearSession()
                throw Expired()
            }
            if (code != 0) {
                var msg = result.optString("msg", "")
                if (!SAFE_MSG_REGEX.matches(msg)) msg = "生成分享链接失败"
                throw Problem("$msg（$code）")
            }
            val obj = result.optJSONObject("obj") ?: throw Problem("未返回分享链接")
            val url = obj.optString("url", "")
            if (url.isEmpty()) throw Problem("分享链接为空")
            return ShareLinkResult(url = url, sfId = obj.optString("sfId", ""))
        } finally {
            conn.disconnect()
        }
    }

    fun getFileInfo(fileId: String): MiniFileDetail {
        if (fileId.isEmpty()) throw Problem("缺少微课文件编号")
        val obj = post("yxt/servlet/file/getfileinfo", JSONObject().put("fileId", fileId))
        val id = obj.optString("_id", fileId).takeUnless { it == "null" } ?: fileId
        val name = obj.optString("name", "未命名微课").ifBlank { "未命名微课" }
        val locationPath = obj.optString("locationPath", "").takeUnless { it == "null" } ?: ""
        val location = obj.optString("location", "").takeUnless { it == "null" } ?: ""
        val cover = obj.optString("cover", "").takeUnless { it == "null" } ?: ""
        return MiniFileDetail(
            id = id,
            name = name,
            type = obj.optInt("type", 3),
            subType = obj.optInt("subType", 0),
            size = obj.optLong("size", 0L),
            durationSec = obj.optLong("duration", 0L),
            locationPath = locationPath,
            location = location,
            cover = cover
        )
    }

    fun getOssReadSts(locationPathId: String): OssReadSts {
        if (locationPathId.isEmpty()) throw Problem("缺少微课存储位置标识")
        val obj = try {
            post("yxt/servlet/stsHelper/stsInfo", JSONObject().put("id", locationPathId))
        } catch (e: Expired) {
            throw e
        } catch (_: Exception) {
            post("yxt/servlet/stsHelper/preview/stsInfo", JSONObject().put("id", locationPathId))
        }
        val ak = obj.optString("id", obj.optString("accessKeyId", ""))
        val sk = obj.optString("secret", obj.optString("accessKeySecret", ""))
        val st = obj.optString("token", obj.optString("securityToken", ""))
        val bucket = obj.optString("bucket", "")
        val region = obj.optString("region", "")
        val pre = obj.optString("pre", "").takeUnless { it == "null" } ?: ""
        val expire = obj.optLong("expire", System.currentTimeMillis() / 1000L + 600L)
        if (ak.isEmpty() || sk.isEmpty() || bucket.isEmpty() || region.isEmpty()) {
            throw Problem("未获取到微课资源读取凭证")
        }
        return OssReadSts(
            accessKeyId = ak,
            accessKeySecret = sk,
            securityToken = st,
            bucket = bucket,
            region = region,
            pre = pre,
            expireEpochSec = expire
        )
    }

    /**
     * 解析用户上传的「视频微课」可下载 MP4 直链：
     * 优先从 `getPlayInfoV2` 选取原画/超清/高清/标清中的 MP4 地址，
     * 其次尝试通过 STS 签名直连 OSS 原始 MP4 对象。
     */
    fun getUploadedVideoDownloadUrl(item: CloudItem, detail: MiniFileDetail? = null): String {
        val loc = detail?.location?.ifBlank { item.location } ?: item.location
        val locPath = detail?.locationPath?.ifBlank { item.locationPath } ?: item.locationPath
        if (loc.startsWith("https://")) return loc

        if (loc.isNotEmpty()) {
            val mp4FromPlayInfo = runCatching {
                val res = post(
                    "yxt/servlet/ali/nct/getPlayInfoV2",
                    JSONObject().put("id", loc).put("fileId", item.id)
                )
                pickDirectMp4FromPlayInfo(res)
            }.getOrNull()
            if (!mp4FromPlayInfo.isNullOrBlank()) {
                return mp4FromPlayInfo
            }
        }

        if (loc.isNotEmpty() && locPath.isNotEmpty()) {
            val lower = loc.substringBefore('?').lowercase(Locale.ROOT)
            if (lower.endsWith(".mp4") || lower.endsWith(".mov") || lower.endsWith(".m4v")) {
                val sts = runCatching { getOssReadSts(locPath) }.getOrNull()
                if (sts != null) {
                    return buildOssSignedGetUrl(sts, loc)
                }
                return resolveFileDownloadUrl(item.copy(location = loc, locationPath = locPath))
            }
        }

        throw Problem("该视频微课仅提供加密流媒体，暂不支持直接下载 MP4")
    }

    private fun pickDirectMp4FromPlayInfo(obj: JSONObject): String? {
        val candidates = ArrayList<String>()
        val list = obj.optJSONArray("playUrlsInfo")
        if (list != null) {
            val keys = arrayOf("od", "hd", "sd", "ld")
            for (k in keys) {
                for (i in 0 until list.length()) {
                    val line = list.optJSONObject(i) ?: continue
                    val entry = line.optJSONObject(k) ?: continue
                    val url = normalizeHttpsUrl(entry.optString("url", ""))
                    if (url.isNotEmpty()) candidates.add(url)
                }
            }
        }
        for (k in arrayOf("ODPlayUrl", "HDPlayUrl", "SDPlayUrl", "LDPlayUrl", "odPlayUrl")) {
            val url = normalizeHttpsUrl(obj.optString(k, ""))
            if (url.isNotEmpty()) candidates.add(url)
        }
        return candidates.firstOrNull { url ->
            val path = url.substringBefore('?').lowercase(Locale.ROOT)
            path.endsWith(".mp4") || path.endsWith(".m4v") || path.endsWith(".mov")
        }
    }

    private fun normalizeHttpsUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "null") return ""
        return when {
            trimmed.startsWith("https://") -> trimmed
            trimmed.startsWith("http://") -> "https://" + trimmed.removePrefix("http://")
            trimmed.startsWith("//") -> "https:$trimmed"
            else -> ""
        }
    }

    private fun parseCloudItem(row: JSONObject): CloudItem {
        val fc = row.optJSONObject("fileCommon")
        val id = row.optString("_id", fc?.optString("_id", "") ?: "").takeUnless { it == "null" } ?: ""
        val name = row.optString("name", fc?.optString("name", "未命名") ?: "未命名").ifBlank { "未命名" }
        val type = if (row.has("type")) row.optInt("type", 1) else fc?.optInt("type", 1) ?: 1
        val subType = if (row.has("subType")) row.optInt("subType", 0) else fc?.optInt("subType", 0) ?: 0
        val size = if (row.has("size")) row.optLong("size", 0L) else fc?.optLong("size", 0L) ?: 0L
        val duration = if (row.has("duration")) row.optLong("duration", 0L) else fc?.optLong("duration", 0L) ?: 0L
        val createTime = if (row.has("createTime")) row.optLong("createTime", 0L) else fc?.optLong("createTime", 0L) ?: 0L
        val updateTime = if (row.has("updateTime")) row.optLong("updateTime", 0L) else fc?.optLong("updateTime", 0L) ?: 0L
        val locationPath = row.optString("locationPath", fc?.optString("locationPath", "") ?: "").takeUnless { it == "null" } ?: ""
        val location = row.optString("location", fc?.optString("location", "") ?: "").takeUnless { it == "null" } ?: ""
        val cover = row.optString("cover", fc?.optString("cover", "") ?: "").takeUnless { it == "null" } ?: ""
        val status = when {
            row.has("status") && !row.isNull("status") -> row.optInt("status")
            fc != null && fc.has("status") && !fc.isNull("status") -> fc.optInt("status")
            else -> null
        }
        return CloudItem(
            id = id,
            name = name,
            type = type,
            subType = subType,
            size = size,
            duration = duration,
            createTime = createTime,
            updateTime = updateTime,
            locationPath = locationPath,
            location = location,
            cover = cover,
            status = status
        )
    }
}
