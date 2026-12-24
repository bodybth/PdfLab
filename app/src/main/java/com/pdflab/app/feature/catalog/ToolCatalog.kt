package com.pdflab.app.feature.catalog

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.BrandingWatermark
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.rounded.Collections
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Merge
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Reorder
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.ui.graphics.vector.ImageVector
import com.pdflab.app.R

enum class ToolCategory(
    @param:StringRes val titleRes: Int,
    @param:StringRes val descriptionRes: Int,
    val icon: ImageVector
) {
    PDF(R.string.category_pdf, R.string.category_pdf_desc, Icons.Rounded.Description),
    IMAGE(R.string.category_image, R.string.category_image_desc, Icons.Rounded.Image),
    CONVERT(R.string.category_convert, R.string.category_convert_desc, Icons.Rounded.SwapHoriz)
}

object ToolIds {
    const val PDF_MERGE = "pdf_merge"
    const val PDF_SPLIT = "pdf_split"
    const val PDF_ORGANIZE = "pdf_organize"
    const val PDF_COMPRESS = "pdf_compress"
    const val PDF_PROTECT = "pdf_protect"
    const val PDF_UNLOCK = "pdf_unlock"
    const val PDF_WATERMARK = "pdf_watermark"
    const val PDF_PAGE_NUMBERS = "pdf_page_numbers"
    const val PDF_SIGN = "pdf_sign"
    const val PDF_FROM_IMAGES = "pdf_from_images"
    const val PDF_TO_IMAGES = "pdf_to_images"
    const val PDF_EXTRACT_TEXT = "pdf_extract_text"
    const val PDF_EXTRACT_IMAGES = "pdf_extract_images"
    const val PDF_SCAN = "pdf_scan"
}

data class ToolDefinition(
    val id: String,
    val category: ToolCategory,
    @param:StringRes val titleRes: Int,
    @param:StringRes val descriptionRes: Int,
    val keywords: List<String>,
    val icon: ImageVector,
    val acceptedMimeTypes: List<String> = listOf("*/*"),
    val supportsMultipleInputs: Boolean = false
)

/**
 * Registry of implemented, real tools only (never placeholders).
 */
object ToolCatalog {

    val tools: List<ToolDefinition> = listOf(
        ToolDefinition(
            id = ToolIds.PDF_MERGE,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_merge_title,
            descriptionRes = R.string.tool_pdf_merge_desc,
            keywords = listOf("merge", "combine", "join", "pdf", "دمج"),
            icon = Icons.Rounded.Merge,
            acceptedMimeTypes = listOf("application/pdf"),
            supportsMultipleInputs = true
        ),
        ToolDefinition(
            id = ToolIds.PDF_SPLIT,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_split_title,
            descriptionRes = R.string.tool_pdf_split_desc,
            keywords = listOf("split", "extract pages", "range", "pdf", "تقسيم"),
            icon = Icons.AutoMirrored.Rounded.CallSplit,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        ToolDefinition(
            id = ToolIds.PDF_ORGANIZE,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_organize_title,
            descriptionRes = R.string.tool_pdf_organize_desc,
            keywords = listOf("reorder", "rotate", "delete", "pages", "organize", "ترتيب", "تدوير", "حذف"),
            icon = Icons.Rounded.Reorder,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        ToolDefinition(
            id = ToolIds.PDF_COMPRESS,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_compress_title,
            descriptionRes = R.string.tool_pdf_compress_desc,
            keywords = listOf("compress", "shrink", "optimize", "size", "pdf", "ضغط"),
            icon = Icons.Rounded.Compress,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        ToolDefinition(
            id = ToolIds.PDF_PROTECT,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_protect_title,
            descriptionRes = R.string.tool_pdf_protect_desc,
            keywords = listOf("password", "lock", "encrypt", "protect", "pdf", "كلمة مرور", "تشفير"),
            icon = Icons.Rounded.Lock,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        ToolDefinition(
            id = ToolIds.PDF_UNLOCK,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_unlock_title,
            descriptionRes = R.string.tool_pdf_unlock_desc,
            keywords = listOf("unlock", "decrypt", "remove password", "pdf", "إزالة كلمة المرور"),
            icon = Icons.Rounded.LockOpen,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        ToolDefinition(
            id = ToolIds.PDF_WATERMARK,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_watermark_title,
            descriptionRes = R.string.tool_pdf_watermark_desc,
            keywords = listOf("watermark", "stamp", "logo", "pdf", "علامة مائية"),
            icon = Icons.AutoMirrored.Rounded.BrandingWatermark,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        ToolDefinition(
            id = ToolIds.PDF_PAGE_NUMBERS,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_page_numbers_title,
            descriptionRes = R.string.tool_pdf_page_numbers_desc,
            keywords = listOf("page numbers", "numbering", "footer", "header", "ترقيم"),
            icon = Icons.Rounded.FormatListNumbered,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        ToolDefinition(
            id = ToolIds.PDF_SIGN,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_sign_title,
            descriptionRes = R.string.tool_pdf_sign_desc,
            keywords = listOf("sign", "signature", "draw", "pdf", "توقيع"),
            icon = Icons.Rounded.Draw,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        ToolDefinition(
            id = ToolIds.PDF_FROM_IMAGES,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_from_images_title,
            descriptionRes = R.string.tool_pdf_from_images_desc,
            keywords = listOf("images to pdf", "photos", "jpg", "png", "pdf", "صور إلى pdf"),
            icon = Icons.Rounded.PhotoLibrary,
            acceptedMimeTypes = listOf("image/*"),
            supportsMultipleInputs = true
        ),
        ToolDefinition(
            id = ToolIds.PDF_TO_IMAGES,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_to_images_title,
            descriptionRes = R.string.tool_pdf_to_images_desc,
            keywords = listOf("pdf to images", "render", "png", "jpg", "webp", "pdf إلى صور"),
            icon = Icons.Rounded.Collections,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        ToolDefinition(
            id = ToolIds.PDF_EXTRACT_TEXT,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_extract_text_title,
            descriptionRes = R.string.tool_pdf_extract_text_desc,
            keywords = listOf("extract text", "txt", "copy text", "pdf", "استخراج النص"),
            icon = Icons.Rounded.TextFields,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        ToolDefinition(
            id = ToolIds.PDF_EXTRACT_IMAGES,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_extract_images_title,
            descriptionRes = R.string.tool_pdf_extract_images_desc,
            keywords = listOf("extract images", "pictures", "embedded", "pdf", "استخراج الصور"),
            icon = Icons.Rounded.Image,
            acceptedMimeTypes = listOf("application/pdf")
        ),
        ToolDefinition(
            id = ToolIds.PDF_SCAN,
            category = ToolCategory.PDF,
            titleRes = R.string.tool_pdf_scan_title,
            descriptionRes = R.string.tool_pdf_scan_desc,
            keywords = listOf("scan", "camera", "document", "perspective", "pdf", "مسح ضوئي"),
            icon = Icons.Rounded.DocumentScanner,
            acceptedMimeTypes = listOf("image/*")
        )
    )

    fun toolsIn(category: ToolCategory): List<ToolDefinition> =
        tools.filter { it.category == category }

    fun findById(id: String): ToolDefinition? =
        tools.firstOrNull { it.id == id }

    fun search(
        query: String,
        resolveString: (Int) -> String
    ): List<ToolDefinition> {
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return emptyList()
        return tools.filter { tool ->
            resolveString(tool.titleRes).lowercase().contains(needle) ||
                resolveString(tool.descriptionRes).lowercase().contains(needle) ||
                tool.keywords.any { it.lowercase().contains(needle) }
        }
    }
}
