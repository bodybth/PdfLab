package com.pdflab.app.engine.pdf

import java.io.File
import java.util.UUID
import kotlin.math.hypot

/**
 * Normalized point in visual page coordinates (`x` in 0f..1f left-to-right, `y` in 0f..1f top-to-bottom).
 */
data class EditPoint(
    val x: Float,
    val y: Float
)

enum class EditPageSourceKind {
    ORIGINAL_PDF,
    INSERTED_PDF,
    INSERTED_IMAGE
}

data class EditPageItem(
    val id: String = UUID.randomUUID().toString(),
    val sourceFilePath: String,
    val sourcePageIndex: Int = 0,
    val rotationDegrees: Int = 0,
    val sourceKind: EditPageSourceKind = EditPageSourceKind.ORIGINAL_PDF
) {
    val isImage: Boolean get() = sourceKind == EditPageSourceKind.INSERTED_IMAGE
    val sourceFile: File get() = File(sourceFilePath)
}

enum class BilingualStampPreset(
    val labelEn: String,
    val labelAr: String,
    val defaultColorArgb: Int
) {
    APPROVED(
        labelEn = "APPROVED",
        labelAr = "معتمد",
        defaultColorArgb = 0xFF2E6B4E.toInt()
    ),
    CONFIDENTIAL(
        labelEn = "CONFIDENTIAL",
        labelAr = "سري",
        defaultColorArgb = 0xFFB44C43.toInt()
    ),
    DRAFT(
        labelEn = "DRAFT",
        labelAr = "مسودة",
        defaultColorArgb = 0xFF52606D.toInt()
    ),
    COPY(
        labelEn = "COPY",
        labelAr = "نسخة طبق الأصل",
        defaultColorArgb = 0xFF3E5C76.toInt()
    );

    fun bilingualText(): String = "$labelEn\n$labelAr"
}

/**
 * Per-page annotation stored in normalized `[0f..1f]` visual page coordinates so screen preview
 * and full-resolution PDF export stay 1:1 across all zoom levels and page rotations.
 */
sealed interface PageAnnotation {
    val id: String
}

data class StrokeAnnotation(
    override val id: String = UUID.randomUUID().toString(),
    val points: List<EditPoint>,
    val colorArgb: Int,
    val widthFraction: Float,
    val isHighlighter: Boolean = false,
    val alpha: Float = if (isHighlighter) 0.36f else 1f
) : PageAnnotation

data class TextAnnotation(
    override val id: String = UUID.randomUUID().toString(),
    val text: String,
    val x: Float,
    val y: Float,
    val width: Float = 0.42f,
    val height: Float = 0.12f,
    val colorArgb: Int = 0xFF1E2421.toInt(),
    val fontSizeSp: Float = 16f,
    val backgroundArgb: Int? = null
) : PageAnnotation

data class ImageOverlayAnnotation(
    override val id: String = UUID.randomUUID().toString(),
    val imageFilePath: String,
    val x: Float,
    val y: Float,
    val width: Float = 0.34f,
    val height: Float = 0.14f,
    val label: String = ""
) : PageAnnotation

data class StampAnnotation(
    override val id: String = UUID.randomUUID().toString(),
    val preset: BilingualStampPreset,
    val x: Float,
    val y: Float,
    val width: Float = 0.34f,
    val height: Float = 0.13f,
    val colorArgb: Int = preset.defaultColorArgb
) : PageAnnotation

data class RedactAnnotation(
    override val id: String = UUID.randomUUID().toString(),
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float
) : PageAnnotation

data class EditWatermarkConfig(
    val enabled: Boolean = false,
    val text: String = "",
    val opacity: Float = 0.28f,
    val rotationDegrees: Float = -35f,
    val fontSizeSp: Float = 44f,
    val colorArgb: Int = 0xFF3C4A43.toInt(),
    val position: WatermarkPosition = WatermarkPosition.CENTER
)

data class EditPageNumberConfig(
    val enabled: Boolean = false,
    val position: PageNumberPosition = PageNumberPosition.BOTTOM_CENTER,
    val format: PageNumberFormat = PageNumberFormat.NUMBER_OF_TOTAL,
    val startFromPage: Int = 1,
    val startNumber: Int = 1,
    val fontSize: Float = 11f
) {
    /**
     * Returns the formatted page number label for [pageIndexZeroBased], or `null` if numbering
     * is disabled or this page precedes [startFromPage] (e.g. skipped cover page).
     */
    fun formatLabelForPage(pageIndexZeroBased: Int, totalPages: Int): String? {
        if (!enabled || totalPages <= 0) return null
        val oneBasedPage = pageIndexZeroBased + 1
        val firstAppliedPage = startFromPage.coerceAtLeast(1)
        if (oneBasedPage < firstAppliedPage) return null
        val numberedOffset = oneBasedPage - firstAppliedPage
        val pageNum = startNumber + numberedOffset
        val numberedPagesCount = (totalPages - firstAppliedPage + 1).coerceAtLeast(1)
        val totalNum = startNumber + numberedPagesCount - 1
        return when (format) {
            PageNumberFormat.NUMBER_ONLY -> "$pageNum"
            PageNumberFormat.NUMBER_OF_TOTAL -> "$pageNum / $totalNum"
            PageNumberFormat.PAGE_X_OF_Y -> "Page $pageNum of $totalNum"
        }
    }
}

data class EditMetadataConfig(
    val title: String = "",
    val author: String = "",
    val subject: String = "",
    val keywords: String = ""
)

enum class EditCompressionLevel(val preset: PdfCompressionPreset?) {
    NONE(null),
    LIGHT(PdfCompressionPreset.LIGHT),
    MEDIUM(PdfCompressionPreset.BALANCED),
    STRONG(PdfCompressionPreset.HIGH_COMPRESSION)
}

data class EditExportOptions(
    val outputFileName: String = "edited.pdf",
    val compression: EditCompressionLevel = EditCompressionLevel.NONE,
    val protectWithPassword: Boolean = false,
    val userPassword: String = ""
)

data class EditChangeSummary(
    val pageCount: Int,
    val pagesStructureModified: Boolean,
    val rotatedPageCount: Int,
    val totalAnnotations: Int,
    val watermarkActive: Boolean,
    val pageNumbersActive: Boolean,
    val metadataModified: Boolean
) {
    val hasAnyChanges: Boolean
        get() = pagesStructureModified ||
            rotatedPageCount > 0 ||
            totalAnnotations > 0 ||
            watermarkActive ||
            pageNumbersActive ||
            metadataModified
}

/**
 * Complete immutable snapshot of a non-destructive PDF editing session.
 */
data class PdfEditSessionState(
    val pages: List<EditPageItem> = emptyList(),
    val annotationsByPageId: Map<String, List<PageAnnotation>> = emptyMap(),
    val watermark: EditWatermarkConfig = EditWatermarkConfig(),
    val pageNumbers: EditPageNumberConfig = EditPageNumberConfig(),
    val metadata: EditMetadataConfig = EditMetadataConfig(),
    val initialPageIds: List<String> = pages.map { it.id },
    val initialMetadata: EditMetadataConfig = metadata
) {
    val totalAnnotationCount: Int
        get() = pages.sumOf { page -> annotationsByPageId[page.id]?.size ?: 0 }

    fun annotationsForPage(pageId: String): List<PageAnnotation> =
        annotationsByPageId[pageId].orEmpty()

    fun changeSummary(): EditChangeSummary {
        val currentIds = pages.map { it.id }
        val structureChanged = currentIds != initialPageIds ||
            pages.any { it.sourceKind != EditPageSourceKind.ORIGINAL_PDF }
        val rotatedCount = pages.count { ((it.rotationDegrees % 360) + 360) % 360 != 0 }
        val watermarkActive = watermark.enabled && watermark.text.isNotBlank()
        val metadataChanged = metadata != initialMetadata
        return EditChangeSummary(
            pageCount = pages.size,
            pagesStructureModified = structureChanged,
            rotatedPageCount = rotatedCount,
            totalAnnotations = totalAnnotationCount,
            watermarkActive = watermarkActive,
            pageNumbersActive = pageNumbers.enabled,
            metadataModified = metadataChanged
        )
    }

    val hasUnsavedChanges: Boolean
        get() = changeSummary().hasAnyChanges

    companion object {
        fun fromSourcePdf(
            sourceFile: File,
            pageCount: Int,
            metadata: EditMetadataConfig = EditMetadataConfig()
        ): PdfEditSessionState {
            val pages = (0 until pageCount).map { idx ->
                EditPageItem(
                    sourceFilePath = sourceFile.absolutePath,
                    sourcePageIndex = idx,
                    rotationDegrees = 0,
                    sourceKind = EditPageSourceKind.ORIGINAL_PDF
                )
            }
            return PdfEditSessionState(
                pages = pages,
                annotationsByPageId = emptyMap(),
                watermark = EditWatermarkConfig(),
                pageNumbers = EditPageNumberConfig(),
                metadata = metadata,
                initialPageIds = pages.map { it.id },
                initialMetadata = metadata
            )
        }
    }
}

/**
 * Bounded Undo/Redo controller for [PdfEditSessionState] (`maxDepth = 30`).
 * Every structural, annotation, layout, and metadata edit passes through here so Undo/Redo
 * stays consistent across the entire unified studio.
 */
class PdfEditSessionController(
    initialState: PdfEditSessionState = PdfEditSessionState(),
    private val maxDepth: Int = DEFAULT_MAX_DEPTH
) {
    init {
        require(maxDepth > 0) { "maxDepth must be > 0" }
    }

    private val undoStack = ArrayDeque<PdfEditSessionState>()
    private val redoStack = ArrayDeque<PdfEditSessionState>()

    var state: PdfEditSessionState = initialState
        private set

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoCount: Int get() = undoStack.size
    val redoCount: Int get() = redoStack.size

    fun reset(newState: PdfEditSessionState) {
        undoStack.clear()
        redoStack.clear()
        state = newState
    }

    private fun commit(next: PdfEditSessionState): Boolean {
        if (next == state) return false
        undoStack.addLast(state)
        while (undoStack.size > maxDepth) {
            undoStack.removeFirst()
        }
        redoStack.clear()
        state = next
        return true
    }

    fun undo(): Boolean {
        if (undoStack.isEmpty()) return false
        val restored = undoStack.removeLast()
        redoStack.addLast(state)
        while (redoStack.size > maxDepth) {
            redoStack.removeFirst()
        }
        state = restored
        return true
    }

    fun redo(): Boolean {
        if (redoStack.isEmpty()) return false
        val restored = redoStack.removeLast()
        undoStack.addLast(state)
        while (undoStack.size > maxDepth) {
            undoStack.removeFirst()
        }
        state = restored
        return true
    }

    // region Page Structure Operations

    fun reorderPage(fromIndex: Int, toIndex: Int): Boolean {
        val current = state.pages
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) {
            return false
        }
        val next = current.toMutableList()
        val moved = next.removeAt(fromIndex)
        next.add(toIndex, moved)
        return commit(state.copy(pages = next))
    }

    /**
     * Commits a full page-list order after an interactive drag-and-drop sequence.
     */
    fun commitReorderedPages(reordered: List<EditPageItem>): Boolean {
        if (reordered.isEmpty() || reordered == state.pages) return false
        return commit(state.copy(pages = reordered.toList()))
    }

    fun rotatePage(pageId: String, deltaDegrees: Int): Boolean {
        val idx = state.pages.indexOfFirst { it.id == pageId }
        if (idx < 0) return false
        val item = state.pages[idx]
        val nextRot = ((item.rotationDegrees + deltaDegrees) % 360 + 360) % 360
        val nextPages = state.pages.toMutableList()
        nextPages[idx] = item.copy(rotationDegrees = nextRot)
        return commit(state.copy(pages = nextPages))
    }

    fun rotatePages(pageIds: Set<String>, deltaDegrees: Int): Boolean {
        if (pageIds.isEmpty()) return false
        var changed = false
        val nextPages = state.pages.map { item ->
            if (item.id in pageIds) {
                changed = true
                val nextRot = ((item.rotationDegrees + deltaDegrees) % 360 + 360) % 360
                item.copy(rotationDegrees = nextRot)
            } else {
                item
            }
        }
        return if (changed) commit(state.copy(pages = nextPages)) else false
    }

    /**
     * Deletes the specified pages while enforcing the guard that at least 1 page must remain.
     * Returns false if deleting would remove all pages.
     */
    fun deletePages(pageIds: Set<String>): Boolean {
        if (pageIds.isEmpty()) return false
        val remaining = state.pages.filterNot { it.id in pageIds }
        if (remaining.isEmpty() || remaining.size == state.pages.size) return false
        val nextAnnotations = state.annotationsByPageId.filterKeys { it !in pageIds }
        return commit(state.copy(pages = remaining, annotationsByPageId = nextAnnotations))
    }

    fun duplicatePages(pageIds: Set<String>): Boolean {
        if (pageIds.isEmpty()) return false
        val nextPages = mutableListOf<EditPageItem>()
        val nextAnnotations = state.annotationsByPageId.toMutableMap()
        var changed = false
        for (page in state.pages) {
            nextPages += page
            if (page.id in pageIds) {
                changed = true
                val copyId = UUID.randomUUID().toString()
                nextPages += page.copy(id = copyId)
                val existingAnns = state.annotationsByPageId[page.id]
                if (!existingAnns.isNullOrEmpty()) {
                    nextAnnotations[copyId] = existingAnns.map { cloneAnnotationWithNewId(it) }
                }
            }
        }
        return if (changed) {
            commit(state.copy(pages = nextPages, annotationsByPageId = nextAnnotations))
        } else {
            false
        }
    }

    fun insertPages(insertIndex: Int, newPages: List<EditPageItem>): Boolean {
        if (newPages.isEmpty()) return false
        val nextPages = state.pages.toMutableList()
        val safeIdx = insertIndex.coerceIn(0, nextPages.size)
        nextPages.addAll(safeIdx, newPages)
        return commit(state.copy(pages = nextPages))
    }

    // endregion

    // region Per-Page Annotation Operations

    fun addAnnotation(pageId: String, annotation: PageAnnotation): Boolean {
        if (state.pages.none { it.id == pageId }) return false
        val existing = state.annotationsByPageId[pageId].orEmpty()
        val nextMap = state.annotationsByPageId.toMutableMap()
        nextMap[pageId] = existing + annotation
        return commit(state.copy(annotationsByPageId = nextMap))
    }

    fun updateAnnotation(pageId: String, updated: PageAnnotation): Boolean {
        val existing = state.annotationsByPageId[pageId].orEmpty()
        val idx = existing.indexOfFirst { it.id == updated.id }
        if (idx < 0) return false
        val nextList = existing.toMutableList()
        nextList[idx] = updated
        val nextMap = state.annotationsByPageId.toMutableMap()
        nextMap[pageId] = nextList
        return commit(state.copy(annotationsByPageId = nextMap))
    }

    fun deleteAnnotation(pageId: String, annotationId: String): Boolean {
        val existing = state.annotationsByPageId[pageId].orEmpty()
        val filtered = existing.filterNot { it.id == annotationId }
        if (filtered.size == existing.size) return false
        val nextMap = state.annotationsByPageId.toMutableMap()
        if (filtered.isEmpty()) nextMap.remove(pageId) else nextMap[pageId] = filtered
        return commit(state.copy(annotationsByPageId = nextMap))
    }

    /**
     * Hit-tests annotations on [pageId] at normalized point ([nx], [ny]) from topmost to bottommost.
     */
    fun hitTestAnnotation(pageId: String, nx: Float, ny: Float, tolerance: Float = 0.032f): PageAnnotation? {
        val list = state.annotationsByPageId[pageId].orEmpty()
        for (i in list.lastIndex downTo 0) {
            val ann = list[i]
            if (isPointInsideAnnotation(ann, nx, ny, tolerance)) {
                return ann
            }
        }
        return null
    }

    // endregion

    // region Document-Level Layout & Metadata Operations

    fun updateWatermark(config: EditWatermarkConfig): Boolean =
        commit(state.copy(watermark = config))

    fun updatePageNumbers(config: EditPageNumberConfig): Boolean =
        commit(state.copy(pageNumbers = config))

    fun updateMetadata(config: EditMetadataConfig): Boolean =
        commit(state.copy(metadata = config))

    // endregion

    companion object {
        const val DEFAULT_MAX_DEPTH = 30

        fun isPointInsideAnnotation(
            ann: PageAnnotation,
            nx: Float,
            ny: Float,
            tolerance: Float = 0.032f
        ): Boolean {
            return when (ann) {
                is TextAnnotation ->
                    nx in (ann.x - tolerance)..(ann.x + ann.width + tolerance) &&
                        ny in (ann.y - tolerance)..(ann.y + ann.height + tolerance)

                is ImageOverlayAnnotation ->
                    nx in (ann.x - tolerance)..(ann.x + ann.width + tolerance) &&
                        ny in (ann.y - tolerance)..(ann.y + ann.height + tolerance)

                is StampAnnotation ->
                    nx in (ann.x - tolerance)..(ann.x + ann.width + tolerance) &&
                        ny in (ann.y - tolerance)..(ann.y + ann.height + tolerance)

                is RedactAnnotation ->
                    nx in (ann.x - tolerance)..(ann.x + ann.width + tolerance) &&
                        ny in (ann.y - tolerance)..(ann.y + ann.height + tolerance)

                is StrokeAnnotation -> {
                    val threshold = maxOf(tolerance, ann.widthFraction * 0.7f)
                    if (ann.points.size == 1) {
                        val p = ann.points[0]
                        hypot(nx - p.x, ny - p.y) <= threshold
                    } else {
                        for (j in 0 until ann.points.lastIndex) {
                            if (pointToSegmentDistance(nx, ny, ann.points[j], ann.points[j + 1]) <= threshold) {
                                return true
                            }
                        }
                        false
                    }
                }
            }
        }

        private fun pointToSegmentDistance(px: Float, py: Float, a: EditPoint, b: EditPoint): Float {
            val dx = b.x - a.x
            val dy = b.y - a.y
            val lenSq = dx * dx + dy * dy
            if (lenSq < 1e-7f) return hypot(px - a.x, py - a.y)
            val t = (((px - a.x) * dx + (py - a.y) * dy) / lenSq).coerceIn(0f, 1f)
            val projX = a.x + t * dx
            val projY = a.y + t * dy
            return hypot(px - projX, py - projY)
        }

        private fun cloneAnnotationWithNewId(ann: PageAnnotation): PageAnnotation {
            val newId = UUID.randomUUID().toString()
            return when (ann) {
                is StrokeAnnotation -> ann.copy(id = newId)
                is TextAnnotation -> ann.copy(id = newId)
                is ImageOverlayAnnotation -> ann.copy(id = newId)
                is StampAnnotation -> ann.copy(id = newId)
                is RedactAnnotation -> ann.copy(id = newId)
            }
        }
    }
}
