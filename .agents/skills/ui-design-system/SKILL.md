---
name: ui-design-system
description: Design tokens, typography, spacing, motion, RTL rules, and unified 4-step tool flow for PdfLab's calm sage/slate Material 3 UI.
---

# PdfLab UI Design System

## Visual Direction

- **Mood:** Calm, quiet, uncluttered utility. Generous whitespace, soft surfaces, crisp hierarchy. Never a loud wall of icons or garish gradients.
- **Palette (Muted Sage & Slate):**
  - **Light mode:**
    - Background: `#F6F7F5` (warm off-white stone)
    - Surface: `#FFFFFF`
    - Surface Variant / Container: `#ECEFE9` (soft sage tint)
    - Primary (Sage): `#4E6B5C` / OnPrimary: `#FFFFFF`
    - Primary Container: `#D5E4DC` / OnPrimaryContainer: `#1B3327`
    - Secondary (Slate): `#52606D` / Secondary Container: `#DDE4EA`
    - Outline / Hairline: `#D2D8D2`
    - Ink / OnSurface: `#1E2421` / Muted ink: `#5C6660`
    - Error: `#B44C43`
  - **Soft Dark mode (never harsh `#000000`):**
    - Background: `#131716`
    - Surface: `#1A201E`
    - Surface Variant / Container: `#232B28`
    - Primary (Muted Sage): `#8EB39F` / OnPrimary: `#10241A`
    - Primary Container: `#2B4236` / OnPrimaryContainer: `#D5E4DC`
    - Secondary (Soft Slate): `#9FB0BF` / Secondary Container: `#2A343D`
    - Outline / Hairline: `#303A36`
    - Ink / OnSurface: `#E4EAE6` / Muted ink: `#9AA6A0`
    - Error: `#E0837B`
- **Typography:** Single bundled typeface (`IBM Plex Sans Arabic` in `res/font/`), unified metrics for both Latin and Arabic text. No mixed font families.
- **Spacing & Shape:**
  - Screen horizontal padding: `20.dp`
  - Section vertical rhythm: `20.dp`–`24.dp`
  - Card internal padding: `16.dp`
  - Card corner radius: `16.dp`, buttons/chips: `12.dp`
  - Prefer `1.dp` hairline borders (`outlineVariant`) over heavy drop shadows.
- **Subtle Motion:**
  - Short `180ms`–`240ms` ease-out fade/slide transitions via `AnimatedContent` / `animateContentSize`. Avoid bouncy or distracting animations.

## Navigation & Home Structure

- **Home screen:**
  1. Calm header with app title + theme toggle (system/light/dark) and quick QR/Scan shortcut.
  2. Search field filtering all tools by English or Arabic title/keywords.
  3. **Favorites** section (shown when user has pinned tools).
  4. **3 Category Cards** (`PDF`, `Image`, `Convert`) — each expands or opens its clean grouped tool list (not a dense grid of 30 icons).
  5. **Recent Files** strip (compact, showing recent outputs with Open / Share actions).

## Unified 4-Step Tool Flow

Every tool screen MUST use the shared `ToolFlowScaffold` and follow the same predictable 4-step lifecycle:

1. **Pick** — Clear empty state explaining accepted file types + SAF / Photo Picker button (plus multi-file add/remove when supported).
2. **Options** — Minimal, well-spaced controls with sensible defaults (sliders, segmented buttons, toggles, or interactive canvas for crop/sign/reorder).
3. **Run** — Determinate or indeterminate linear progress bar, step status message, and an active **Cancel** button wired to coroutine/WorkManager cancellation.
4. **Result** — Summary (file name, size, before/after delta if applicable) + three consistent actions: **Open**, **Share**, **Save** (SAF `CreateDocument`), plus **Run Again**.

## Full RTL & Accessibility

- `android:supportsRtl="true"` in manifest.
- Always use `start`/`end` padding and `Arrangement.Start`/`End` — never `left`/`right`.
- Use `Icons.AutoMirrored.Rounded.*` for directional icons (back arrow, forward chevron, share/export arrows).
- Provide complete English (`values/strings.xml`) and Arabic (`values-ar/strings.xml`) strings for every user-facing label.
- Keep touch targets at least `48.dp`.
