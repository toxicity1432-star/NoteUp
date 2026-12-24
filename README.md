# NoteUp

A minimalist, local-first **native Android** note-taking app (Kotlin + Jetpack Compose + Material You) featuring **Google Docs-style rich-text formatting** and **draggable, aspect-locked resizable images with real-time text wrapping**.

## Highlights (v1)

- **Smart Text-Wrapping Images**: Insert images from the Android Photo Picker, tap for aspect-locked corner resize handles + delete (`×`) + fullscreen pinch-to-zoom preview, and drag vertically/horizontally to snap **Float Left**, **Float Right**, or **Center / Break Text** while surrounding text reflows automatically.
- **Google Docs-Style Formatting**: Bold, Italic, Underline, Strikethrough, Text Color, Highlight, Headings (`H1`–`H3`), Bullet Lists, Numbered Lists, Interactive Checklists, Text Alignment (Left/Center/Right/Justify), Font Size, and Undo/Redo inside a collapsible bottom `Aa` formatting bar above the keyboard.
- **Organization & Search**: Nested folders, tags, favorites, instant full-text search (SQLite FTS), toggleable List / Grid home view with image thumbnails, and a Trash bin with 30-day automatic purge (deleting a folder soft-deletes its subtree cleanly).
- **Local-First & Sync-Ready**: Stored on-device in Room (SQLite) with UUIDs, `updatedAt`, `deletedAt` tombstones, `syncState`, and auto-optimized local WebP images (`filesDir/images/<uuid>.webp`, max 1600px) so notes stay fast and never break.
- **Material You**: Dynamic Color on Android 12+ (with clean fallback Material 3 palettes) and Light / Dark / System modes synced into the offline editor canvas.

## Project Structure

- `editor-web/` — Offline TipTap / ProseMirror rich-text and wrappable-image editor (TypeScript + Vite), compiled into `app/src/main/assets/editor/`.
- `app/` — Native Android app (Kotlin, Jetpack Compose, Material 3, Room + FTS, WorkManager, WebViewAssetLoader, Coil, DataStore).

## Building

### 1. Build the offline editor bundle
```bash
cd editor-web
npm install
npm test
npm run build
```

### 2. Build & test the Android app
```bash
./gradlew testDebugUnitTest assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`.
