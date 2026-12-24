---
name: offline-guard
description: Enforces 100% offline execution, permissive licensing, and zero-network-permission guarantees for PdfLab. Use before adding dependencies, editing AndroidManifest.xml, configuring WebView/Coil, or reviewing CI.
---

# Offline Guard

PdfLab is strictly **100% offline**. No feature, library, or asset may initiate network traffic or request network permissions.

## Hard Rules

1. **Manifest Permissions**
   - `app/src/main/AndroidManifest.xml` MUST explicitly strip network permissions that any dependency might merge:
     ```xml
     <uses-permission android:name="android.permission.INTERNET" tools:node="remove" />
     <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" tools:node="remove" />
     <uses-permission android:name="android.permission.ACCESS_WIFI_STATE" tools:node="remove" />
     <uses-permission android:name="com.google.android.gms.permission.AD_ID" tools:node="remove" />
     ```
   - Never add `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, or any Google Play Services / Firebase / analytics / ad SDK.
   - Always run `./gradlew :app:verifyOfflineManifest` before committing. That task inspects the final merged manifest (`processDebugMainManifest`) and fails if any forbidden permission is present.

2. **WebView & Image Loader Safety**
   - Any `WebView` (e.g., HTML/Markdown to PDF) MUST configure:
     - `settings.blockNetworkLoads = true`
     - `settings.blockNetworkImage = true`
     - `settings.javaScriptEnabled = false`
     - `settings.allowFileAccess = false`
     - `settings.allowContentAccess = false`
   - Coil MUST use `io.coil-kt.coil3:coil-compose` **only** (never add `coil-network-okhttp` or `coil-network-ktor*`).
   - Fonts and OCR models (`assets/tessdata/eng.traineddata`, `assets/tessdata/ara.traineddata`) MUST be bundled locally inside the APK — never downloaded at runtime.

3. **Storage & File Safety**
   - Use Storage Access Framework (`OpenDocument`, `OpenMultipleDocuments`, `CreateDocument`) and Photo Picker (`PickVisualMedia`, `PickMultipleVisualMedia`) only.
   - Never request `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, or `MANAGE_EXTERNAL_STORAGE`.
   - Never overwrite user originals. Stage all work inside `context.cacheDir/work/<jobId>/`, stream large files, and clean up temporary directories on completion or cancellation.
   - Share outputs only through `androidx.core.content.FileProvider` with `FLAG_GRANT_READ_URI_PERMISSION`.

4. **Permissive License Policy**
   - Allowed: `Apache-2.0`, `MIT`, `BSD-2-Clause`, `BSD-3-Clause`, `ISC`, `OFL-1.1` (fonts), `Public Domain`.
   - Forbidden: `AGPL`, `GPL`, `LGPL`, proprietary/closed-source SDKs (e.g., iText AGPL, MuPDF AGPL, Ghostscript AGPL, ML Kit Play Services, `libheif` LGPL).
   - Verify maintenance status and license before adding any dependency to `gradle/libs.versions.toml`.

## Verification Checklist

- [ ] `./gradlew :app:verifyOfflineManifest` passes.
- [ ] No `http://` or `https://` runtime fetches exist in `app/src/main/`.
- [ ] All newly added libraries in `gradle/libs.versions.toml` have permissive licenses documented in `README.md`.
- [ ] All tests pass offline without network access: `./gradlew :app:testDebugUnitTest`.
