package com.pdflab.app.feature.catalog

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.SwapHoriz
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
 * Tools are registered here as each phase is implemented and verified.
 */
object ToolCatalog {

    val tools: List<ToolDefinition> = emptyList()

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
