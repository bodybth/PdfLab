package com.pdflab.app.engine.convert

import android.util.Xml
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.apache.commons.csv.CSVFormat
import org.apache.commons.csv.CSVParser
import org.apache.commons.csv.CSVPrinter
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

enum class TableFormat(val extension: String, val mimeType: String) {
    CSV("csv", "text/csv"),
    JSON("json", "application/json"),
    XLSX("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
}

data class TabularData(
    val headers: List<String>,
    val rows: List<List<String>>
)

data class TabularConversionResult(
    val rowCount: Int,
    val columnCount: Int
)

/**
 * 100% offline CSV <-> JSON <-> XLSX converter.
 * Uses Apache Commons CSV (Apache-2.0), standard JSON, and a lightweight
 * streaming OOXML (.xlsx) reader/writer over java.util.zip + XmlPullParser.
 */
object TabularConvertEngine {

    fun detectFormat(fileName: String): TableFormat {
        return when (fileName.substringAfterLast('.', "").lowercase()) {
            "json" -> TableFormat.JSON
            "xlsx" -> TableFormat.XLSX
            else -> TableFormat.CSV
        }
    }

    suspend fun convert(
        input: File,
        sourceFormat: TableFormat,
        targetFormat: TableFormat,
        csvDelimiter: Char = ',',
        output: File,
        onProgress: (Float) -> Unit = {}
    ): TabularConversionResult {
        currentCoroutineContext().ensureActive()
        onProgress(0.15f)
        val table = when (sourceFormat) {
            TableFormat.CSV -> readCsv(input, csvDelimiter)
            TableFormat.JSON -> readJson(input)
            TableFormat.XLSX -> readXlsx(input)
        }
        currentCoroutineContext().ensureActive()
        onProgress(0.55f)
        when (targetFormat) {
            TableFormat.CSV -> writeCsv(table, csvDelimiter, output)
            TableFormat.JSON -> writeJson(table, output)
            TableFormat.XLSX -> writeXlsx(table, output)
        }
        onProgress(1f)
        return TabularConversionResult(
            rowCount = table.rows.size,
            columnCount = table.headers.size
        )
    }

    suspend fun readCsv(file: File, delimiter: Char = ','): TabularData {
        val format = CSVFormat.DEFAULT.builder()
            .setDelimiter(delimiter)
            .setIgnoreEmptyLines(true)
            .get()
        val allRows = mutableListOf<List<String>>()
        file.bufferedReader(Charsets.UTF_8).use { reader ->
            CSVParser.parse(reader, format).use { parser ->
                for (record in parser) {
                    currentCoroutineContext().ensureActive()
                    val row = ArrayList<String>(record.size())
                    for (i in 0 until record.size()) {
                        row.add(record.get(i).orEmpty())
                    }
                    allRows.add(row)
                }
            }
        }
        return normalizeRows(allRows)
    }

    suspend fun writeCsv(table: TabularData, delimiter: Char = ',', output: File) {
        val format = CSVFormat.DEFAULT.builder()
            .setDelimiter(delimiter)
            .get()
        output.bufferedWriter(Charsets.UTF_8).use { writer ->
            CSVPrinter(writer, format).use { printer ->
                if (table.headers.isNotEmpty()) {
                    printer.printRecord(table.headers)
                }
                for (row in table.rows) {
                    currentCoroutineContext().ensureActive()
                    printer.printRecord(row)
                }
            }
        }
    }

    suspend fun readJson(file: File): TabularData {
        val text = file.readText(Charsets.UTF_8).trim()
        require(text.isNotEmpty()) { "JSON file is empty" }
        val array = if (text.startsWith("[")) {
            JSONArray(text)
        } else {
            JSONArray().put(JSONObject(text))
        }
        if (array.length() == 0) return TabularData(emptyList(), emptyList())

        val first = array.get(0)
        if (first is JSONObject) {
            val headerSet = LinkedHashSet<String>()
            for (i in 0 until array.length()) {
                currentCoroutineContext().ensureActive()
                val obj = array.optJSONObject(i) ?: continue
                val keys = obj.keys()
                while (keys.hasNext()) headerSet.add(keys.next())
            }
            val headers = headerSet.toList()
            val rows = ArrayList<List<String>>(array.length())
            for (i in 0 until array.length()) {
                currentCoroutineContext().ensureActive()
                val obj = array.optJSONObject(i) ?: continue
                rows.add(headers.map { key ->
                    if (obj.isNull(key)) "" else obj.opt(key)?.toString().orEmpty()
                })
            }
            return TabularData(headers, rows)
        } else {
            val allRows = ArrayList<List<String>>(array.length())
            for (i in 0 until array.length()) {
                currentCoroutineContext().ensureActive()
                val inner = array.optJSONArray(i) ?: continue
                val row = ArrayList<String>(inner.length())
                for (c in 0 until inner.length()) {
                    row.add(if (inner.isNull(c)) "" else inner.opt(c)?.toString().orEmpty())
                }
                allRows.add(row)
            }
            return normalizeRows(allRows)
        }
    }

    suspend fun writeJson(table: TabularData, output: File) {
        val root = JSONArray()
        for (row in table.rows) {
            currentCoroutineContext().ensureActive()
            val obj = JSONObject()
            table.headers.forEachIndexed { idx, header ->
                val value = row.getOrElse(idx) { "" }
                val num = value.toLongOrNull() ?: value.toDoubleOrNull()
                when {
                    value.equals("true", ignoreCase = true) -> obj.put(header, true)
                    value.equals("false", ignoreCase = true) -> obj.put(header, false)
                    num != null && value.isNotBlank() && !value.startsWith("0") -> obj.put(header, num)
                    else -> obj.put(header, value)
                }
            }
            root.put(obj)
        }
        output.writeText(root.toString(2), Charsets.UTF_8)
    }

    suspend fun readXlsx(file: File): TabularData {
        ZipFile(file).use { zip ->
            val sharedStrings = zip.getEntry("xl/sharedStrings.xml")?.let { entry ->
                zip.getInputStream(entry).use { parseSharedStrings(it) }
            }.orEmpty()

            val sheetEntry = zip.getEntry("xl/worksheets/sheet1.xml")
                ?: zip.entries().asSequence().firstOrNull {
                    it.name.startsWith("xl/worksheets/sheet") && it.name.endsWith(".xml")
                }
                ?: error("No worksheet found in XLSX archive")

            val allRows = zip.getInputStream(sheetEntry).use { parseSheetRows(it, sharedStrings) }
            return normalizeRows(allRows)
        }
    }

    suspend fun writeXlsx(table: TabularData, output: File) {
        ZipOutputStream(BufferedOutputStream(FileOutputStream(output))).use { zos ->
            writeZipText(
                zos,
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
</Types>"""
            )
            writeZipText(
                zos,
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""
            )
            writeZipText(
                zos,
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
    <sheet name="Sheet1" sheetId="1" r:id="rId1"/>
  </sheets>
</workbook>"""
            )
            writeZipText(
                zos,
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
</Relationships>"""
            )

            // Stream worksheet rows directly to the ZipOutputStream (constant memory)
            zos.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            val writer = zos.bufferedWriter(Charsets.UTF_8)
            writer.write("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            writer.write("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
            var rowNum = 1
            if (table.headers.isNotEmpty()) {
                writeXlsxRow(writer, rowNum++, table.headers)
            }
            for (row in table.rows) {
                currentCoroutineContext().ensureActive()
                writeXlsxRow(writer, rowNum++, row)
            }
            writer.write("</sheetData></worksheet>")
            writer.flush()
            zos.closeEntry()
        }
    }

    private fun writeXlsxRow(writer: java.io.Writer, rowNumber: Int, cells: List<String>) {
        writer.write("""<row r="$rowNumber">""")
        cells.forEachIndexed { colIdx, raw ->
            val ref = "${columnIndexToLetters(colIdx)}$rowNumber"
            val numeric = raw.toDoubleOrNull()
            if (numeric != null && raw.isNotBlank() && raw.matches(Regex("-?(0|[1-9]\\d*)(\\.\\d+)?"))) {
                writer.write("""<c r="$ref"><v>$raw</v></c>""")
            } else {
                writer.write("""<c r="$ref" t="inlineStr"><is><t xml:space="preserve">${escapeXml(raw)}</t></is></c>""")
            }
        }
        writer.write("</row>")
    }

    private fun parseSharedStrings(input: InputStream): List<String> {
        val list = mutableListOf<String>()
        val parser = Xml.newPullParser()
        parser.setInput(input, "UTF-8")
        var inSi = false
        val current = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "si" -> {
                            inSi = true
                            current.clear()
                        }

                        "t" -> if (inSi) {
                            current.append(parser.nextText())
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    if (parser.name == "si") {
                        inSi = false
                        list.add(current.toString())
                    }
                }
            }
            event = parser.next()
        }
        return list
    }

    private suspend fun parseSheetRows(input: InputStream, sharedStrings: List<String>): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val parser = Xml.newPullParser()
        parser.setInput(input, "UTF-8")
        var currentRow: MutableList<String>? = null
        var cellType: String? = null
        var cellColIndex = 0
        var event = parser.eventType

        while (event != XmlPullParser.END_DOCUMENT) {
            currentCoroutineContext().ensureActive()
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "row" -> {
                            currentRow = mutableListOf()
                            cellColIndex = 0
                        }

                        "c" -> {
                            cellType = parser.getAttributeValue(null, "t")
                            val ref = parser.getAttributeValue(null, "r")
                            if (ref != null) {
                                cellColIndex = cellRefToColIndex(ref)
                            }
                        }

                        "v" -> {
                            val raw = parser.nextText()
                            val value = when (cellType) {
                                "s" -> raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) }.orEmpty()
                                "b" -> if (raw == "1") "true" else "false"
                                else -> raw
                            }
                            currentRow?.let { putAt(it, cellColIndex, value) }
                            cellColIndex++
                        }

                        "t" -> {
                            if (cellType == "inlineStr") {
                                val value = parser.nextText()
                                currentRow?.let { putAt(it, cellColIndex, value) }
                                cellColIndex++
                            }
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    if (parser.name == "row" && currentRow != null) {
                        if (currentRow.any { it.isNotEmpty() }) {
                            rows.add(currentRow)
                        }
                        currentRow = null
                    }
                }
            }
            event = parser.next()
        }
        return rows
    }

    private fun putAt(row: MutableList<String>, col: Int, value: String) {
        while (row.size <= col) row.add("")
        row[col] = value
    }

    private fun normalizeRows(allRows: List<List<String>>): TabularData {
        if (allRows.isEmpty()) return TabularData(emptyList(), emptyList())
        val width = allRows.maxOf { it.size }.coerceAtLeast(1)
        val rawHeader = allRows.first()
        val headers = List(width) { idx ->
            rawHeader.getOrElse(idx) { "" }.ifBlank { "col_${idx + 1}" }
        }
        val dataRows = allRows.drop(1).map { row ->
            List(width) { idx -> row.getOrElse(idx) { "" } }
        }
        return TabularData(headers, dataRows)
    }

    private fun writeZipText(zos: ZipOutputStream, path: String, content: String) {
        zos.putNextEntry(ZipEntry(path))
        zos.write(content.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
    }

    internal fun columnIndexToLetters(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n >= 0) {
            sb.append(('A'.code + (n % 26)).toChar())
            n = n / 26 - 1
        }
        return sb.reverse().toString()
    }

    internal fun cellRefToColIndex(ref: String): Int {
        var col = 0
        for (ch in ref) {
            if (ch in 'A'..'Z') {
                col = col * 26 + (ch - 'A' + 1)
            } else if (ch in 'a'..'z') {
                col = col * 26 + (ch - 'a' + 1)
            } else {
                break
            }
        }
        return (col - 1).coerceAtLeast(0)
    }

    private fun escapeXml(s: String): String = buildString(s.length) {
        for (ch in s) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }
}
