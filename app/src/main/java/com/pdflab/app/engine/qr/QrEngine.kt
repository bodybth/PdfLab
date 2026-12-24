package com.pdflab.app.engine.qr

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

enum class QrOutputFormat(
    val label: String,
    val extension: String,
    val mimeType: String
) {
    PNG("PNG", "png", "image/png"),
    SVG("SVG", "svg", "image/svg+xml")
}

enum class QrErrorCorrection(
    val label: String,
    val level: ErrorCorrectionLevel
) {
    M("M (15%)", ErrorCorrectionLevel.M),
    Q("Q (25%)", ErrorCorrectionLevel.Q),
    H("H (30%)", ErrorCorrectionLevel.H)
}

/**
 * 100% offline QR code generator (PNG & SVG) and decoder (Bitmap & CameraX YUV frames)
 * backed by ZXing core (Apache-2.0).
 */
object QrEngine {

    /**
     * Formats a standard Wi-Fi QR payload (`WIFI:T:<sec>;S:<ssid>;P:<pass>;H:<hidden>;;`),
     * escaping special characters (`\`, `;`, `,`, `:`).
     */
    fun buildWifiPayload(
        ssid: String,
        password: String,
        security: String = "WPA",
        hidden: Boolean = false
    ): String {
        val sec = when (security.uppercase()) {
            "WPA", "WPA2", "WPA3" -> "WPA"
            "WEP" -> "WEP"
            else -> "nopass"
        }
        val escapedSsid = escapeWifiField(ssid.trim())
        val escapedPass = escapeWifiField(password)
        return buildString {
            append("WIFI:T:")
            append(sec)
            append(";S:")
            append(escapedSsid)
            if (sec != "nopass") {
                append(";P:")
                append(escapedPass)
            }
            if (hidden) {
                append(";H:true")
            }
            append(";;")
        }
    }

    private fun escapeWifiField(value: String): String {
        val sb = StringBuilder(value.length)
        for (ch in value) {
            if (ch == '\\' || ch == ';' || ch == ',' || ch == ':') {
                sb.append('\\')
            }
            sb.append(ch)
        }
        return sb.toString()
    }

    fun generateQrBitmap(
        content: String,
        sizePx: Int = 1024,
        marginModules: Int = 2,
        errorCorrection: QrErrorCorrection = QrErrorCorrection.M,
        foregroundColor: Int = Color.BLACK,
        backgroundColor: Int = Color.WHITE
    ): Bitmap {
        val text = content.trim()
        require(text.isNotEmpty()) { "QR content cannot be empty" }
        val targetSize = sizePx.coerceIn(128, 4096)

        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to errorCorrection.level,
            EncodeHintType.MARGIN to marginModules.coerceIn(0, 8)
        )
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, targetSize, targetSize, hints)
        val w = matrix.width
        val h = matrix.height
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            val rowOffset = y * w
            for (x in 0 until w) {
                pixels[rowOffset + x] = if (matrix.get(x, y)) foregroundColor else backgroundColor
            }
        }
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }

    fun generateQrPng(
        content: String,
        outputFile: File,
        sizePx: Int = 1024,
        errorCorrection: QrErrorCorrection = QrErrorCorrection.M
    ): File {
        val bitmap = generateQrBitmap(
            content = content,
            sizePx = sizePx,
            errorCorrection = errorCorrection
        )
        try {
            outputFile.parentFile?.mkdirs()
            outputFile.outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        } finally {
            bitmap.recycle()
        }
        return outputFile
    }

    fun generateQrSvg(
        content: String,
        outputFile: File,
        sizePx: Int = 512,
        marginModules: Int = 2,
        errorCorrection: QrErrorCorrection = QrErrorCorrection.M
    ): File {
        val text = content.trim()
        require(text.isNotEmpty()) { "QR content cannot be empty" }
        val targetSize = sizePx.coerceIn(128, 4096)

        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.ERROR_CORRECTION to errorCorrection.level,
            EncodeHintType.MARGIN to marginModules.coerceIn(0, 8)
        )
        // Encoding at 0x0 yields the exact minimal 1-unit-per-module QR matrix
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, hints)
        val mw = matrix.width
        val mh = matrix.height

        val svg = buildString {
            append("""<?xml version="1.0" encoding="UTF-8"?>""")
            append('\n')
            append("""<svg xmlns="http://www.w3.org/2000/svg" width="$targetSize" height="$targetSize" viewBox="0 0 $mw $mh" shape-rendering="crispEdges">""")
            append('\n')
            append("""  <rect width="100%" height="100%" fill="#FFFFFF"/>""")
            append('\n')
            append("""  <path fill="#000000" d="""")
            for (y in 0 until mh) {
                var x = 0
                while (x < mw) {
                    if (matrix.get(x, y)) {
                        val start = x
                        while (x < mw && matrix.get(x, y)) x++
                        val runLen = x - start
                        append("M$start,${y}h${runLen}v1h-${runLen}z")
                    } else {
                        x++
                    }
                }
            }
            append(""""/>""")
            append('\n')
            append("</svg>\n")
        }

        outputFile.parentFile?.mkdirs()
        outputFile.writeText(svg, Charsets.UTF_8)
        return outputFile
    }

    fun decodeQrFromBitmap(bitmap: Bitmap): String? {
        val maxDim = max(bitmap.width, bitmap.height)
        val working = if (maxDim > 1600) {
            val scale = 1600f / maxDim
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).roundToInt().coerceAtLeast(1),
                (bitmap.height * scale).roundToInt().coerceAtLeast(1),
                true
            )
        } else if (bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            bitmap
        }

        return try {
            val w = working.width
            val h = working.height
            val pixels = IntArray(w * h)
            working.getPixels(pixels, 0, w, 0, 0, w, h)
            val source = RGBLuminanceSource(w, h, pixels)
            decodeLuminanceSource(source)
        } finally {
            if (working !== bitmap && !working.isRecycled) {
                working.recycle()
            }
        }
    }

    /**
     * Decodes a QR code directly from a CameraX YUV_420_888 luminance (Y) plane buffer.
     */
    fun decodeQrFromYuv(
        yPlaneBytes: ByteArray,
        width: Int,
        height: Int,
        rowStride: Int = width
    ): String? {
        if (width <= 0 || height <= 0 || rowStride < width) return null
        if (yPlaneBytes.size < rowStride * (height - 1) + width) return null

        val source = PlanarYUVLuminanceSource(
            yPlaneBytes,
            rowStride,
            height,
            0,
            0,
            width,
            height,
            false
        )
        return decodeLuminanceSource(source)
    }

    private fun decodeLuminanceSource(source: LuminanceSource): String? {
        val hints = mapOf(
            DecodeHintType.TRY_HARDER to true,
            DecodeHintType.CHARACTER_SET to "UTF-8",
            DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
            DecodeHintType.ALSO_INVERTED to true
        )
        val reader = QRCodeReader()
        val hybrid = runCatching {
            reader.decode(BinaryBitmap(HybridBinarizer(source)), hints).text
        }.getOrNull()
        if (hybrid != null) return hybrid

        reader.reset()
        return runCatching {
            reader.decode(BinaryBitmap(GlobalHistogramBinarizer(source)), hints).text
        }.getOrNull()
    }
}
