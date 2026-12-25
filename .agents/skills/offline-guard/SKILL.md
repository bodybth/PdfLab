---
name: offline-guard
description: Enforces offline execution, zero app-level networking/ads/analytics, and storage safety guarantees for PdfLab. Use before adding dependencies, editing AndroidManifest.xml, configuring WebView/Coil, or reviewing CI.
---

# Offline Guard

PdfLab is designed to run **offline** with zero direct app-level networking, zero ads, and zero analytics.

## Hard Rules

1. **Manifest Permissions**
   - `app/src/main/AndroidManifest.xml` MUST explicitly strip network and legacy storage permissions that any dependency might merge:
     ```xml
     <uses-permission android:name="android.permission.INTERNET" tools:node="remove" />
     <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" tools:node="remove" />
     <uses-permission android:name="android.permission.ACCESS_WIFI_STATE" tools:node="remove" />
     <uses-permission android:name="com.google.android.gms.permission.AD_ID" tools:node="remove" />
     <uses-permission android:name="android.permission.READ_EXTERNAL_STORAGE" tools:node="remove" />
     <uses-permission android:name="android.permission.WRITE_EXTERNAL_STORAGE" tools:node="remove" />
     <uses-permission android:name="android.permission.MANAGE_EXTERNAL_STORAGE" tools:node="remove" />
     ```
   - Never add `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `AD_ID`, or any ad/analytics/tracker SDK or direct HTTP networking library (`okhttp`, `retrofit`, `ktor-client`, `volley`, `firebase-analytics`, `play-services-ads`).
   - Always run `./gradlew :app:verifyOfflineManifest` before committing. That task inspects both the final merged manifest (`processDebugMainManifest`) and `debugRuntimeClasspath`, failing on any forbidden permission or forbidden ad/analytics/networking library.

2. **Explicit Scoped Exceptions — Google ML Kit On-Device Vision Modules**
   - `com.google.android.gms:play-services-mlkit-document-scanner` (document scanning UI & boundary/shadow removal) and `com.google.android.gms:play-services-mlkit-subject-segmentation` (on-device foreground subject mask for Background Remover & ID Photo Maker) are explicitly permitted.
   - Google Play Services handles one-time on-device model delivery out-of-process over Binder IPC, so **PdfLab's own merged manifest still contains zero `INTERNET` or `ACCESS_NETWORK_STATE` permissions**.
   - Only ML Kit's minimal Play Services components (`GmsDocumentScanningDelegateActivity`, `MlKitInitProvider`, `MlKitComponentDiscoveryService`, `GoogleApiActivity`, and `com.google.android.gms.version`) are allowed.
   - `PdfScanScreen` and `ImageBgRemoveScreen` MUST always catch ML Kit unavailability (no Play Services, low RAM, or offline before first-time model download) gracefully — falling back to built-in CameraX in `PdfScanScreen` and showing a clear bilingual notice in `ImageBgRemoveScreen`.

3. **WebView & Image Loader Safety**
   - Any `WebView` (e.g., HTML/Markdown to PDF) MUST configure:
     - `settings.blockNetworkLoads = true`
     - `settings.blockNetworkImage = true`
     - `settings.javaScriptEnabled = false`
     - `settings.allowFileAccess = false`
     - `settings.allowContentAccess = false`
   - Coil MUST use `io.coil-kt.coil3:coil-compose` **only** (never add `coil-network-okhttp` or `coil-network-ktor*`).
   - Fonts and OCR models (`assets/tessdata/eng.traineddata`, `assets/tessdata/ara.traineddata`) MUST be bundled locally inside the APK — never downloaded at runtime.

4. **Storage & File Safety**
   - Use Storage Access Framework (`OpenDocument`, `OpenMultipleDocuments`, `CreateDocument`) and Photo Picker (`PickVisualMedia`, `PickMultipleVisualMedia`) only.
   - Never request `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, or `MANAGE_EXTERNAL_STORAGE`.
   - Never overwrite user originals. Stage all work inside `context.cacheDir/work/<jobId>/`, stream large files, and clean up temporary directories on completion or cancellation.
   - Share outputs only through `androidx.core.content.FileProvider` with `FLAG_GRANT_READ_URI_PERMISSION`.

5. **License Policy**
   - Allowed: `Apache-2.0`, `MIT`, `BSD-2-Clause`, `BSD-3-Clause`, `ISC`, `OFL-1.1` (fonts), `Public Domain`, plus the explicitly documented Google Play Services ML Kit Document Scanner SDK exception above.
   - Forbidden: `AGPL`, `GPL`, `LGPL`, and any ad/tracking/proprietary cloud SDKs.

## Verification Checklist

- [ ] `./gradlew :app:verifyOfflineManifest` passes (zero forbidden permissions, zero ad/analytics/networking SDKs).
- [ ] No `http://` or `https://` runtime fetches exist in `app/src/main/`.
- [ ] All tests pass offline without network access: `./gradlew :app:testDebugUnitTest`.
