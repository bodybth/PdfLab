package com.pdflab.app.engine.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PdfEditSessionTest {

    @Test
    fun undoRedoAcrossMixedPageAnnotationsWatermarkNumbersAndMetadata() {
        val src = File("/tmp/sample.pdf")
        val initialMeta = EditMetadataConfig(title = "Original", author = "Alice")
        val initial = PdfEditSessionState.fromSourcePdf(src, pageCount = 3, metadata = initialMeta)
        val controller = PdfEditSessionController(initial, maxDepth = 30)

        assertFalse(controller.canUndo)
        assertFalse(controller.canRedo)
        assertFalse(controller.state.hasUnsavedChanges)

        val p0Id = controller.state.pages[0].id
        val p1Id = controller.state.pages[1].id
        val p2Id = controller.state.pages[2].id

        // 1. Reorder page 2 -> 0
        assertTrue(controller.reorderPage(2, 0))
        assertEquals(listOf(p2Id, p0Id, p1Id), controller.state.pages.map { it.id })

        // 2. Rotate page 0 by 90°
        assertTrue(controller.rotatePage(p0Id, 90))
        assertEquals(90, controller.state.pages.first { it.id == p0Id }.rotationDegrees)

        // 3. Add pen stroke, highlighter, text box, stamp, and redact box on p0
        val stroke = StrokeAnnotation(
            points = listOf(EditPoint(0.1f, 0.2f), EditPoint(0.5f, 0.2f)),
            colorArgb = 0xFF1A2433.toInt(),
            widthFraction = 0.006f
        )
        val textBox = TextAnnotation(text = "مرحبا PdfLab", x = 0.2f, y = 0.4f, width = 0.4f, height = 0.12f)
        val stamp = StampAnnotation(preset = BilingualStampPreset.APPROVED, x = 0.5f, y = 0.6f)
        val redact = RedactAnnotation(x = 0.1f, y = 0.8f, width = 0.3f, height = 0.05f)
        assertTrue(controller.addAnnotation(p0Id, stroke))
        assertTrue(controller.addAnnotation(p0Id, textBox))
        assertTrue(controller.addAnnotation(p0Id, stamp))
        assertTrue(controller.addAnnotation(p0Id, redact))
        assertEquals(4, controller.state.totalAnnotationCount)

        // Hit-test finds topmost matching annotation
        assertEquals(textBox.id, controller.hitTestAnnotation(p0Id, 0.3f, 0.45f)?.id)
        assertEquals(stroke.id, controller.hitTestAnnotation(p0Id, 0.3f, 0.2f)?.id)
        assertNull(controller.hitTestAnnotation(p0Id, 0.95f, 0.05f))

        // 4. Duplicate p0 -> clones annotations with distinct IDs
        assertTrue(controller.duplicatePages(setOf(p0Id)))
        assertEquals(4, controller.state.pages.size)
        assertEquals(8, controller.state.totalAnnotationCount)

        // 5. Watermark, Page Numbers, and Metadata
        assertTrue(controller.updateWatermark(EditWatermarkConfig(enabled = true, text = "سري CONFIDENTIAL")))
        assertTrue(controller.updatePageNumbers(EditPageNumberConfig(enabled = true, startNumber = 2)))
        assertTrue(controller.updateMetadata(EditMetadataConfig(title = "Final Report", author = "PdfLab")))

        val summary = controller.state.changeSummary()
        assertTrue(summary.hasAnyChanges)
        assertTrue(summary.pagesStructureModified)
        assertEquals(2, summary.rotatedPageCount)
        assertEquals(8, summary.totalAnnotations)
        assertTrue(summary.watermarkActive)
        assertTrue(summary.pageNumbersActive)
        assertTrue(summary.metadataModified)

        // Undo metadata, page numbers, watermark
        assertTrue(controller.undo())
        assertEquals(initialMeta, controller.state.metadata)
        assertTrue(controller.undo())
        assertFalse(controller.state.pageNumbers.enabled)
        assertTrue(controller.undo())
        assertFalse(controller.state.watermark.enabled)
        assertEquals(3, controller.redoCount)

        // Redo watermark & page numbers
        assertTrue(controller.redo())
        assertTrue(controller.state.watermark.enabled)
        assertTrue(controller.redo())
        assertTrue(controller.state.pageNumbers.enabled)

        // Delete p1 -> clears remaining redo stack
        assertTrue(controller.deletePages(setOf(p1Id)))
        assertEquals(0, controller.redoCount)
        assertEquals(3, controller.state.pages.size)

        // Deleting all remaining pages must be blocked by last-page guard
        assertFalse(controller.deletePages(controller.state.pages.map { it.id }.toSet()))
        assertEquals(3, controller.state.pages.size)

        // Undo everything back to pristine initial state
        while (controller.canUndo) {
            assertTrue(controller.undo())
        }
        assertEquals(initial, controller.state)
        assertFalse(controller.state.hasUnsavedChanges)
    }

    @Test
    fun undoStackEnforcesMaxDepthCapOf30() {
        val initial = PdfEditSessionState.fromSourcePdf(File("/tmp/cap.pdf"), pageCount = 1)
        val controller = PdfEditSessionController(initial, maxDepth = 30)
        val pageId = controller.state.pages.first().id

        for (i in 1..42) {
            assertTrue(controller.updateMetadata(EditMetadataConfig(title = "Rev $i")))
        }
        assertEquals(30, controller.undoCount)

        var undone = 0
        while (controller.undo()) undone++
        assertEquals(30, undone)
        assertEquals("Rev 12", controller.state.metadata.title)
        assertEquals(30, controller.redoCount)

        // Delete single remaining page must still fail
        assertFalse(controller.deletePages(setOf(pageId)))
    }

    @Test
    fun pageNumberConfigSkipsCoverPagesBeforeStartFromPage() {
        val cfgStart1 = EditPageNumberConfig(
            enabled = true,
            format = PageNumberFormat.NUMBER_OF_TOTAL,
            startFromPage = 2,
            startNumber = 1
        )
        assertNull("Page 1 (cover) must be unnumbered", cfgStart1.formatLabelForPage(0, totalPages = 5))
        assertEquals("1 / 4", cfgStart1.formatLabelForPage(1, totalPages = 5))
        assertEquals("2 / 4", cfgStart1.formatLabelForPage(2, totalPages = 5))
        assertEquals("4 / 4", cfgStart1.formatLabelForPage(4, totalPages = 5))

        val cfgStart2 = EditPageNumberConfig(
            enabled = true,
            format = PageNumberFormat.NUMBER_OF_TOTAL,
            startFromPage = 2,
            startNumber = 2
        )
        assertNull(cfgStart2.formatLabelForPage(0, totalPages = 5))
        assertEquals("2 / 5", cfgStart2.formatLabelForPage(1, totalPages = 5))
        assertEquals("5 / 5", cfgStart2.formatLabelForPage(4, totalPages = 5))
    }
}
