package com.jf.checkin.data.remote

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.TreeMap
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * 阿里云 OSS V4 流式上传器：
 * - 16 MB 及以下文件使用流式单次 PUT（`setFixedLengthStreamingMode(Long)`），零大内存占用；
 * - 超过 16 MB 的文件（如长微课视频、大课件 PDF）自动切换 OSS V4 Multipart Upload（4 MB 分片 + 单片重试 + 失败自动 Abort）。
 */
object AiwenOssUploader {

    private const val MULTIPART_THRESHOLD_BYTES = 16L * 1024L * 1024L
    private const val PART_SIZE_BYTES = 4 * 1024 * 1024
    private const val STREAM_BUFFER_BYTES = 32 * 1024
    private const val MAX_PART_RETRIES = 2

    private val OSS_TIMESTAMP_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT).withZone(ZoneOffset.UTC)

    private val UPLOAD_ID_REGEX = Regex("<UploadId>([^<]+)</UploadId>")

    internal fun extractExtension(fileName: String, fallbackExt: String): String {
        val clean = fileName.trim()
        val dot = clean.lastIndexOf('.')
        if (dot > 0 && dot < clean.length - 1) {
            val ext = clean.substring(dot + 1).lowercase(Locale.ROOT)
            if (ext.matches(Regex("[a-z0-9]{1,10}"))) {
                return ".$ext"
            }
        }
        return fallbackExt
    }

    internal fun encodeQueryValue(value: String): String {
        val sb = StringBuilder(value.length)
        for (ch in value) {
            val safe = (ch in 'A'..'Z') || (ch in 'a'..'z') || (ch in '0'..'9') ||
                ch == '-' || ch == '_' || ch == '.' || ch == '~'
            if (safe) {
                sb.append(ch)
            } else {
                for (b in ch.toString().toByteArray(StandardCharsets.UTF_8)) {
                    sb.append(String.format(Locale.ROOT, "%%%02X", b.toInt() and 0xFF))
                }
            }
        }
        return sb.toString()
    }

    private fun hmacSha256(key: ByteArray, text: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(text.toByteArray(StandardCharsets.UTF_8))
    }

    internal fun buildOssV4Authorization(
        method: String,
        bucket: String,
        region: String,
        encodedKey: String,
        canonicalQuery: String,
        accessKeyId: String,
        accessKeySecret: String,
        headers: TreeMap<String, String>,
        timestamp: String,
    ): String {
        val day = timestamp.substring(0, 8)
        val scope = "$day/$region/oss/aliyun_v4_request"
        val canonical = StringBuilder()
            .append(method).append('\n')
            .append('/').append(bucket).append('/').append(encodedKey).append('\n')
            .append(canonicalQuery).append('\n')
        for ((name, value) in headers) {
            canonical.append(name).append(':').append(value).append('\n')
        }
        canonical.append("\n\nUNSIGNED-PAYLOAD")
        val canonicalHash = AiwenCoverStore.toHex(
            MessageDigest.getInstance("SHA-256")
                .digest(canonical.toString().toByteArray(StandardCharsets.UTF_8))
        )
        val stringToSign = "OSS4-HMAC-SHA256\n$timestamp\n$scope\n$canonicalHash"
        var signer = ("aliyun_v4$accessKeySecret").toByteArray(StandardCharsets.UTF_8)
        for (part in scope.split("/")) {
            signer = hmacSha256(signer, part)
        }
        val signature = AiwenCoverStore.toHex(hmacSha256(signer, stringToSign))
        return "OSS4-HMAC-SHA256 Credential=$accessKeyId/$scope,Signature=$signature"
    }

    internal fun parseUploadId(xml: String): String {
        return UPLOAD_ID_REGEX.find(xml)?.groupValues?.getOrNull(1)?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: throw AiwenClassroomClient.Problem("分片上传初始化响应异常")
    }

    internal fun buildCompleteMultipartXml(parts: List<Pair<Int, String>>): String {
        val sb = StringBuilder("<CompleteMultipartUpload>")
        for ((partNumber, rawEtag) in parts) {
            val clean = rawEtag.trim().removeSurrounding("\"")
            sb.append("<Part><PartNumber>").append(partNumber)
                .append("</PartNumber><ETag>\"").append(clean)
                .append("\"</ETag></Part>")
        }
        sb.append("</CompleteMultipartUpload>")
        return sb.toString()
    }

    /**
     * 将本地文件流上传到阿里云 OSS，返回相对对象路径（用于后续回写登记接口）。
     */
    fun uploadStream(
        sts: JSONObject,
        openStream: () -> InputStream,
        fileSize: Long,
        fileName: String,
        contentType: String,
        acl: String,
        fallbackExt: String = "",
        onProgress: (uploadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): String {
        if (sts.optString("provider") != "OSS") {
            throw AiwenClassroomClient.Problem("当前机构的存储服务暂不支持上传")
        }
        if (fileSize <= 0L) {
            throw AiwenClassroomClient.Problem("所选文件为空或无法读取大小")
        }
        val bucket = sts.getString("bucket")
        val region = sts.getString("region").replaceFirst(Regex("^oss-"), "")
        val host = AiwenCoverStore.host(sts, bucket)
        val ext = extractExtension(fileName, fallbackExt)
        val path = sts.getString("uploadPath").replaceFirst(Regex("/+$"), "") + "/" + UUID.randomUUID() + ext
        val encodedKey = AiwenCoverStore.encodePath(path.replaceFirst(Regex("^/+"), ""))
        val ak = sts.getString("accessKeyId")
        val sk = sts.getString("accessKeySecret")
        val securityToken = sts.getString("stsToken")
        val safeContentType = contentType.ifBlank { "application/octet-stream" }

        if (fileSize <= MULTIPART_THRESHOLD_BYTES) {
            putSingleStream(
                host = host,
                bucket = bucket,
                region = region,
                encodedKey = encodedKey,
                accessKeyId = ak,
                accessKeySecret = sk,
                securityToken = securityToken,
                contentType = safeContentType,
                acl = acl,
                fileSize = fileSize,
                openStream = openStream,
                onProgress = onProgress,
            )
        } else {
            multipartUpload(
                host = host,
                bucket = bucket,
                region = region,
                encodedKey = encodedKey,
                accessKeyId = ak,
                accessKeySecret = sk,
                securityToken = securityToken,
                contentType = safeContentType,
                acl = acl,
                fileSize = fileSize,
                openStream = openStream,
                onProgress = onProgress,
            )
        }
        return path
    }

    private fun putSingleStream(
        host: String,
        bucket: String,
        region: String,
        encodedKey: String,
        accessKeyId: String,
        accessKeySecret: String,
        securityToken: String,
        contentType: String,
        acl: String,
        fileSize: Long,
        openStream: () -> InputStream,
        onProgress: (Long, Long) -> Unit,
    ) {
        val timestamp = OSS_TIMESTAMP_FORMAT.format(Instant.now())
        val headers = TreeMap<String, String>().apply {
            put("content-type", contentType)
            put("x-oss-content-sha256", "UNSIGNED-PAYLOAD")
            put("x-oss-date", timestamp)
            put("x-oss-object-acl", acl)
            put("x-oss-security-token", securityToken)
        }
        val auth = buildOssV4Authorization(
            method = "PUT",
            bucket = bucket,
            region = region,
            encodedKey = encodedKey,
            canonicalQuery = "",
            accessKeyId = accessKeyId,
            accessKeySecret = accessKeySecret,
            headers = headers,
            timestamp = timestamp,
        )
        val conn = AiwenClassroomClient.connect("https://$host/$encodedKey")
        conn.readTimeout = 120_000
        try {
            conn.requestMethod = "PUT"
            conn.doOutput = true
            conn.setFixedLengthStreamingMode(fileSize)
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.setRequestProperty("Authorization", auth)

            openStream().use { input ->
                conn.outputStream.use { out ->
                    val buf = ByteArray(STREAM_BUFFER_BYTES)
                    var sent = 0L
                    while (true) {
                        if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                        val n = input.read(buf)
                        if (n == -1) break
                        out.write(buf, 0, n)
                        sent += n
                        onProgress(sent.coerceAtMost(fileSize), fileSize)
                    }
                    if (sent != fileSize) {
                        throw IOException("读取文件字节数与预期不符")
                    }
                }
            }
            val code = conn.responseCode
            if (code != 200) {
                throw AiwenClassroomClient.Problem("文件上传未成功（HTTP $code）")
            }
            onProgress(fileSize, fileSize)
        } finally {
            conn.disconnect()
        }
    }

    private fun multipartUpload(
        host: String,
        bucket: String,
        region: String,
        encodedKey: String,
        accessKeyId: String,
        accessKeySecret: String,
        securityToken: String,
        contentType: String,
        acl: String,
        fileSize: Long,
        openStream: () -> InputStream,
        onProgress: (Long, Long) -> Unit,
    ) {
        val uploadId = initiateMultipart(
            host = host,
            bucket = bucket,
            region = region,
            encodedKey = encodedKey,
            accessKeyId = accessKeyId,
            accessKeySecret = accessKeySecret,
            securityToken = securityToken,
            contentType = contentType,
            acl = acl,
        )
        val completedParts = ArrayList<Pair<Int, String>>()
        try {
            openStream().use { input ->
                var partNumber = 1
                var uploadedTotal = 0L
                val partBuf = ByteArray(PART_SIZE_BYTES)
                while (true) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                    val chunkSize = readFully(input, partBuf)
                    if (chunkSize == 0) break

                    val etag = uploadPartWithRetry(
                        host = host,
                        bucket = bucket,
                        region = region,
                        encodedKey = encodedKey,
                        accessKeyId = accessKeyId,
                        accessKeySecret = accessKeySecret,
                        securityToken = securityToken,
                        uploadId = uploadId,
                        partNumber = partNumber,
                        data = partBuf,
                        length = chunkSize,
                        baseUploaded = uploadedTotal,
                        totalSize = fileSize,
                        onProgress = onProgress,
                    )
                    completedParts.add(partNumber to etag)
                    uploadedTotal += chunkSize
                    onProgress(uploadedTotal.coerceAtMost(fileSize), fileSize)
                    partNumber++
                }
            }
            if (completedParts.isEmpty()) {
                throw AiwenClassroomClient.Problem("未能读取到待上传数据")
            }
            completeMultipart(
                host = host,
                bucket = bucket,
                region = region,
                encodedKey = encodedKey,
                accessKeyId = accessKeyId,
                accessKeySecret = accessKeySecret,
                securityToken = securityToken,
                uploadId = uploadId,
                parts = completedParts,
            )
            onProgress(fileSize, fileSize)
        } catch (t: Throwable) {
            runCatching {
                abortMultipart(
                    host = host,
                    bucket = bucket,
                    region = region,
                    encodedKey = encodedKey,
                    accessKeyId = accessKeyId,
                    accessKeySecret = accessKeySecret,
                    securityToken = securityToken,
                    uploadId = uploadId,
                )
            }
            throw t
        }
    }

    private fun readFully(input: InputStream, target: ByteArray): Int {
        var offset = 0
        while (offset < target.size) {
            val n = input.read(target, offset, target.size - offset)
            if (n == -1) break
            offset += n
        }
        return offset
    }

    private fun initiateMultipart(
        host: String,
        bucket: String,
        region: String,
        encodedKey: String,
        accessKeyId: String,
        accessKeySecret: String,
        securityToken: String,
        contentType: String,
        acl: String,
    ): String {
        val timestamp = OSS_TIMESTAMP_FORMAT.format(Instant.now())
        val headers = TreeMap<String, String>().apply {
            put("content-type", contentType)
            put("x-oss-content-sha256", "UNSIGNED-PAYLOAD")
            put("x-oss-date", timestamp)
            put("x-oss-object-acl", acl)
            put("x-oss-security-token", securityToken)
        }
        val auth = buildOssV4Authorization(
            method = "POST",
            bucket = bucket,
            region = region,
            encodedKey = encodedKey,
            canonicalQuery = "uploads",
            accessKeyId = accessKeyId,
            accessKeySecret = accessKeySecret,
            headers = headers,
            timestamp = timestamp,
        )
        val conn = AiwenClassroomClient.connect("https://$host/$encodedKey?uploads")
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setFixedLengthStreamingMode(0)
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.setRequestProperty("Authorization", auth)
            conn.outputStream.use {}
            val code = conn.responseCode
            if (code != 200) {
                throw AiwenClassroomClient.Problem("初始化分片上传失败（HTTP $code）")
            }
            val xml = conn.inputStream.use { readSmallUtf8(it) }
            return parseUploadId(xml)
        } finally {
            conn.disconnect()
        }
    }

    private fun uploadPartWithRetry(
        host: String,
        bucket: String,
        region: String,
        encodedKey: String,
        accessKeyId: String,
        accessKeySecret: String,
        securityToken: String,
        uploadId: String,
        partNumber: Int,
        data: ByteArray,
        length: Int,
        baseUploaded: Long,
        totalSize: Long,
        onProgress: (Long, Long) -> Unit,
    ): String {
        var lastError: Throwable? = null
        repeat(MAX_PART_RETRIES + 1) { attempt ->
            try {
                return uploadPartOnce(
                    host = host,
                    bucket = bucket,
                    region = region,
                    encodedKey = encodedKey,
                    accessKeyId = accessKeyId,
                    accessKeySecret = accessKeySecret,
                    securityToken = securityToken,
                    uploadId = uploadId,
                    partNumber = partNumber,
                    data = data,
                    length = length,
                    baseUploaded = baseUploaded,
                    totalSize = totalSize,
                    onProgress = onProgress,
                )
            } catch (e: InterruptedIOException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
                if (attempt < MAX_PART_RETRIES) {
                    Thread.sleep(500L * (attempt + 1))
                }
            }
        }
        throw lastError ?: IOException("分片上传失败")
    }

    private fun uploadPartOnce(
        host: String,
        bucket: String,
        region: String,
        encodedKey: String,
        accessKeyId: String,
        accessKeySecret: String,
        securityToken: String,
        uploadId: String,
        partNumber: Int,
        data: ByteArray,
        length: Int,
        baseUploaded: Long,
        totalSize: Long,
        onProgress: (Long, Long) -> Unit,
    ): String {
        val timestamp = OSS_TIMESTAMP_FORMAT.format(Instant.now())
        val query = "partNumber=$partNumber&uploadId=${encodeQueryValue(uploadId)}"
        val headers = TreeMap<String, String>().apply {
            put("x-oss-content-sha256", "UNSIGNED-PAYLOAD")
            put("x-oss-date", timestamp)
            put("x-oss-security-token", securityToken)
        }
        val auth = buildOssV4Authorization(
            method = "PUT",
            bucket = bucket,
            region = region,
            encodedKey = encodedKey,
            canonicalQuery = query,
            accessKeyId = accessKeyId,
            accessKeySecret = accessKeySecret,
            headers = headers,
            timestamp = timestamp,
        )
        val conn = AiwenClassroomClient.connect("https://$host/$encodedKey?$query")
        conn.readTimeout = 120_000
        try {
            conn.requestMethod = "PUT"
            conn.doOutput = true
            conn.setFixedLengthStreamingMode(length)
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.setRequestProperty("Authorization", auth)

            conn.outputStream.use { out ->
                var offset = 0
                while (offset < length) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                    val step = minOf(STREAM_BUFFER_BYTES, length - offset)
                    out.write(data, offset, step)
                    offset += step
                    onProgress((baseUploaded + offset).coerceAtMost(totalSize), totalSize)
                }
            }
            val code = conn.responseCode
            if (code != 200) {
                throw AiwenClassroomClient.Problem("分片 $partNumber 上传失败（HTTP $code）")
            }
            return conn.getHeaderField("ETag")
                ?: throw AiwenClassroomClient.Problem("分片 $partNumber 未返回校验标签")
        } finally {
            conn.disconnect()
        }
    }

    private fun completeMultipart(
        host: String,
        bucket: String,
        region: String,
        encodedKey: String,
        accessKeyId: String,
        accessKeySecret: String,
        securityToken: String,
        uploadId: String,
        parts: List<Pair<Int, String>>,
    ) {
        val timestamp = OSS_TIMESTAMP_FORMAT.format(Instant.now())
        val query = "uploadId=${encodeQueryValue(uploadId)}"
        val bodyBytes = buildCompleteMultipartXml(parts).toByteArray(StandardCharsets.UTF_8)
        val headers = TreeMap<String, String>().apply {
            put("content-type", "application/xml")
            put("x-oss-content-sha256", "UNSIGNED-PAYLOAD")
            put("x-oss-date", timestamp)
            put("x-oss-security-token", securityToken)
        }
        val auth = buildOssV4Authorization(
            method = "POST",
            bucket = bucket,
            region = region,
            encodedKey = encodedKey,
            canonicalQuery = query,
            accessKeyId = accessKeyId,
            accessKeySecret = accessKeySecret,
            headers = headers,
            timestamp = timestamp,
        )
        val conn = AiwenClassroomClient.connect("https://$host/$encodedKey?$query")
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setFixedLengthStreamingMode(bodyBytes.size)
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.setRequestProperty("Authorization", auth)
            conn.outputStream.use { it.write(bodyBytes) }
            val code = conn.responseCode
            if (code != 200) {
                throw AiwenClassroomClient.Problem("合并上传分片失败（HTTP $code）")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun abortMultipart(
        host: String,
        bucket: String,
        region: String,
        encodedKey: String,
        accessKeyId: String,
        accessKeySecret: String,
        securityToken: String,
        uploadId: String,
    ) {
        val timestamp = OSS_TIMESTAMP_FORMAT.format(Instant.now())
        val query = "uploadId=${encodeQueryValue(uploadId)}"
        val headers = TreeMap<String, String>().apply {
            put("x-oss-content-sha256", "UNSIGNED-PAYLOAD")
            put("x-oss-date", timestamp)
            put("x-oss-security-token", securityToken)
        }
        val auth = buildOssV4Authorization(
            method = "DELETE",
            bucket = bucket,
            region = region,
            encodedKey = encodedKey,
            canonicalQuery = query,
            accessKeyId = accessKeyId,
            accessKeySecret = accessKeySecret,
            headers = headers,
            timestamp = timestamp,
        )
        val conn = AiwenClassroomClient.connect("https://$host/$encodedKey?$query")
        try {
            conn.requestMethod = "DELETE"
            headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }
            conn.setRequestProperty("Authorization", auth)
            conn.responseCode
        } finally {
            conn.disconnect()
        }
    }

    private fun readSmallUtf8(input: InputStream): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (true) {
            val n = input.read(buf)
            if (n == -1) break
            out.write(buf, 0, n)
            if (out.size() > 256 * 1024) break
        }
        return String(out.toByteArray(), StandardCharsets.UTF_8)
    }
}
