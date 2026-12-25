package com.pdflab.app.core

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import com.pdflab.app.feature.catalog.ToolCatalog
import com.pdflab.app.feature.catalog.ToolDefinition
import com.pdflab.app.feature.catalog.ToolIds

data class IncomingShare(
    val uris: List<Uri>,
    val mimeType: String,
    val displayNames: List<String>,
    val isActionView: Boolean = false
)

/**
 * Parses incoming Share-sheet (ACTION_SEND / ACTION_SEND_MULTIPLE) and Open-with (ACTION_VIEW)
 * intents and resolves matching tools from ToolCatalog.
 */
object ShareIntentRouter {

    fun parseIntent(intent: Intent?, resolver: ContentResolver): IncomingShare? {
        if (intent == null) return null
        val uris = extractUris(intent)
        if (uris.isEmpty()) return null

        val names = uris.map { uri ->
            WorkWorkspace.queryDisplayName(resolver, uri)
                ?: uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null }
                ?: "file"
        }

        val resolvedMime = resolveMimeType(
            intentType = intent.type,
            firstUri = uris.first(),
            firstName = names.first(),
            resolver = resolver
        )

        return IncomingShare(
            uris = uris,
            mimeType = resolvedMime,
            displayNames = names,
            isActionView = intent.action == Intent.ACTION_VIEW
        )
    }

    /**
     * Opening a single PDF via ACTION_VIEW opens it directly in the built-in PdfViewerScreen.
     */
    fun shouldOpenDirectlyInPdfViewer(share: IncomingShare): Boolean {
        return share.isActionView &&
            share.uris.size == 1 &&
            share.mimeType.equals("application/pdf", ignoreCase = true)
    }

    fun matchingTools(
        share: IncomingShare,
        catalog: List<ToolDefinition> = ToolCatalog.tools
    ): List<ToolDefinition> {
        val isMultiple = share.uris.size > 1
        val mime = share.mimeType.lowercase()
        val ext = share.displayNames.firstOrNull()
            ?.substringAfterLast('.', "")
            ?.lowercase()
            .orEmpty()

        val specificMatches = mutableListOf<ToolDefinition>()
        val genericMatches = mutableListOf<ToolDefinition>()

        for (tool in catalog) {
            if (tool.acceptedMimeTypes.isEmpty()) continue
            if (isMultiple && !tool.supportsMultipleInputs) continue

            val score = matchScore(tool, mime, ext)
            when {
                score >= 2 -> specificMatches += tool
                score == 1 -> genericMatches += tool
            }
        }

        return specificMatches + genericMatches
    }

    private fun extractUris(intent: Intent): List<Uri> {
        val uris = LinkedHashSet<Uri>()
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                intent.data?.let { uris += it }
            }

            Intent.ACTION_SEND -> {
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?.let { uris += it }
                if (uris.isEmpty()) {
                    collectClipDataUris(intent, uris)
                }
            }

            Intent.ACTION_SEND_MULTIPLE -> {
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?.forEach { uris += it }
                if (uris.isEmpty()) {
                    collectClipDataUris(intent, uris)
                }
            }
        }
        return uris.toList()
    }

    private fun collectClipDataUris(intent: Intent, out: MutableSet<Uri>) {
        val clip = intent.clipData ?: return
        for (i in 0 until clip.itemCount) {
            clip.getItemAt(i).uri?.let { out += it }
        }
    }

    internal fun resolveMimeType(
        intentType: String?,
        firstUri: Uri,
        firstName: String,
        resolver: ContentResolver
    ): String {
        val raw = intentType?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != "*/*" }
            ?: runCatching { resolver.getType(firstUri) }.getOrNull()?.trim()?.lowercase()
                ?.takeIf { it.isNotEmpty() && it != "*/*" }
            ?: mimeFromExtension(firstName)
            ?: "*/*"

        // Refine generic text/plain or application/octet-stream using filename extension when helpful
        if (raw == "text/plain" || raw == "application/octet-stream") {
            val byExt = mimeFromExtension(firstName)
            if (byExt != null) return byExt
        }
        return raw
    }

    internal fun mimeFromExtension(fileName: String): String? {
        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "pdf" -> "application/pdf"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "heic", "heif" -> "image/heic"
            "txt" -> "text/plain"
            "md", "markdown" -> "text/markdown"
            "html", "htm" -> "text/html"
            "csv" -> "text/csv"
            "json" -> "application/json"
            "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            "zip" -> "application/zip"
            else -> null
        }
    }

    /**
     * Returns 2 for specific match, 1 for generic wildcard fallback (like Create ZIP), 0 for no match.
     */
    private fun matchScore(tool: ToolDefinition, mime: String, ext: String): Int {
        // Explicit extension/type rules for tools whose acceptedMimeTypes include "*/*" for SAF picker ergonomics
        when (tool.id) {
            ToolIds.CONV_TXT_PDF -> {
                return if (mime == "text/plain" || ext == "txt") 2 else 0
            }

            ToolIds.CONV_MD_PDF -> {
                return if (mime == "text/markdown" || ext == "md" || ext == "markdown") 2 else 0
            }

            ToolIds.CONV_HTML_PDF -> {
                return if (mime == "text/html" || ext == "html" || ext == "htm") 2 else 0
            }

            ToolIds.CONV_TABLE -> {
                val tabular = mime in setOf(
                    "text/csv",
                    "text/comma-separated-values",
                    "application/json",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                ) || ext in setOf("csv", "json", "xlsx")
                return if (tabular) 2 else 0
            }

            ToolIds.CONV_ZIP_EXTRACT -> {
                val isZip = mime == "application/zip" ||
                    mime == "application/x-zip-compressed" ||
                    ext == "zip"
                return if (isZip) 2 else 0
            }

            ToolIds.TEXT_DIFF -> {
                val ok = mime in setOf("text/plain", "text/markdown", "application/json", "text/csv", "application/pdf") ||
                    ext in setOf("txt", "md", "markdown", "json", "csv", "pdf")
                return if (ok) 2 else 0
            }

            ToolIds.TEXT_COUNTER -> {
                val ok = mime in setOf(
                    "text/plain",
                    "text/markdown",
                    "application/pdf",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                ) || ext in setOf("txt", "md", "markdown", "docx", "pdf")
                return if (ok) 2 else 0
            }

            ToolIds.CONV_ZIP_CREATE -> {
                return 1
            }
        }

        var best = 0
        for (accepted in tool.acceptedMimeTypes) {
            val pattern = accepted.lowercase()
            when {
                pattern == "*/*" -> best = maxOf(best, 1)
                pattern == mime -> best = maxOf(best, 2)
                pattern.endsWith("/*") -> {
                    val prefix = pattern.removeSuffix("*")
                    if (mime.startsWith(prefix)) {
                        best = maxOf(best, 2)
                    }
                }
            }
        }
        return best
    }
}
