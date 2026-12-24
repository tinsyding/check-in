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
}
