package com.pdflab.app.feature.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolCatalogTest {

    @Test
    fun homeHasExactlyThreeCoreCategories() {
        assertEquals(
            listOf(ToolCategory.PDF, ToolCategory.IMAGE, ToolCategory.CONVERT),
            ToolCategory.entries
        )
    }

    @Test
    fun blankSearchReturnsEmpty() {
        assertTrue(ToolCatalog.search("   ") { "" }.isEmpty())
    }
}
