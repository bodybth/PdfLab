package com.pdflab.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineGuardTest {

    @Test
    fun cleanManifestPassesGuard() {
        val manifest = """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <uses-permission android:name="android.permission.CAMERA" />
                <application android:label="PdfLab" />
            </manifest>
        """.trimIndent()
        assertTrue(OfflineGuard.findForbiddenPermissions(manifest).isEmpty())
    }

    @Test
    fun internetAndStoragePermissionsAreDetected() {
        val manifest = """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <uses-permission android:name="android.permission.INTERNET" />
                <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
                <uses-permission android:name="android.permission.WRITE_EXTERNAL_STORAGE" />
            </manifest>
        """.trimIndent()
        val found = OfflineGuard.findForbiddenPermissions(manifest)
        assertEquals(
            listOf(
                "android.permission.INTERNET",
                "android.permission.ACCESS_NETWORK_STATE",
                "android.permission.WRITE_EXTERNAL_STORAGE"
            ),
            found
        )
    }
}
