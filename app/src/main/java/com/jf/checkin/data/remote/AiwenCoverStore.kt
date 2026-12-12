package com.jf.checkin.data.remote

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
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
 * 爱问云课堂封面处理与阿里云 OSS V4 上传工具。
 *
 * 兼容 Android 8.0+ (minSdk 26)：API 28+ 使用 ImageDecoder，API 26–27 回退使用 BitmapFactory 采样解码。
 */
object AiwenCoverStore {

    private const val COVER_WIDTH = 1200
    private const val COVER_HEIGHT = 900
    private const val MAX_DECODE_EDGE = 2400

    private val OSS_TIMESTAMP_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT).withZone(ZoneOffset.UTC)

    fun decode(data: ByteArray?, targetWidth: Int): Bitmap? {
        if (data == null || data.isEmpty()) return null
        val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, opt)
        if (opt.outWidth <= 0 || opt.outHeight <= 0) return null
        opt.inJustDecodeBounds = false
        opt.inSampleSize = 1
        while (maxOf(opt.outWidth, opt.outHeight) / opt.inSampleSize > targetWidth * 2) {
            opt.inSampleSize *= 2
        }
        return BitmapFactory.decodeByteArray(data, 0, data.size, opt)
    }

    /**
     * 将用户从相册选择的图片居中缩放绘制到 1200 × 900 白底画布并压缩为 JPEG。
     */
    fun prepare(resolver: ContentResolver, uri: Uri): ByteArray {
        val src = decodeSourceBitmap(resolver, uri)
            ?: throw IOException("无法解码所选图片")
        val output = Bitmap.createBitmap(COVER_WIDTH, COVER_HEIGHT, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(output)
            canvas.drawColor(Color.WHITE)
            val scale = minOf(
                COVER_WIDTH.toFloat() / src.width,
                COVER_HEIGHT.toFloat() / src.height
            )
            val halfW = src.width * scale / 2f
            val halfH = src.height * scale / 2f
            val cx = COVER_WIDTH / 2f
            val cy = COVER_HEIGHT / 2f
            canvas.drawBitmap(
                src,
                null,
                RectF(cx - halfW, cy - halfH, cx + halfW, cy + halfH),
                Paint(Paint.FILTER_BITMAP_FLAG)
            )
            val bytes = ByteArrayOutputStream()
            if (!output.compress(Bitmap.CompressFormat.JPEG, 94, bytes)) {
                throw IOException("封面压缩失败")
            }
            return bytes.toByteArray()
        } finally {
            src.recycle()
            output.recycle()
        }
    }

    private fun decodeSourceBitmap(resolver: ContentResolver, uri: Uri): Bitmap? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val scale = minOf(1.0, MAX_DECODE_EDGE.toDouble() / maxOf(w, h))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetSize(
                    maxOf(1, (w * scale).toInt()),
                    maxOf(1, (h * scale).toInt())
                )
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sampleSize = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > MAX_DECODE_EDGE) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        }
    }

    internal fun host(loc: JSONObject, bucket: String): String {
        var domain = loc.optString("accelerateDomain", "")
            .replaceFirst(Regex("^https?://"), "")
            .replaceFirst(Regex("/+$"), "")
        if (domain.isEmpty() || domain == "null") {
            val region = loc.getString("region")
            val suffix = loc.optString("domain", "aliyuncs.com")
            val ossPrefix = if (region.startsWith("oss-") || suffix != "aliyuncs.com") "" else "oss-"
            domain = "$bucket.$ossPrefix$region.$suffix"
        }
        if (!domain.matches(Regex("[a-zA-Z0-9.-]+"))) {
            throw IOException("无效的存储域名")
        }
        return domain
    }

    internal fun encodePath(path: String): String {
        val sb = StringBuilder(path.length)
        for (ch in path) {
            val safe = (ch in 'A'..'Z') || (ch in 'a'..'z') || (ch in '0'..'9') ||
                ch == '/' || ch == '_' || ch == '-' || ch == '!' || ch == '.' ||
                ch == '~' || ch == '\'' || ch == '(' || ch == ')' || ch == '*'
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

    fun address(loc: JSONObject, name: String): String {
        val pieces = loc.getString("path").replaceFirst(Regex("^/+"), "").split("/", limit = 2)
        val prefix = if (pieces.size == 2) pieces[1].replaceFirst(Regex("/+$"), "") + "/" else ""
        val encoded = encodePath(prefix + name.replaceFirst(Regex("^/+"), ""))
        return "https://${host(loc, pieces[0])}/$encoded"
    }

    private fun hmacSha256(key: ByteArray, text: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(text.toByteArray(StandardCharsets.UTF_8))
    }

    internal fun toHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            sb.append(String.format(Locale.ROOT, "%02x", b.toInt() and 0xFF))
        }
        return sb.toString()
    }

    internal fun buildOssV4Authorization(
        bucket: String,
        region: String,
        encodedKey: String,
        accessKeyId: String,
        accessKeySecret: String,
        headers: TreeMap<String, String>,
        timestamp: String
    ): String {
        val day = timestamp.substring(0, 8)
        val scope = "$day/$region/oss/aliyun_v4_request"
        val canonical = StringBuilder("PUT\n/$bucket/$encodedKey\n\n")
        for ((name, value) in headers) {
            canonical.append(name).append(':').append(value).append('\n')
        }
        canonical.append("\n\nUNSIGNED-PAYLOAD")
        val canonicalHash = toHex(
            MessageDigest.getInstance("SHA-256")
                .digest(canonical.toString().toByteArray(StandardCharsets.UTF_8))
        )
        val stringToSign = "OSS4-HMAC-SHA256\n$timestamp\n$scope\n$canonicalHash"
        var signer = ("aliyun_v4$accessKeySecret").toByteArray(StandardCharsets.UTF_8)
        for (part in scope.split("/")) {
            signer = hmacSha256(signer, part)
        }
        val signature = toHex(hmacSha256(signer, stringToSign))
        return "OSS4-HMAC-SHA256 Credential=$accessKeyId/$scope,Signature=$signature"
    }

    fun put(sts: JSONObject, data: ByteArray): String {
        if (sts.optString("provider") != "OSS") {
            throw AiwenClassroomClient.Problem("当前机构的存储服务暂不支持更换封面")
        }
        val bucket = sts.getString("bucket")
        val region = sts.getString("region").replaceFirst(Regex("^oss-"), "")
        val path = sts.getString("uploadPath").replaceFirst(Regex("/+$"), "") + "/" + UUID.randomUUID() + ".jpg"
        val encodedKey = encodePath(path.replaceFirst(Regex("^/+"), ""))
        val timestamp = OSS_TIMESTAMP_FORMAT.format(Instant.now())
        val headers = TreeMap<String, String>().apply {
            put("content-type", "image/jpeg")
            put("x-oss-content-sha256", "UNSIGNED-PAYLOAD")
            put("x-oss-date", timestamp)
            put("x-oss-object-acl", "public-read")
            put("x-oss-security-token", sts.getString("stsToken"))
        }
        val auth = buildOssV4Authorization(
            bucket = bucket,
            region = region,
            encodedKey = encodedKey,
            accessKeyId = sts.getString("accessKeyId"),
            accessKeySecret = sts.getString("accessKeySecret"),
            headers = headers,
            timestamp = timestamp
        )
        val conn = AiwenClassroomClient.connect("https://${host(sts, bucket)}/$encodedKey")
        try {
            conn.requestMethod = "PUT"
            conn.doOutput = true
            conn.setFixedLengthStreamingMode(data.size)
            for ((name, value) in headers) {
                conn.setRequestProperty(name, value)
            }
            conn.setRequestProperty("Authorization", auth)
            conn.outputStream.use { it.write(data) }
            val code = conn.responseCode
            if (code != 200) {
                throw AiwenClassroomClient.Problem("封面上传未成功（HTTP $code）")
            }
            return path
        } finally {
            conn.disconnect()
        }
    }
}
