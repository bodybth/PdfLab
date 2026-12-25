package com.pdflab.app.engine.convert

import com.pdflab.app.engine.pdf.PdfCoreEngine
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

// ─────────────────────────────────────────────────────────────────────────────
// 1. Text Diff Checker (Pure Kotlin LCS Line-by-Line Diff)
// ─────────────────────────────────────────────────────────────────────────────

enum class DiffLineType {
    UNCHANGED,
    ADDED,
    REMOVED
}

data class DiffLine(
    val type: DiffLineType,
    val text: String,
    val oldLineNumber: Int?,
    val newLineNumber: Int?
)

data class DiffOptions(
    val ignoreWhitespace: Boolean = false,
    val caseInsensitive: Boolean = false
)

data class TextDiffResult(
    val lines: List<DiffLine>,
    val addedCount: Int,
    val removedCount: Int,
    val unchangedCount: Int
) {
    fun toUnifiedText(): String = buildString {
        for (line in lines) {
            val prefix = when (line.type) {
                DiffLineType.ADDED -> "+ "
                DiffLineType.REMOVED -> "- "
                DiffLineType.UNCHANGED -> "  "
            }
            append(prefix).append(line.text).append('\n')
        }
    }.trimEnd('\n')
}

object TextDiffEngine {

    private const val MAX_LCS_CELLS = 2_500_000

    fun diff(
        original: String,
        modified: String,
        options: DiffOptions = DiffOptions()
    ): TextDiffResult {
        val aLines = splitLines(original)
        val bLines = splitLines(modified)

        val aNorm = aLines.map { normalize(it, options) }
        val bNorm = bLines.map { normalize(it, options) }

        // Trim common prefix and suffix first so huge files with small edits stay O(N)
        var prefix = 0
        val minLen = min(aLines.size, bLines.size)
        while (prefix < minLen && aNorm[prefix] == bNorm[prefix]) {
            prefix++
        }

        var suffix = 0
        while (
            suffix < (minLen - prefix) &&
            aNorm[aLines.size - 1 - suffix] == bNorm[bLines.size - 1 - suffix]
        ) {
            suffix++
        }

        val out = mutableListOf<DiffLine>()
        for (i in 0 until prefix) {
            out += DiffLine(DiffLineType.UNCHANGED, aLines[i], oldLineNumber = i + 1, newLineNumber = i + 1)
        }

        val aMidStart = prefix
        val aMidEnd = aLines.size - suffix
        val bMidStart = prefix
        val bMidEnd = bLines.size - suffix

        val m = aMidEnd - aMidStart
        val n = bMidEnd - bMidStart

        if (m == 0) {
            for (j in bMidStart until bMidEnd) {
                out += DiffLine(DiffLineType.ADDED, bLines[j], oldLineNumber = null, newLineNumber = j + 1)
            }
        } else if (n == 0) {
            for (i in aMidStart until aMidEnd) {
                out += DiffLine(DiffLineType.REMOVED, aLines[i], oldLineNumber = i + 1, newLineNumber = null)
            }
        } else if (m.toLong() * n.toLong() <= MAX_LCS_CELLS) {
            computeLcsMiddle(aLines, bLines, aNorm, bNorm, aMidStart, aMidEnd, bMidStart, bMidEnd, out)
        } else {
            computeGreedyWindowMiddle(aLines, bLines, aNorm, bNorm, aMidStart, aMidEnd, bMidStart, bMidEnd, out)
        }

        for (k in 0 until suffix) {
            val ai = aLines.size - suffix + k
            val bi = bLines.size - suffix + k
            out += DiffLine(DiffLineType.UNCHANGED, aLines[ai], oldLineNumber = ai + 1, newLineNumber = bi + 1)
        }

        var added = 0
        var removed = 0
        var unchanged = 0
        for (line in out) {
            when (line.type) {
                DiffLineType.ADDED -> added++
                DiffLineType.REMOVED -> removed++
                DiffLineType.UNCHANGED -> unchanged++
            }
        }
        return TextDiffResult(
            lines = out,
            addedCount = added,
            removedCount = removed,
            unchangedCount = unchanged
        )
    }

    private fun computeLcsMiddle(
        aLines: List<String>,
        bLines: List<String>,
        aNorm: List<String>,
        bNorm: List<String>,
        aStart: Int,
        aEnd: Int,
        bStart: Int,
        bEnd: Int,
        out: MutableList<DiffLine>
    ) {
        val m = aEnd - aStart
        val n = bEnd - bStart
        val stride = n + 1
        val dp = IntArray((m + 1) * stride)

        for (i in m - 1 downTo 0) {
            val rowOff = i * stride
            val nextRowOff = (i + 1) * stride
            val aKey = aNorm[aStart + i]
            for (j in n - 1 downTo 0) {
                dp[rowOff + j] = if (aKey == bNorm[bStart + j]) {
                    dp[nextRowOff + j + 1] + 1
                } else {
                    max(dp[nextRowOff + j], dp[rowOff + j + 1])
                }
            }
        }

        var i = 0
        var j = 0
        while (i < m && j < n) {
            if (aNorm[aStart + i] == bNorm[bStart + j]) {
                out += DiffLine(
                    type = DiffLineType.UNCHANGED,
                    text = aLines[aStart + i],
                    oldLineNumber = aStart + i + 1,
                    newLineNumber = bStart + j + 1
                )
                i++
                j++
            } else if (dp[(i + 1) * stride + j] >= dp[i * stride + (j + 1)]) {
                out += DiffLine(
                    type = DiffLineType.REMOVED,
                    text = aLines[aStart + i],
                    oldLineNumber = aStart + i + 1,
                    newLineNumber = null
                )
                i++
            } else {
                out += DiffLine(
                    type = DiffLineType.ADDED,
                    text = bLines[bStart + j],
                    oldLineNumber = null,
                    newLineNumber = bStart + j + 1
                )
                j++
            }
        }
        while (i < m) {
            out += DiffLine(DiffLineType.REMOVED, aLines[aStart + i], oldLineNumber = aStart + i + 1, newLineNumber = null)
            i++
        }
        while (j < n) {
            out += DiffLine(DiffLineType.ADDED, bLines[bStart + j], oldLineNumber = null, newLineNumber = bStart + j + 1)
            j++
        }
    }

    private fun computeGreedyWindowMiddle(
        aLines: List<String>,
        bLines: List<String>,
        aNorm: List<String>,
        bNorm: List<String>,
        aStart: Int,
        aEnd: Int,
        bStart: Int,
        bEnd: Int,
        out: MutableList<DiffLine>
    ) {
        var i = aStart
        var j = bStart
        val lookahead = 32
        while (i < aEnd && j < bEnd) {
            if (aNorm[i] == bNorm[j]) {
                out += DiffLine(DiffLineType.UNCHANGED, aLines[i], i + 1, j + 1)
                i++
                j++
            } else {
                val foundInB = ((j + 1) until min(bEnd, j + lookahead)).firstOrNull { aNorm[i] == bNorm[it] }
                val foundInA = ((i + 1) until min(aEnd, i + lookahead)).firstOrNull { aNorm[it] == bNorm[j] }
                when {
                    foundInB != null && (foundInA == null || (foundInB - j) <= (foundInA - i)) -> {
                        while (j < foundInB) {
                            out += DiffLine(DiffLineType.ADDED, bLines[j], null, j + 1)
                            j++
                        }
                    }

                    foundInA != null -> {
                        while (i < foundInA) {
                            out += DiffLine(DiffLineType.REMOVED, aLines[i], i + 1, null)
                            i++
                        }
                    }

                    else -> {
                        out += DiffLine(DiffLineType.REMOVED, aLines[i], i + 1, null)
                        out += DiffLine(DiffLineType.ADDED, bLines[j], null, j + 1)
                        i++
                        j++
                    }
                }
            }
        }
        while (i < aEnd) {
            out += DiffLine(DiffLineType.REMOVED, aLines[i], i + 1, null)
            i++
        }
        while (j < bEnd) {
            out += DiffLine(DiffLineType.ADDED, bLines[j], null, j + 1)
            j++
        }
    }

    private fun splitLines(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        return text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    }

    private fun normalize(line: String, options: DiffOptions): String {
        var s = line
        if (options.ignoreWhitespace) {
            s = s.trim().replace(Regex("\\s+"), " ")
        }
        if (options.caseInsensitive) {
            s = s.lowercase(Locale.ROOT)
        }
        return s
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 2. Word & Character Counter + Offline Text Import (.txt/.md/.json/.csv/.docx/.pdf)
// ─────────────────────────────────────────────────────────────────────────────

data class TextStats(
    val words: Int,
    val charsWithSpaces: Int,
    val charsNoSpaces: Int,
    val sentences: Int,
    val paragraphs: Int,
    val lines: Int,
    val readingTimeSeconds: Int,
    val speakingTimeSeconds: Int,
    val topWords: List<Pair<String, Int>>
)

object TextCounterEngine {

    // Tokenizes Unicode letters (including Arabic + combining diacritics) and digits cleanly
    private val WORD_REGEX = Regex("""[\p{L}\p{M}\p{N}]+(?:['’\-][\p{L}\p{M}\p{N}]+)*""")
    private val SENTENCE_SPLIT_REGEX = Regex("""[.!?؟؛]+(?:\s+|$)""")
    private val PARAGRAPH_SPLIT_REGEX = Regex("""\n\s*\n+""")

    fun analyze(text: String): TextStats {
        if (text.isEmpty()) {
            return TextStats(
                words = 0,
                charsWithSpaces = 0,
                charsNoSpaces = 0,
                sentences = 0,
                paragraphs = 0,
                lines = 0,
                readingTimeSeconds = 0,
                speakingTimeSeconds = 0,
                topWords = emptyList()
            )
        }

        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        val charsWithSpaces = normalized.length
        val charsNoSpaces = normalized.count { !it.isWhitespace() }
        val lines = normalized.split('\n').size

        val paragraphs = normalized
            .trim()
            .takeIf { it.isNotEmpty() }
            ?.split(PARAGRAPH_SPLIT_REGEX)
            ?.count { it.isNotBlank() }
            ?: 0

        val wordMatches = WORD_REGEX.findAll(normalized).map { it.value }.toList()
        val wordCount = wordMatches.size

        val trimmed = normalized.trim()
        val sentences = if (trimmed.isEmpty()) {
            0
        } else {
            val segments = trimmed.split(SENTENCE_SPLIT_REGEX).count { seg ->
                WORD_REGEX.containsMatchIn(seg)
            }
            max(segments, if (wordCount > 0) 1 else 0)
        }

        val readingSec = if (wordCount == 0) 0 else ceil(wordCount * 60.0 / 200.0).toInt()
        val speakingSec = if (wordCount == 0) 0 else ceil(wordCount * 60.0 / 130.0).toInt()

        val freq = LinkedHashMap<String, Int>()
        for (raw in wordMatches) {
            val key = raw.lowercase(Locale.ROOT)
            if (key.length < 2) continue
            freq[key] = (freq[key] ?: 0) + 1
        }
        val topWords = freq.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(10)
            .map { it.key to it.value }

        return TextStats(
            words = wordCount,
            charsWithSpaces = charsWithSpaces,
            charsNoSpaces = charsNoSpaces,
            sentences = sentences,
            paragraphs = paragraphs,
            lines = lines,
            readingTimeSeconds = readingSec,
            speakingTimeSeconds = speakingSec,
            topWords = topWords
        )
    }

    /**
     * Extracts plain UTF-8 text offline from .txt, .md, .json, .csv, .pdf, or .docx files.
     */
    suspend fun extractTextFromFile(file: File, displayName: String = file.name): String {
        currentCoroutineContext().ensureActive()
        val ext = displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (ext) {
            "pdf" -> PdfCoreEngine.extractPagesText(file)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n\n")

            "docx" -> extractDocxText(file)
            else -> file.readText(Charsets.UTF_8)
        }
    }

    /**
     * Pure Kotlin offline DOCX text reader (parses `word/document.xml` from the OOXML ZIP).
     */
    fun extractDocxText(file: File): String {
        ZipInputStream(FileInputStream(file)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (entry.name.equals("word/document.xml", ignoreCase = true)) {
                    val xmlBytes = zis.readBytes()
                    return parseDocxDocumentXml(xmlBytes.toString(Charsets.UTF_8))
                }
                entry = zis.nextEntry
            }
        }
        error("Could not find word/document.xml in DOCX file")
    }

    internal fun parseDocxDocumentXml(xml: String): String {
        val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = true }
        val parser = factory.newPullParser()
        parser.setInput(xml.reader())

        val sb = StringBuilder()
        var eventType = parser.eventType
        var inTextNode = false
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "t" -> inTextNode = true
                        "tab" -> sb.append('\t')
                        "br", "cr" -> sb.append('\n')
                    }
                }

                XmlPullParser.TEXT -> {
                    if (inTextNode) {
                        sb.append(parser.text.orEmpty())
                    }
                }

                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "t" -> inTextNode = false
                        "p" -> {
                            if (sb.isNotEmpty() && !sb.endsWith("\n")) {
                                sb.append('\n')
                            }
                        }
                    }
                }
            }
            eventType = parser.next()
        }
        return sb.toString().trimEnd('\n')
    }
}
