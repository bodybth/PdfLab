package com.pdflab.app.engine.convert

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.text.HtmlCompat
import com.pdflab.app.engine.pdf.PdfPageSize
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import java.io.File
import kotlin.math.roundToInt

data class DocumentPdfOptions(
    val pageSize: PdfPageSize = PdfPageSize.A4,
    val fontSizePt: Int = 12,
    val marginPt: Int = 44
)

/**
 * 100% offline TXT, Markdown, and self-contained HTML -> paginated vector PDF engine.
 * Uses Android PdfDocument + StaticLayout so Latin and Arabic RTL shape cleanly
 * with zero network access.
 */
object DocumentToPdfEngine {

    private val mdExtensions = listOf(TablesExtension.create())
    private val mdParser: Parser = Parser.builder().extensions(mdExtensions).build()
    private val htmlRenderer: HtmlRenderer = HtmlRenderer.builder().extensions(mdExtensions).build()

    fun markdownToHtml(markdown: String): String {
        val doc = mdParser.parse(markdown)
        return htmlRenderer.render(doc)
    }

    suspend fun txtToPdf(
        inputTxt: File,
        options: DocumentPdfOptions = DocumentPdfOptions(),
        typeface: Typeface? = null,
        outputPdf: File,
        onProgress: (Float) -> Unit = {}
    ): Int {
        currentCoroutineContext().ensureActive()
        val text = inputTxt.readText(Charsets.UTF_8)
        return renderCharSequenceToPdf(
            content = text,
            options = options,
            typeface = typeface,
            outputPdf = outputPdf,
            onProgress = onProgress
        )
    }

    suspend fun markdownToPdf(
        inputMd: File,
        options: DocumentPdfOptions = DocumentPdfOptions(),
        typeface: Typeface? = null,
        outputPdf: File,
        onProgress: (Float) -> Unit = {}
    ): Int {
        currentCoroutineContext().ensureActive()
        val md = inputMd.readText(Charsets.UTF_8)
        val html = markdownToHtml(md)
        return renderHtmlStringToPdf(html, options, typeface, outputPdf, onProgress)
    }

    suspend fun htmlToPdf(
        inputHtml: File,
        options: DocumentPdfOptions = DocumentPdfOptions(),
        typeface: Typeface? = null,
        outputPdf: File,
        onProgress: (Float) -> Unit = {}
    ): Int {
        currentCoroutineContext().ensureActive()
        val html = inputHtml.readText(Charsets.UTF_8)
        return renderHtmlStringToPdf(html, options, typeface, outputPdf, onProgress)
    }

    internal suspend fun renderHtmlStringToPdf(
        rawHtml: String,
        options: DocumentPdfOptions,
        typeface: Typeface?,
        outputPdf: File,
        onProgress: (Float) -> Unit
    ): Int {
        // Strip script/style blocks and never fetch remote resources
        val sanitized = rawHtml
            .replace(Regex("(?is)<script[^>]*>.*?</script>"), "")
            .replace(Regex("(?is)<style[^>]*>.*?</style>"), "")
            .replace(Regex("(?i)<img[^>]*>"), "")
        val spanned = HtmlCompat.fromHtml(sanitized, HtmlCompat.FROM_HTML_MODE_LEGACY)
        val trimmed = SpannableStringBuilder(spanned).trim()
        return renderCharSequenceToPdf(
            content = if (trimmed.isEmpty()) " " else trimmed,
            options = options,
            typeface = typeface,
            outputPdf = outputPdf,
            onProgress = onProgress
        )
    }

    private suspend fun renderCharSequenceToPdf(
        content: CharSequence,
        options: DocumentPdfOptions,
        typeface: Typeface?,
        outputPdf: File,
        onProgress: (Float) -> Unit
    ): Int {
        val pageWidth = when (options.pageSize) {
            PdfPageSize.LETTER -> 612
            else -> 595 // A4 in 72pt units
        }
        val pageHeight = when (options.pageSize) {
            PdfPageSize.LETTER -> 792
            else -> 842
        }
        val margin = options.marginPt.coerceIn(20, 96)
        val contentWidth = (pageWidth - margin * 2).coerceAtLeast(100)
        val contentHeight = (pageHeight - margin * 2).coerceAtLeast(100)

        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 36, 33)
            textSize = options.fontSizePt.coerceIn(8, 28).toFloat()
            if (typeface != null) this.typeface = typeface
        }

        val textToDraw = if (content.isEmpty()) " " else content
        val layout = StaticLayout.Builder
            .obtain(textToDraw, 0, textToDraw.length, paint, contentWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(4f, 1.18f)
            .setIncludePad(true)
            .build()

        val totalLines = layout.lineCount.coerceAtLeast(1)
        val pageSlices = mutableListOf<Pair<Int, Int>>()
        var lineStart = 0
        while (lineStart < totalLines) {
            val pageTopY = layout.getLineTop(lineStart)
            var lineEnd = lineStart
            while (lineEnd < totalLines) {
                val bottomY = layout.getLineBottom(lineEnd)
                if (bottomY - pageTopY > contentHeight && lineEnd > lineStart) break
                lineEnd++
            }
            val sliceHeight = (layout.getLineBottom(lineEnd - 1) - pageTopY).coerceAtLeast(1)
            pageSlices += pageTopY to sliceHeight.coerceAtMost(contentHeight)
            lineStart = lineEnd
        }

        // Primary path: Android native Skia vector PdfDocument (selectable Latin + Arabic RTL text)
        val nativeOk = runCatching {
            val pdfDocument = PdfDocument()
            try {
                pageSlices.forEachIndexed { idx, (topY, sliceH) ->
                    currentCoroutineContext().ensureActive()
                    val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, idx + 1).create()
                    val page = pdfDocument.startPage(pageInfo)
                    val canvas = page.canvas
                    canvas.drawColor(Color.WHITE)
                    canvas.save()
                    canvas.translate(margin.toFloat(), margin.toFloat())
                    canvas.clipRect(0, 0, contentWidth, sliceH)
                    canvas.translate(0f, -topY.toFloat())
                    layout.draw(canvas)
                    canvas.restore()
                    pdfDocument.finishPage(page)
                    onProgress(((idx + 1).toFloat() / pageSlices.size.toFloat()) * 0.9f)
                }
                outputPdf.outputStream().use { out -> pdfDocument.writeTo(out) }
            } finally {
                pdfDocument.close()
            }
            outputPdf.exists() && outputPdf.length() > 100L
        }.getOrDefault(false)

        if (!nativeOk) {
            // Fallback path (e.g. headless JVM/Robolectric): render each paginated slice via PDFBox
            val scale = 2f
            com.tom_roush.pdfbox.pdmodel.PDDocument(
                com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly()
            ).use { doc ->
                val rect = com.tom_roush.pdfbox.pdmodel.common.PDRectangle(
                    pageWidth.toFloat(),
                    pageHeight.toFloat()
                )
                pageSlices.forEachIndexed { idx, (topY, sliceH) ->
                    currentCoroutineContext().ensureActive()
                    val bmp = android.graphics.Bitmap.createBitmap(
                        (pageWidth * scale).roundToInt(),
                        (pageHeight * scale).roundToInt(),
                        android.graphics.Bitmap.Config.ARGB_8888
                    )
                    try {
                        val canvas = android.graphics.Canvas(bmp)
                        canvas.drawColor(Color.WHITE)
                        canvas.scale(scale, scale)
                        canvas.translate(margin.toFloat(), margin.toFloat())
                        canvas.clipRect(0, 0, contentWidth, sliceH)
                        canvas.translate(0f, -topY.toFloat())
                        layout.draw(canvas)

                        val page = com.tom_roush.pdfbox.pdmodel.PDPage(rect)
                        doc.addPage(page)
                        val xObj = com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
                            .createFromImage(doc, bmp, 0.9f)
                        com.tom_roush.pdfbox.pdmodel.PDPageContentStream(doc, page).use { cs ->
                            cs.drawImage(xObj, 0f, 0f, rect.width, rect.height)
                        }
                    } finally {
                        bmp.recycle()
                    }
                    onProgress(((idx + 1).toFloat() / pageSlices.size.toFloat()) * 0.9f)
                }
                doc.save(outputPdf)
            }
        }

        onProgress(1f)
        return pageSlices.size
    }
}
