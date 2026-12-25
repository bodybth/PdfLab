package com.pdflab.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineGuardTest {

    @Test
    fun cleanManifestWithMlKitDelegatePassesGuard() {
        val manifest = """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <uses-permission android:name="android.permission.CAMERA" />
                <application android:label="PdfLab">
                    <activity android:name="com.google.mlkit.vision.documentscanner.internal.GmsDocumentScanningDelegateActivity" />
                    <provider android:name="com.google.mlkit.common.internal.MlKitInitProvider" />
                    <meta-data android:name="com.google.android.gms.version" android:value="12451000" />
                </application>
            </manifest>
        """.trimIndent()
        assertTrue(OfflineGuard.findForbiddenPermissions(manifest).isEmpty())
        assertTrue(
            "ML Kit delegate activity must be explicitly documented in allowedMlKitManifestComponents",
            "com.google.mlkit.vision.documentscanner.internal.GmsDocumentScanningDelegateActivity" in
                OfflineGuard.allowedMlKitManifestComponents
        )
    }

    @Test
    fun internetAdsAndStoragePermissionsAreDetected() {
        val manifest = """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <uses-permission android:name="android.permission.INTERNET" />
                <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
                <uses-permission android:name="com.google.android.gms.permission.AD_ID" />
                <uses-permission android:name="android.permission.WRITE_EXTERNAL_STORAGE" />
            </manifest>
        """.trimIndent()
        val found = OfflineGuard.findForbiddenPermissions(manifest)
        assertEquals(
            listOf(
                "android.permission.INTERNET",
                "android.permission.ACCESS_NETWORK_STATE",
                "com.google.android.gms.permission.AD_ID",
                "android.permission.WRITE_EXTERNAL_STORAGE"
            ),
            found
        )
    }

    @Test
    fun dependencyGuardAllowsMlKitModulesAndBlocksAdsAnalyticsAndHttpClients() {
        val allowed = listOf(
            "com.google.android.gms:play-services-mlkit-document-scanner:16.0.0",
            "com.google.android.gms:play-services-mlkit-subject-segmentation:16.0.0-beta1",
            "com.tom-roush:pdfbox-android:2.0.27.0",
            "cz.adaptech.tesseract4android:tesseract4android:4.9.0"
        )
        assertTrue(OfflineGuard.findForbiddenDependencies(allowed).isEmpty())

        val mixed = allowed + listOf(
            "com.google.android.gms:play-services-ads:23.0.0",
            "com.google.firebase:firebase-analytics:22.0.0",
            "com.squareup.okhttp3:okhttp:4.12.0",
            "com.squareup.retrofit2:retrofit:2.11.0"
        )
        assertEquals(
            listOf(
                "com.google.android.gms:play-services-ads:23.0.0",
                "com.google.firebase:firebase-analytics:22.0.0",
                "com.squareup.okhttp3:okhttp:4.12.0",
                "com.squareup.retrofit2:retrofit:2.11.0"
            ),
            OfflineGuard.findForbiddenDependencies(mixed)
        )
    }
}
