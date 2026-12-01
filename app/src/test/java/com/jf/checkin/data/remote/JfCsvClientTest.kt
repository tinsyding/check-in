package com.jf.checkin.data.remote

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JfCsvClientTest {

    @Test
    fun extractTerms_parsesPrefixPillsAndDefault() {
        val html = """
            <div class="filter-row">
              <div class="filter-label">📅 学期</div>
              <div class="filter-options">
                <button type="button" class="filter-pill active" data-dim="prefix" data-val="202603" onclick="selectPill('prefix', '202603', this)">
                  202603 (最新)
                </button>
                <button type="button" class="filter-pill " data-dim="prefix" data-val="202602" onclick="selectPill('prefix', '202602', this)">
                  202602
                </button>
              </div>
            </div>
        """.trimIndent()

        val terms = JfCsvClient.extractTerms(html)
        assertEquals(2, terms.size)
        assertEquals("202603", terms[0].value)
        assertEquals("202603 (最新)", terms[0].label)
        assertTrue(terms[0].isDefault)
        assertEquals("202602", terms[1].value)
        assertEquals("202602", terms[1].label)
        assertFalse(terms[1].isDefault)
    }

    @Test
    fun extractForms_parsesCheckboxValues() {
        val html = """
            <input type="checkbox" name="forms" value="α1" class="form-check-input">
            <input type="checkbox" name="forms" value="β1" class="form-check-input">
            <input type="checkbox" name="forms" value="β2" class="form-check-input">
            <input type="checkbox" name="forms" value="β3" class="form-check-input">
            <input type="checkbox" name="forms" value="β4" class="form-check-input">
        """.trimIndent()

        assertEquals(listOf("α1", "β1", "β2", "β3", "β4"), JfCsvClient.extractForms(html))
    }

    @Test
    fun buildExportQuery_includesPrefixAndAllForms() {
        val query = JfCsvClient.buildExportQuery("202602", listOf("α1", "β2"))
        assertEquals(
            "prefix=202602&campus=&grade=&subject=&level=&forms=%CE%B11&forms=%CE%B22&name=",
            query
        )
    }
}
