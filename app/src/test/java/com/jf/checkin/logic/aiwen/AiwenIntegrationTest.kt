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
}
