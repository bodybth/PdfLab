package com.pdflab.app.core

/**
 * Pure JVM guard utilities shared between runtime checks and unit tests.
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

    fun findForbiddenPermissions(manifestXml: String): List<String> {
        return forbiddenPermissions.filter { perm ->
            Regex("""<uses-permission[^>]*android:name\s*=\s*"$perm"""")
                .containsMatchIn(manifestXml)
        }
    }
}
