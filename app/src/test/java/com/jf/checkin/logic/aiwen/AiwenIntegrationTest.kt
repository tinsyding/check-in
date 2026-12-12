package com.jf.checkin.logic.aiwen

import com.jf.checkin.data.remote.AiwenClassroomClient
import com.jf.checkin.data.remote.AiwenCoverStore
import com.jf.checkin.logic.aiwen.AiwenBoardPdfBuilder.BoardTypeSelection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.TreeMap

class AiwenIntegrationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun passwordDigestMatchesMd5Hex() {
        assertEquals(
            "e10adc3949ba59abbe56e057f20f883e",
            AiwenClassroomClient.passwordDigest("123456")
        )
    }

    @Test
    fun sanitizePdfBaseNameStripsIllegalCharsAndTruncates() {
        assertEquals("高一_数学_第一讲", AiwenBoardPdfBuilder.sanitizePdfBaseName("高一/数学:第一讲"))
        assertEquals("课堂板书", AiwenBoardPdfBuilder.sanitizePdfBaseName("   "))
        val longTitle = "a".repeat(80)
        assertEquals(62, AiwenBoardPdfBuilder.sanitizePdfBaseName(longTitle).length)
    }

    @Test
    fun createCacheFileGeneratesUniqueFilesForDuplicateTitles() {
        val cacheRoot = tempFolder.newFolder("cache")
        val (firstFile, firstDisplay) = AiwenBoardPdfBuilder.createCacheFile(cacheRoot, "数学课")
        firstFile.writeText("pdf1")
        val (secondFile, secondDisplay) = AiwenBoardPdfBuilder.createCacheFile(cacheRoot, "数学课")

        assertEquals("数学课.pdf", firstDisplay)
        assertEquals("数学课.pdf", secondDisplay)
        assertEquals("数学课.pdf", firstFile.name)
        assertEquals("数学课_1.pdf", secondFile.name)
    }

    @Test
    fun boardTypeSelectionMatchesKinds() {
        val onlyNormal = BoardTypeSelection(normalBoard = true, smallBoard = false, coursewareNotes = false)
        assertTrue(onlyNormal.hasAny)
        assertTrue(onlyNormal.includes(0))
        assertFalse(onlyNormal.includes(1))
        assertFalse(onlyNormal.includes(2))

        val none = BoardTypeSelection(normalBoard = false, smallBoard = false, coursewareNotes = false)
        assertFalse(none.hasAny)
    }

    @Test
    fun coverStoreEncodePathPreservesSlashesAndEncodesNonAscii() {
        assertEquals(
            "dir/sub/a%20b/%E5%B0%81%E9%9D%A2.jpg",
            AiwenCoverStore.encodePath("dir/sub/a b/封面.jpg")
        )
    }

    @Test
    fun coverStoreOssV4AuthorizationHasExpectedStructure() {
        val headers = TreeMap<String, String>().apply {
            put("content-type", "image/jpeg")
            put("x-oss-content-sha256", "UNSIGNED-PAYLOAD")
            put("x-oss-date", "20261212T030000Z")
            put("x-oss-object-acl", "public-read")
            put("x-oss-security-token", "sts-token")
        }
        val auth = AiwenCoverStore.buildOssV4Authorization(
            bucket = "demo-bucket",
            region = "cn-hangzhou",
            encodedKey = "temp/abc.jpg",
            accessKeyId = "AKID",
            accessKeySecret = "SECRET",
            headers = headers,
            timestamp = "20261212T030000Z"
        )
        assertTrue(auth.startsWith("OSS4-HMAC-SHA256 Credential=AKID/20261212/cn-hangzhou/oss/aliyun_v4_request,Signature="))
        val sig = auth.substringAfter("Signature=")
        assertEquals(64, sig.length)
        assertTrue(sig.matches(Regex("[0-9a-f]{64}")))
    }

    @Test
    fun lessonReadinessAndStatusLabelsWorkAsExpected() {
        val base = AiwenClassroomClient.Lesson(
            id = "f1",
            recordId = "r1",
            title = "函数复习",
            teacherName = "张老师",
            longDesc = "",
            directCoverUrl = "",
            coverPath = "",
            location = null,
            editable = true,
            date = 1700000000000L,
            liveClassId = 100L,
            orgId = 10L,
            blockedReason = "",
            uploaded = false
        )
        assertTrue(base.ready())
        assertEquals("未上传", base.statusLabel)
        assertEquals("函数复习（张老师）", base.label())

        val uploaded = base.copy(uploaded = true)
        assertFalse(uploaded.ready())
        assertEquals("已上传", uploaded.statusLabel)

        val uncertain = base.copy(uncertain = true)
        assertFalse(uncertain.ready())
        assertEquals("待核对", uncertain.statusLabel)

        val blocked = base.copy(blockedReason = "替换课堂不可上传")
        assertFalse(blocked.ready())
        assertEquals("替换课堂不可上传", blocked.statusLabel)
    }

    @Test
    fun sortPagesOrdersByTimeForLectureOrderAndByKindGroupIndexForTypeOrder() {
        val pages = listOf(
            AiwenBoardPdfBuilder.BoardPage(kind = 2, group = 0, index = 1, time = 200L, path = "cw1.png"),
            AiwenBoardPdfBuilder.BoardPage(kind = 0, group = 0, index = 0, time = 100L, path = "cmd0.png"),
            AiwenBoardPdfBuilder.BoardPage(kind = 1, group = 1, index = 0, time = 150L, path = "sb1_0.png"),
            AiwenBoardPdfBuilder.BoardPage(kind = 1, group = 0, index = 1, time = 250L, path = "sb0_1.png"),
            AiwenBoardPdfBuilder.BoardPage(kind = 1, group = 0, index = 0, time = 150L, path = "sb0_0.png"),
        )

        val byLecture = AiwenBoardPdfBuilder.sortPages(pages, sortByType = false)
        assertEquals(
            listOf("cmd0.png", "sb1_0.png", "sb0_0.png", "cw1.png", "sb0_1.png"),
            byLecture.map { it.path }
        )

        val byType = AiwenBoardPdfBuilder.sortPages(pages, sortByType = true)
        assertEquals(
            listOf("cmd0.png", "sb0_0.png", "sb0_1.png", "sb1_0.png", "cw1.png"),
            byType.map { it.path }
        )
    }

    @Test
    fun ossUploaderMultipartXmlAndSigningHelpersWork() {
        assertEquals(".mp4", com.jf.checkin.data.remote.AiwenOssUploader.extractExtension("demo.MP4", ".bin"))
        assertEquals(".mp4", com.jf.checkin.data.remote.AiwenOssUploader.extractExtension("无后缀视频", ".mp4"))
        assertEquals("abc%2F123", com.jf.checkin.data.remote.AiwenOssUploader.encodeQueryValue("abc/123"))

        val xml = "<?xml version=\"1.0\"?><InitiateMultipartUploadResult><UploadId>UID-12345</UploadId></InitiateMultipartUploadResult>"
        assertEquals("UID-12345", com.jf.checkin.data.remote.AiwenOssUploader.parseUploadId(xml))

        val completeXml = com.jf.checkin.data.remote.AiwenOssUploader.buildCompleteMultipartXml(
            listOf(1 to "\"etag1\"", 2 to "etag2")
        )
        assertEquals(
            "<CompleteMultipartUpload><Part><PartNumber>1</PartNumber><ETag>\"etag1\"</ETag></Part><Part><PartNumber>2</PartNumber><ETag>\"etag2\"</ETag></Part></CompleteMultipartUpload>",
            completeXml
        )

        val headers = TreeMap<String, String>().apply {
            put("content-type", "video/mp4")
            put("x-oss-content-sha256", "UNSIGNED-PAYLOAD")
            put("x-oss-date", "20261212T030000Z")
            put("x-oss-object-acl", "private")
            put("x-oss-security-token", "sts-token")
        }
        val auth = com.jf.checkin.data.remote.AiwenOssUploader.buildOssV4Authorization(
            method = "POST",
            bucket = "video-plaso",
            region = "cn-shanghai",
            encodedKey = "www/temp/test.mp4",
            canonicalQuery = "uploads",
            accessKeyId = "AKID",
            accessKeySecret = "SECRET",
            headers = headers,
            timestamp = "20261212T030000Z"
        )
        assertTrue(auth.startsWith("OSS4-HMAC-SHA256 Credential=AKID/20261212/cn-shanghai/oss/aliyun_v4_request,Signature="))
        assertEquals(64, auth.substringAfter("Signature=").length)
    }

    @Test
    fun cloudItemAndFileHelperHandlePdfAndMiniVideoNaming() {
        val pdfItem = AiwenClassroomClient.CloudItem(
            id = "d1",
            name = "平方和 立方和",
            type = 1,
            subType = 0,
            size = 1024L,
            duration = 0L,
            createTime = 1700000000000L,
            updateTime = 1700000000000L,
            locationPath = "teaching",
            location = "4042/abc.pdf",
            cover = ""
        )
        assertFalse(pdfItem.isDir)
        assertTrue(pdfItem.isDownloadable)
        assertTrue(pdfItem.isPdf)
        assertEquals("平方和 立方和.pdf", pdfItem.downloadFileName)
        assertEquals("PDF", pdfItem.typeLabel)

        assertEquals("二次函数讲解.mp4", AiwenCloudFileHelper.normalizeMiniVideoName("二次函数讲解.mov"))
        assertEquals("二次函数讲解.mp4", AiwenCloudFileHelper.normalizeMiniVideoName("二次函数讲解"))

        val cacheRoot = tempFolder.newFolder("cloud_cache")
        val (f1, n1) = AiwenCloudFileHelper.createDownloadCacheFile(cacheRoot, "讲义.pdf")
        f1.writeText("a")
        val (f2, n2) = AiwenCloudFileHelper.createDownloadCacheFile(cacheRoot, "讲义.pdf")
        assertEquals("讲义.pdf", n1)
        assertEquals("讲义.pdf", n2)
        assertEquals("讲义.pdf", f1.name)
        assertEquals("讲义_1.pdf", f2.name)
    }
}
