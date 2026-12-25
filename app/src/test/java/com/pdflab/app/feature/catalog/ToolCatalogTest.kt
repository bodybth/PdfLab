package com.pdflab.app.feature.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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

    @Test
    fun catalogHasUniqueIdsAndZeroAudioOrVideoTools() {
        val ids = ToolCatalog.tools.map { it.id }
        assertEquals("Tool IDs must be unique", ids.size, ids.toSet().size)
        assertFalse("conv_media must be removed", "conv_media" in ids)
        assertFalse("conv_extract_audio must be removed", "conv_extract_audio" in ids)

        for (tool in ToolCatalog.tools) {
            assertTrue(
                "Tool ${tool.id} must not accept audio/* or video/* MIME types",
                tool.acceptedMimeTypes.none { it.startsWith("audio/") || it.startsWith("video/") }
            )
        }
    }

    @Test
    fun phase8ToolsAreRegisteredAndSearchableInEnglishAndArabic() {
        val expectedIds = listOf(
            ToolIds.PDF_MULTI_UP,
            ToolIds.IMAGE_BG_REMOVE,
            ToolIds.IMAGE_STITCH,
            ToolIds.IMAGE_GRID_SPLIT,
            ToolIds.IMAGE_CIRCLE_CROP,
            ToolIds.IMAGE_METADATA,
            ToolIds.CONVERT_IMAGE_TO_ICO,
            ToolIds.TEXT_DIFF,
            ToolIds.TEXT_COUNTER
        )
        for (id in expectedIds) {
            assertNotNull("Expected tool $id in ToolCatalog", ToolCatalog.findById(id))
        }

        val icoHits = ToolCatalog.search("favicon") { "" }.map { it.id }
        assertTrue(ToolIds.CONVERT_IMAGE_TO_ICO in icoHits)

        val arabicAvatarHits = ToolCatalog.search("بروفايل") { "" }.map { it.id }
        assertTrue(ToolIds.IMAGE_CIRCLE_CROP in arabicAvatarHits)

        val arabicDiffHits = ToolCatalog.search("مقارنة النصوص") { "" }.map { it.id }
        assertTrue(ToolIds.TEXT_DIFF in arabicDiffHits)
    }
}
