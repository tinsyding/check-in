package com.jf.checkin.logic.aiwen

import com.jf.checkin.data.remote.AiwenClassroomClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpimeTimelineTest {

    @Test
    fun parseAndReplayRecordedMiniTimeline() {
        val json = """
            {
              "version": 8.0,
              "duration": 25000,
              "audioPath": "upime.mp3",
              "d": "1280.0x853.33",
              "v": "0.0x0.0",
              "layers": [
                [
                  [
                    [0, 34, 1, 1, 1, "", [0.0, 0.0], [1280.0, 853.33]]
                  ]
                ],
                [
                  [
                    [0, 52, [1280.0, 3600.0]],
                    [0, 36, 1],
                    [20000, 36, 2]
                  ],
                  [
                    [0, 7, 0],
                    [0, 6, 0.0],
                    [0, 22, 1, "paper_bg_square.png", 1, "", "#f5f8fa"],
                    [0, 1, 1, "1.jpg", [190.0, 20.0], [900.0, 651.22], false, 0, 5225],
                    [0, 68, 2, 1, 6, [[1, 0, [200.0, 30.0], [880.0, 640.0]]]],
                    [1000, 8, 6, 1, [220.0, 570.0], 3, [251, 40, 2], true, 5299],
                    [1200, 8, 6, 1, [230.0, 580.0, 240.0, 590.0]],
                    [1400, 8, 6, 0, [250.0, 600.0]],
                    [3000, 70, [[8, 100, 0, [100.0, 100.0, 150.0, 120.0], 4, [0, 128, 255, 0.5], false, 5345]]],
                    [5000, 66, 34, 1, [230.0, 580.0], 20, [[6, 5]]],
                    [8000, 6, 120.5]
                  ],
                  [
                    [20000, 22, 1, "paper_bg_blank.png", 1, "", "#2e3038"]
                  ]
                ]
              ]
            }
        """.trimIndent()

        val doc = UpimeTimeline.parse(json)
        assertEquals(8.0, doc.version, 0.001)
        assertEquals(25000L, doc.durationMs)
        assertEquals("upime.mp3", doc.audioPath)
        assertEquals(setOf("1.jpg"), doc.referencedImages)

        val state = UpimeTimeline.PlaybackState(doc)

        // t = 0: 初始化背景纸与缩放后的题图 1.jpg
        assertTrue(state.advanceTo(0L))
        val page1 = state.currentPage()
        assertEquals("paper_bg_square.png", page1.bgPaper)
        assertEquals(0xFFF5F8FA.toInt(), page1.bgColorArgb)
        val img = page1.elements[UpimeTimeline.ElementKey(UpimeTimeline.ELE_IMG, 1)] as UpimeTimeline.ImageElement
        assertEquals("1.jpg", img.addr)
        assertEquals(200f, img.x, 0.01f)
        assertEquals(880f, img.width, 0.01f)

        // t = 500: 无事件，应返回 false（允许复用缓存帧）
        assertFalse(state.advanceTo(500L))

        // t = 1500: 笔画 id=6 应合并 4 个点（8 个浮点坐标）
        assertTrue(state.advanceTo(1500L))
        val stroke6 = page1.elements[UpimeTimeline.ElementKey(UpimeTimeline.ELE_LINE, 6)] as UpimeTimeline.StrokeElement
        assertEquals(8, stroke6.points.size)
        assertEquals(0xFFFB2802.toInt(), stroke6.argb)

        // t = 3000: BATCH_CREATE 展开创建笔画 id=100（带半透明 alpha=0.5）
        assertTrue(state.advanceTo(3000L))
        val stroke100 = page1.elements[UpimeTimeline.ElementKey(UpimeTimeline.ELE_LINE, 100)] as UpimeTimeline.StrokeElement
        assertEquals(4, stroke100.points.size)
        assertEquals(128, (stroke100.argb ushr 24) and 0xFF)

        // t = 5000: OBJECT_ERASER 擦除笔画 id=6，保留笔画 id=100 与题图
        assertTrue(state.advanceTo(5000L))
        assertNull(page1.elements[UpimeTimeline.ElementKey(UpimeTimeline.ELE_LINE, 6)])
        assertNotNull(page1.elements[UpimeTimeline.ElementKey(UpimeTimeline.ELE_LINE, 100)])
        assertNotNull(page1.elements[UpimeTimeline.ElementKey(UpimeTimeline.ELE_IMG, 1)])

        // t = 8000: SCROLLPOS 滚动到 120.5
        assertTrue(state.advanceTo(8000L))
        assertEquals(120.5f, page1.scrollY, 0.01f)

        // t = 20000: SHOWPAGE 切换到第 2 页并应用深色背景
        assertTrue(state.advanceTo(20000L))
        assertEquals(2, state.currentContainer().activePageNo)
        assertEquals(0xFF2E3038.toInt(), state.currentPage().bgColorArgb)
    }

    @Test
    fun computeOutputDimensionsAlignsTo16AndPreservesAspect() {
        val (w32, h32) = UpimeTimeline.computeOutputDimensions(1280f, 853.33f)
        assertEquals(0, w32 % 16)
        assertEquals(0, h32 % 16)
        assertEquals(1248, w32)
        assertEquals(832, h32)

        val (w169, h169) = UpimeTimeline.computeOutputDimensions(1280f, 720f)
        assertEquals(1280, w169)
        assertEquals(720, h169)
    }

    @Test
    fun buildOssSignedGetUrlIncludesStsAndBucket() {
        val sts = AiwenClassroomClient.OssReadSts(
            accessKeyId = "STS.TESTAK",
            accessKeySecret = "test-secret-key",
            securityToken = "CAIS+testtoken==",
            bucket = "file-plaso",
            region = "oss-cn-hangzhou",
            pre = "mini",
            expireEpochSec = 1800000000L
        )
        assertEquals("mini/4042/abc/info.plist", sts.objectKey("4042/abc/info.plist"))
        assertEquals("mini/4042/abc/info.plist", sts.objectKey("mini/4042/abc/info.plist"))

        val url = AiwenClassroomClient.buildOssSignedGetUrl(
            sts = sts,
            relativePath = "4042/abc/info.plist",
            expiresEpochSec = 1800000000L
        )
        assertTrue(url.startsWith("https://file-plaso.oss-cn-hangzhou.aliyuncs.com/mini/4042/abc/info.plist?"))
        assertTrue(url.contains("OSSAccessKeyId=STS.TESTAK"))
        assertTrue(url.contains("Expires=1800000000"))
        assertTrue(url.contains("Signature="))
        assertTrue(url.contains("security-token="))
    }

    @Test
    fun cloudItemMiniExportFlagsMatchTypes() {
        val recorded = AiwenClassroomClient.CloudItem(
            id = "m1", name = "第10讲", type = 3, subType = 0,
            size = 650000, duration = 131, createTime = 0, updateTime = 0,
            locationPath = "nmini", location = "4042/abc", cover = ""
        )
        assertTrue(recorded.isRecordedMini)
        assertFalse(recorded.isVideoMini)
        assertTrue(recorded.canExportMiniMp4)

        val miniBook = recorded.copy(subType = 2)
        assertFalse(miniBook.isRecordedMini)
        assertFalse(miniBook.canExportMiniMp4)

        val uploadedVideo = recorded.copy(type = 2, subType = 0)
        assertFalse(uploadedVideo.isRecordedMini)
        assertTrue(uploadedVideo.isVideoMini)
        assertTrue(uploadedVideo.canExportMiniMp4)

        val folder = recorded.copy(type = 0)
        assertFalse(folder.canExportMiniMp4)
    }
}
