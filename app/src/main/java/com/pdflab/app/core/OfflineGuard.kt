package com.pdflab.app.core

/**
 * Pure JVM guard utilities shared between runtime checks, Gradle verification, and unit tests.
 *
 * Explicit on-device ML Kit exceptions:
 * - `com.google.android.gms:play-services-mlkit-document-scanner`
 * - `com.google.android.gms:play-services-mlkit-subject-segmentation`
 * Both delegate one-time on-device model delivery to Google Play Services over Binder IPC without
 * requiring `INTERNET` or `ACCESS_NETWORK_STATE` in PdfLab's own merged manifest. All ad SDKs,
 * analytics/trackers, legacy external storage permissions, and direct app-level networking
 * libraries remain strictly forbidden.
 */
object OfflineGuard {
    val forbiddenPermissions: List<String> = listOf(
        "android.permission.INTERNET",
        "android.permission.ACCESS_NETWORK_STATE",
        "android.permission.ACCESS_WIFI_STATE",
        "com.google.android.gms.permission.AD_ID",
        "android.permission.READ_EXTERNAL_STORAGE",
        "android.permission.WRITE_EXTERNAL_STORAGE",
        "android.permission.MANAGE_EXTERNAL_STORAGE"
    )

    /**
     * Minimal Play Services / ML Kit manifest components explicitly permitted for
     * on-device ML Kit Document Scanner and Subject Segmentation model delivery via Play Services.
     */
    val allowedMlKitManifestComponents: Set<String> = setOf(
        "com.google.mlkit.vision.documentscanner.internal.GmsDocumentScanningDelegateActivity",
        "com.google.mlkit.common.internal.MlKitInitProvider",
        "com.google.mlkit.common.internal.MlKitComponentDiscoveryService",
        "com.google.android.gms.common.api.GoogleApiActivity",
        "com.google.android.gms.version"
    )

    /**
     * Artifact coordinate prefixes strictly blocked across the app classpath (ad SDKs, analytics,
     * crash trackers, and direct app-level HTTP networking libraries).
     */
    val forbiddenDependencyPrefixes: List<String> = listOf(
        "com.google.android.gms:play-services-ads",
        "com.google.android.gms:play-services-measurement",
        "com.google.firebase:firebase-analytics",
        "com.google.firebase:firebase-crashlytics",
        "com.squareup.okhttp3:",
        "com.squareup.retrofit2:",
        "io.ktor:ktor-client",
        "com.android.volley:",
        "com.facebook.android:",
        "com.appsflyer:"
    )

    fun findForbiddenPermissions(manifestXml: String): List<String> {
        return forbiddenPermissions.filter { perm ->
            Regex("""<uses-permission[^>]*android:name\s*=\s*"$perm"""")
                .containsMatchIn(manifestXml)
        }
    }

    fun findForbiddenDependencies(coordinates: Iterable<String>): List<String> {
        return coordinates.filter { coord ->
            forbiddenDependencyPrefixes.any { prefix -> coord.startsWith(prefix, ignoreCase = true) }
        }.sorted()
    }
}
