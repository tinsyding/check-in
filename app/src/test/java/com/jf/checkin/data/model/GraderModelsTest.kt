package com.jf.checkin.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GraderModelsTest {

    @Test
    fun calcOfficialScore_matchesAiwenyunFormula() {
        assertEquals(100, GraderCardEdit.calcOfficialScore(5, 0, 0))
        assertEquals(88, GraderCardEdit.calcOfficialScore(3, 0, 1))
        assertEquals(75, GraderCardEdit.calcOfficialScore(3, 1, 0))
        assertEquals(67, GraderCardEdit.calcOfficialScore(2, 1, 0))
        assertEquals(50, GraderCardEdit.calcOfficialScore(0, 0, 2))
        assertEquals(0, GraderCardEdit.calcOfficialScore(0, 4, 0))
        assertEquals(-1, GraderCardEdit.calcOfficialScore(0, 0, 0))
    }

    @Test
    fun reviewCard_isCommitted_requiresZeroCode() {
        val committed = GraderReviewCard(
            studentId = "101",
            studentName = "测试",
            audit = GraderStudentAudit(code = 0, scoreAfter = 92, statusAfter = 99)
        )
        val failed = GraderReviewCard(
            studentId = "102",
            studentName = "测试2",
            audit = GraderStudentAudit(code = 7, scoreAfter = null, statusAfter = 11)
        )
        val pending = GraderReviewCard(studentId = "103", studentName = "测试3", audit = null)

        assertTrue(committed.isCommitted)
        assertFalse(failed.isCommitted)
        assertFalse(pending.isCommitted)
    }

    @Test
    fun aiReport_hasContent_checksAnyPopulatedSection() {
        val empty = GraderAiReport()
        val withOverview = GraderAiReport(overview = "整体掌握良好")
        val withDiff = GraderAiReport(keyDifficulties = listOf(GraderAiDifficulty(qid = "3", rootCauses = "符号错误")))

        assertFalse(empty.hasContent)
        assertTrue(withOverview.hasContent)
        assertTrue(withDiff.hasContent)
    }

    @Test
    fun watcherSnapshot_defaultsIncludeUnboundTgBinding() {
        val snap = GraderWatcherSnapshot()
        assertFalse(snap.tgBinding.bound)
        assertFalse(snap.tgBinding.botConfigured)
        assertEquals(60, snap.config.intervalMinutes)
    }

    @Test
    fun deviceProfiles_normalizeAndLookupAllSupportedTerminals() {
        assertEquals("android", com.jf.checkin.data.repository.AiwenCredentialVault.normalizeDeviceType(null))
        assertEquals("android", com.jf.checkin.data.repository.AiwenCredentialVault.normalizeDeviceType("unknown"))
        assertEquals("ios", com.jf.checkin.data.repository.AiwenCredentialVault.normalizeDeviceType("IOS"))
        assertEquals("ipad", com.jf.checkin.data.repository.AiwenCredentialVault.normalizeDeviceType("ipad"))
        assertEquals("pc", com.jf.checkin.data.repository.AiwenCredentialVault.normalizeDeviceType(" pc "))

        val ios = com.jf.checkin.data.remote.AiwenClassroomClient.profileFor("ios")
        assertEquals("ios", ios.headerDevice)
        assertEquals("模拟 iPhone", ios.shortLabel)
        val fallback = com.jf.checkin.data.remote.AiwenClassroomClient.profileFor("invalid")
        assertEquals("android", fallback.id)
    }
}
