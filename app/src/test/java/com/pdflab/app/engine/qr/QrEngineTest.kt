package com.pdflab.app.engine.qr

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QrEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun generatePngAndDecodeRoundTripAsciiAndArabic() {
        val samples = listOf(
            "https://example.org/pdflab/offline?v=1",
            "مرحباً بك في PdfLab 2026 - يعمل دون إنترنت 100%"
        )

        samples.forEachIndexed { idx, expected ->
            val pngFile = File(tempFolder.root, "qr_$idx.png")
            QrEngine.generateQrPng(
                content = expected,
                outputFile = pngFile,
                sizePx = 512,
                errorCorrection = QrErrorCorrection.Q
            )
            assertTrue("PNG file should exist and be non-empty", pngFile.isFile && pngFile.length() > 100L)

            val decodedBitmap = BitmapFactory.decodeFile(pngFile.absolutePath)
            assertNotNull(decodedBitmap)
            try {
                assertEquals(512, decodedBitmap.width)
                assertEquals(512, decodedBitmap.height)
                val decoded = QrEngine.decodeQrFromBitmap(decodedBitmap)
                assertEquals(expected, decoded)
            } finally {
                decodedBitmap.recycle()
            }
        }
    }

    @Test
    fun wifiPayloadEscapingAndRoundTrip() {
        val payload = QrEngine.buildWifiPayload(
            ssid = "Studio:Lab;1",
            password = """pass\word,2026""",
            security = "WPA",
            hidden = true
        )
        assertEquals("""WIFI:T:WPA;S:Studio\:Lab\;1;P:pass\\word\,2026;H:true;;""", payload)

        val png = File(tempFolder.root, "wifi.png")
        QrEngine.generateQrPng(payload, png, sizePx = 512)
        val bmp = BitmapFactory.decodeFile(png.absolutePath)
        assertNotNull(bmp)
        try {
            assertEquals(payload, QrEngine.decodeQrFromBitmap(bmp))
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun generateSvgWritesValidVectorQr() {
        val svgFile = File(tempFolder.root, "code.svg")
        QrEngine.generateQrSvg(
            content = "PdfLab Offline SVG",
            outputFile = svgFile,
            sizePx = 640,
            errorCorrection = QrErrorCorrection.H
        )
        assertTrue(svgFile.isFile && svgFile.length() > 200L)
        val xml = svgFile.readText(Charsets.UTF_8)
        assertTrue(xml.startsWith("<?xml"))
        assertTrue(xml.contains("""width="640" height="640""""))
        assertTrue(xml.contains("<path fill=\"#000000\" d=\"M"))
        assertTrue(xml.trimEnd().endsWith("</svg>"))
    }

    @Test
    fun decodeQrFromYuvDecodesCameraLuminancePlane() {
        val expected = "YUV-CAMERA-TEST-2026"
        val bmp = QrEngine.generateQrBitmap(expected, sizePx = 320)
        try {
            val w = bmp.width
            val h = bmp.height
            val rowStride = w + 16 // Simulate padded CameraX Y-plane row stride
            val pixels = IntArray(w * h)
            bmp.getPixels(pixels, 0, w, 0, 0, w, h)
            val yPlane = ByteArray(rowStride * h)
            for (y in 0 until h) {
                for (x in 0 until w) {
                    val c = pixels[y * w + x]
                    val lum = (Color.red(c) * 299 + Color.green(c) * 587 + Color.blue(c) * 114) / 1000
                    yPlane[y * rowStride + x] = lum.coerceIn(0, 255).toByte()
                }
            }

            val decoded = QrEngine.decodeQrFromYuv(
                yPlaneBytes = yPlane,
                width = w,
                height = h,
                rowStride = rowStride
            )
            assertEquals(expected, decoded)
        } finally {
            bmp.recycle()
        }
    }

    @Test
    fun blankBitmapReturnsNullCleanly() {
        val blank = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        blank.eraseColor(Color.WHITE)
        try {
            assertNull(QrEngine.decodeQrFromBitmap(blank))
        } finally {
            blank.recycle()
        }
    }
}
