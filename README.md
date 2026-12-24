# PdfLab

100% offline Android toolbox for PDF, image, and file conversion.

## Principles

- **100% offline:** Zero `INTERNET` or network permissions in the merged manifest (enforced by `./gradlew :app:verifyOfflineManifest` on every CI build). No analytics, no ads, no cloud calls.
- **Safe storage:** Storage Access Framework & Photo Picker only. Originals are never overwritten.
- **Permissively licensed:** Apache-2.0, MIT, BSD, and OFL-1.1 dependencies only. No AGPL/GPL/LGPL libraries.
- **Calm, RTL-first UI:** Muted sage/slate Material 3 palette, soft dark mode, bundled IBM Plex Sans Arabic typeface, and a unified **Pick → Options → Run → Result** flow for every tool.

## Build & Verify

```bash
./gradlew :app:verifyOfflineManifest
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```
