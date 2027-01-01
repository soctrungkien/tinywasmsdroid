# Demo apps

Two small Android apps written for TinyWasmDroid and bundled into the web build. Both are plain Java against the Android framework (no third-party libraries, no Gradle), built with the repo's `tests/apk.sh` and the official Android build tools. They are original works released under the MIT License (`../LICENSE-TinyWasmDroid.txt`); they are not F-Droid packages.

## Tiny Sketch (`sketch/`)

Package `dev.tinywasmdroid.sketch`, label **Tiny Sketch**.

- `SketchActivity.java` builds the layout in code: a dark header, eight color swatches drawn by a custom `Swatch` view, the active color name, a custom `SketchView` on a dotted paper background, and a footer with a `SeekBar` brush size (2-24 px), the current size, Undo and Clear.
- `SketchView` keeps finished strokes (`Path`, color, width) so Undo removes the last one and Clear empties the list.
- Exercises touch events (`ACTION_DOWN`/`MOVE`/`UP`), custom `Canvas` drawing, clickable `View`s and a `SeekBar`.

## Pocket Notes (`notes/`)

Package `dev.tinywasmdroid.notes`, label **Pocket Notes**.

- `NotesActivity.java` shows a dark header, a large multiline `EditText` and a footer with a status line, Clear and Save note.
- The note is stored in `SharedPreferences` (`pocket_notes` -> `note`) with `commit()`, and restored in `onCreate`. `onPause` saves unsaved edits as well. Status text below the editor shows whether there are unsaved changes, the saved length and time, or that a saved note was restored.
- Exercises the text-input bridge (tap the editor, type on a physical or on-screen keyboard) and browser-backed storage through the virtual disk.

## Rebuilding

From WSL/Linux with Android build tools in `~/tinydroid-tools` (see the main README):

```bash
cd <upstream or project tree>
export TOOLS="$HOME/tinydroid-tools"
bash tests/apk.sh demo-apps/sketch /tmp/tiny-sketch.apk
bash tests/apk.sh demo-apps/notes  /tmp/pocket-notes.apk
```

`scripts/build-web.sh` does this automatically on every build and packs the results to `dist/app-sketch.pack` and `dist/app-notes.pack` (as `/system/app/sketch.apk` and `/system/app/notes.apk` inside the runtime). If you change the apps' size or metadata, update `build/known/` or delete it so the runtime scans the apps at first start; see `../build/README.md`.
