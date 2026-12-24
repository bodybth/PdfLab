---
name: add-new-tool
description: Step-by-step guide to add a new offline tool to PdfLab cleanly, including engine, ViewModel, Compose screen, catalog registration, strings, and real-sample unit test.
---

# Adding a New Tool to PdfLab

Keep every tool simple, self-contained, and aligned with the 4-step flow (**Pick → Options → Run → Result**).

## Step-by-Step Checklist

1. **Register the Tool in `ToolCatalog`** (`feature/catalog/ToolCatalog.kt`)
   - Add a `ToolId` enum entry.
   - Add a `ToolDefinition` entry with:
     - `id`, `category` (`ToolCategory.PDF`, `IMAGE`, `CONVERT`, or `EXTRAS`)
     - `@StringRes titleRes`, `@StringRes descriptionRes`, `@StringRes keywordsRes`
     - `icon: ImageVector`
     - `acceptedMimeTypes: List<String>` (used for SAF picker & Share-sheet "Open with" routing)
     - `supportsMultipleInputs: Boolean`

2. **Add Localized Strings**
   - Add title, short description, search keywords, and tool-specific option labels to both:
     - `app/src/main/res/values/strings.xml` (English)
     - `app/src/main/res/values-ar/strings.xml` (Arabic)

3. **Implement the Pure Engine** (`engine/<category>/<ToolName>Engine.kt`)
   - Accept plain `InputStream` / `File` / options data class and output `File` (or output directory).
   - Provide a progress callback `onProgress: (Float, String) -> Unit` and check `currentCoroutineContext().ensureActive()` inside loops so cancellation stops promptly.
   - Stream large payloads; never load entire large files or full-resolution bitmap arrays into memory at once.
   - Never modify input files; write strictly to the provided output path in app cache.

4. **Wire ViewModel & UI Screen** (`feature/<category>/<ToolName>Screen.kt`)
   - Reuse `ToolFlowState` (`Pick`, `Options`, `Running`, `Result`, `Error`) and `ToolFlowScaffold`.
   - For long/heavy operations (batch processing, large PDF compression, OCR, media conversion), run via `WorkManager` (`ToolWorker`) or cancellable `Dispatchers.IO` job bound to `viewModelScope` with foreground progress when appropriate.
   - Record successful outputs in `RecentsRepository` so they appear in Home → Recent Files.
   - Register the composable route in `PdfLabNavHost.kt`.

5. **Add a Real-Sample Unit Test** (`app/src/test/java/com/pdflab/app/engine/...`)
   - Place or generate a real sample input file (valid PDF, PNG/JPG/WEBP, CSV/JSON/XLSX, ZIP, etc.) — no mocked engines.
   - Assert:
     - Output file exists and is non-empty.
     - Output parses cleanly with an independent reader (e.g., verify PDF page count/text/encryption, decoded image dimensions/EXIF removal, valid ZIP entries, valid JSON/CSV/XLSX rows).
     - Original input file bytes remain unchanged.
     - Cancellation cleans up or aborts cleanly when applicable.

6. **Verify Before Finishing**
   - Run `./gradlew :app:verifyOfflineManifest :app:testDebugUnitTest :app:assembleDebug`.
   - Confirm zero new network permissions and green GitHub Actions CI.
