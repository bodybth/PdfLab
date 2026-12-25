# PdfLab (v1.0.0)

Privacy-first, offline-capable Android document, image, and text toolbox built with Jetpack Compose and Material 3 (`applicationId`: `com.bodybth.pdflab`).

## Core Principles

- **Strict Offline & Privacy Guard:** Zero `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `AD_ID`, or legacy external storage permissions in both Debug and Release merged manifests (enforced automatically by `./gradlew :app:verifyOfflineManifest`). Zero ad SDKs, zero analytics/crash trackers, and zero app-level HTTP clients.
- **Scoped On-Device ML Kit Vision:** Uses Google Play Services ML Kit Document Scanner and Subject Segmentation for on-device document edge detection and subject cutout without adding `INTERNET` to PdfLab's manifest, with clean offline fallbacks (built-in manual CameraX scanner and calm first-time model provisioning).
- **Safe Storage:** Storage Access Framework (`OpenDocument`, `CreateDocument`) and Android Photo Picker only. Original user files are never overwritten; working files are staged inside app-private cache and cleaned up immediately on completion or cancellation.
- **Calm Bilingual UI (EN + AR):** Muted sage/slate Material 3 palette, soft dark mode, bundled `IBM Plex Sans Arabic` typeface, full RTL layout support, and a unified **Pick → Options → Run → Result** workflow.
- **Strictly Document, Image & Text Focused:** Zero audio or video codecs/bloat.

---

## Included Tools (42 Offline Tools + Built-in PDF Viewer)

### Built-in Offline PDF Viewer
- Pinch-to-zoom, fit-to-width reset, page-jump scrubber, Night Reading Mode, Keep Screen On, last-read page persistence, offline EN + AR text search, and one-tap handoff to **Edit PDF**, **Visual Organizer**, **Compress**, **Sign**, **Split**, and **Extract Text**.

### PDF Tools (16)
- **Edit PDF (Unified Studio):** Non-destructive editing with 30-step Undo/Redo, page reorder/rotate/delete/duplicate/insert, Pen, Highlighter, Arabic/English BiDi Text Boxes, Signatures, Bilingual Stamps, Opaque Redact boxes, Watermark, Page Numbers (with cover-page skip `Start applying on page`), PDF Metadata, optional Compression, and AES-256 Password Protection in one atomic export.
- **Smart Document Scanner:** ML Kit Document Scanner (`SCANNER_MODE_FULL`) + offline CameraX fallback (tap-to-focus, exposure slider, pinch-to-zoom, volume-down shutter), Handwriting Boost, 2-in-1 ID card A4 layout, and Searchable PDF export via bundled EN + AR OCR.
- **Visual Page Organizer:** Smooth 60–120fps drag-and-drop `RGB_565` thumbnail grid with progressive edge auto-scroll, multi-select, rotate, delete, duplicate, external PDF/image insertion, and full Undo/Redo.
- **Multi-Up / Invoice Imposition:** Arrange multiple PDFs and/or images onto A4 or Letter grids (`1×2`, `2×1`, `2×2`, `2×3`, `3×3`) with white-margin auto-trim, dashed/cross cut lines, optional occupied-cell borders, and live Sheet 1 preview.
- **Core PDF Utilities:** Merge, Split, Compress, Add Password (AES-256), Remove Password (with known password), Watermark (Latin/Arabic text or image), Page Numbers, Sign (draw or import signature), Images → PDF, PDF → Images, Extract Text, Extract Images.

### Image Tools (15)
- **Background Remover & ID Photo Maker:** On-device ML Kit Subject Segmentation with smooth `ModuleInstall` provisioning, feathered transparent PNG cutout, solid ID/passport background presets + custom hex, standard ID crop ratios (`35×45 mm`, `4×6 cm`, `1:1`), and live before/after compare.
- **Image Stitcher:** Pixel-exact 1:1 stitching for matching widths/heights or high-quality area-averaged normalization up to `3200px` (`64 MP` safety cap), lossless PNG or 98% JPG, with live final resolution readout.
- **Grid & Carousel Splitter:** Live cut-line overlay preview for custom Grids (`1..5 × 1..5`) and Carousels (`2..5` slides), exported as a ZIP archive plus individual slice saving.
- **Profile Picture Crop:** Gesture-isolated interactive circular avatar cropper with optional colored ring border and transparent `512×512` / `1024×1024` PNG export.
- **EXIF & Metadata Inspector / Stripper:** Structured camera, lens, exposure, date, and highlighted **GPS Privacy Warning** viewer with one-tap non-destructive metadata stripping.
- **Core Image Utilities:** Convert (JPG/PNG/WebP + HEIC input on Android 9+), Compress, Resize, Crop, Rotate & Flip, Batch Process, Remove EXIF, Watermark, Collage (2–9 photos), Offline OCR (bundled English + Arabic Tesseract models).

### Convert, Text & QR Tools (11)
- **Image to `.ico` Converter:** Pure Kotlin Windows `.ico` encoder using area-averaged `HighQualityScaler` with largest-first (`256 → 16 px`) lossless PNG frames and single or multi-size bundles.
- **Text Diff Checker:** Pure Kotlin LCS line-by-line diff supporting paste or `.txt`/`.md`/`.json`/`.csv`/`.pdf` import, ignore whitespace, case-insensitive mode, color-coded EN + AR output, copy diff, and `.txt` export.
- **Word & Character Counter:** Real-time counts (words, chars with/without spaces, sentences, paragraphs, lines, reading & speaking time, top frequent EN + AR words) with paste or `.txt`/`.md`/`.docx`/`.pdf` import.
- **Document & Archive Utilities:** TXT → PDF, Markdown → PDF, HTML → PDF (offline-safe WebView), CSV ↔ JSON ↔ XLSX, Create ZIP, Extract ZIP (zip-slip & zip-bomb guarded).
- **Offline QR Tools:** Generate QR (Text/URL & Wi-Fi to PNG/SVG) and Scan QR (CameraX pro controls + image decode).

---

## Libraries & Licenses

| Library | Purpose | License |
|---|---|---|
| Jetpack Compose / Material 3 / Navigation / WorkManager / DataStore / ExifInterface / CameraX | UI, lifecycle, background jobs, storage, EXIF, camera | Apache-2.0 |
| `pdfbox-android` + BouncyCastle (`bcprov`/`bcpkix`) | PDF manipulation, rendering & AES-256 encryption | Apache-2.0 / MIT |
| `coil-compose` | Local image loading (zero network artifacts) | Apache-2.0 |
| `tesseract4android` + `tessdata_fast` (`eng`, `ara`) | Offline EN + AR OCR & Searchable PDF text layers | Apache-2.0 |
| `play-services-mlkit-document-scanner` & `play-services-mlkit-subject-segmentation` | On-device scanning & background removal via Play Services IPC | Google Play Services Terms (scoped offline-guard exception) |
| `commonmark` + `commonmark-ext-gfm-tables` | Offline Markdown parsing | BSD-2-Clause |
| `commons-csv` | RFC-compliant CSV parsing & writing | Apache-2.0 |
| `zxing-core` | Offline QR generation & decoding | Apache-2.0 |
| IBM Plex Sans Arabic | Bundled bilingual typeface (Latin + Arabic) | OFL-1.1 |

---

## Local Build & Verification

Debug builds use `com.bodybth.pdflab.debug` (`-debug` version suffix) so Debug and Release builds can be installed side-by-side on the same device.

```bash
# Offline privacy & manifest guard (Debug + Release)
./gradlew :app:verifyOfflineManifest

# Unit tests (Debug & Release)
./gradlew :app:testDebugUnitTest :app:testReleaseUnitTest

# Debug APK (single universal APK)
./gradlew :app:assembleDebug

# Release APKs (R8 minified, resource-shrunk, ABI-split: arm64-v8a, armeabi-v7a, universal)
./gradlew :app:assembleRelease
```

---

## Release Keystore Signing

Release signing credentials are **never** committed to Git (`*.jks`, `*.keystore`, and `keystore.properties` are gitignored). If no keystore is configured, `:app:assembleRelease` still succeeds and outputs unsigned release APKs for local verification.

### 1. Generate a Release Keystore
```bash
keytool -genkeypair -v \
  -keystore pdflab-release.jks \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -alias pdflab
```

### 2. Local Signed Release Build
Create a local gitignored `keystore.properties` in the repository root:
```properties
storeFile=/absolute/path/to/pdflab-release.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=pdflab
keyPassword=YOUR_KEY_PASSWORD
```
Or pass the environment variables `PDFLAB_KEYSTORE_PATH`, `PDFLAB_KEYSTORE_PASSWORD`, `PDFLAB_KEY_ALIAS`, and `PDFLAB_KEY_PASSWORD` before running `./gradlew :app:assembleRelease`.

### 3. Automated GitHub Releases (`.github/workflows/release.yml`)
Encode your keystore to Base64:
```bash
base64 -w 0 pdflab-release.jks
```
Add these four Repository Secrets in **Settings → Secrets and variables → Actions**:
- `KEYSTORE_BASE64` — Base64-encoded `.jks` file
- `PDFLAB_KEYSTORE_PASSWORD` — Keystore password
- `PDFLAB_KEY_ALIAS` — Key alias (e.g. `pdflab`)
- `PDFLAB_KEY_PASSWORD` — Key password

Push a version tag (e.g. `git tag v1.0.0 && git push origin v1.0.0`) or trigger **Release Build** manually via `workflow_dispatch` to run `:app:verifyOfflineManifest`, `:app:testReleaseUnitTest`, build signed ABI-split + universal APKs, upload R8 `mapping.txt`, and publish the GitHub Release automatically.
