# PdfLab

100% offline Android toolbox for PDF, image, and file conversion.

## Principles

- **100% offline:** Zero `INTERNET` or network permissions in the merged manifest (enforced by `./gradlew :app:verifyOfflineManifest` on every CI build). No analytics, no ads, no cloud calls.
- **Safe storage:** Storage Access Framework & Photo Picker only. Originals are never overwritten; work is staged in app-private storage and exported via `CreateDocument` or `FileProvider`.
- **Permissively licensed:** Apache-2.0, MIT, BSD-2-Clause, and OFL-1.1 dependencies only. No AGPL/GPL/LGPL libraries.
- **Calm, RTL-first UI:** Muted sage/slate Material 3 palette, soft dark mode, bundled IBM Plex Sans Arabic typeface, English + Arabic localization, and a unified **Pick → Options → Run → Result** flow for every tool.

## Tools (34 Offline Tools)

- **PDF (14):** Merge, Split, Organize (reorder/rotate/delete), Compress, Add Password (AES-256), Remove Password (with known password), Watermark (Latin/Arabic text or image), Page Numbers, Sign (draw or import signature), Images → PDF, PDF → Images, Extract Text, Extract Images, Scan to PDF (CameraX + perspective warp + filters).
- **Image (10):** Convert (JPG/PNG/WEBP + HEIC input on Android 9+), Compress, Resize, Crop, Rotate & Flip, Batch Process, Remove EXIF, Watermark, Collage (2–9 photos), Offline OCR (bundled English + Arabic Tesseract models).
- **Convert & QR (10):** TXT → PDF, Markdown → PDF, HTML → PDF (offline-safe), CSV ↔ JSON ↔ XLSX, Audio/Video Convert (Media3, device-supported codecs only), Extract Audio (Media3), Create ZIP, Extract ZIP (zip-slip & zip-bomb guarded), Generate QR (Text/URL & Wi-Fi to PNG/SVG), Scan QR (CameraX live scan & image decode).
- **Extras:** Share-sheet / "Open with" routing to matching tools, persistent Recent Files, Favorites, and one-tap clipboard copy for text results.

## Libraries & Licenses

| Library | Purpose | License |
|---|---|---|
| Jetpack Compose / Material 3 / Navigation / WorkManager / DataStore / ExifInterface / CameraX / Media3 | UI, lifecycle, background jobs, storage, camera, media transcoding | Apache-2.0 |
| `pdfbox-android` + BouncyCastle (`bcprov`/`bcpkix`) | PDF manipulation & AES-256 encryption | Apache-2.0 / MIT |
| `coil-compose` | Local image loading | Apache-2.0 |
| `tesseract4android` + `tessdata_fast` (`eng`, `ara`) | Offline EN + AR OCR | Apache-2.0 |
| `commonmark` + `commonmark-ext-gfm-tables` | Offline Markdown parsing | BSD-2-Clause |
| `commons-csv` | RFC-compliant CSV parsing & writing | Apache-2.0 |
| `zxing-core` | Offline QR generation & decoding | Apache-2.0 |
| IBM Plex Sans Arabic | Bundled single typeface (Latin + Arabic) | OFL-1.1 |

## Build & Verify

```bash
./gradlew :app:verifyOfflineManifest
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```
