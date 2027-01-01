# TinyWasmDroid

**Android apps, right in this tab.** · [Live web](https://soctrungkien.github.io/tinywasmsdroid/) · [Tiếng Việt](README.vi.md) · [GitHub](https://github.com/soctrungkien/tinywasmsdroid)

TinyWasmDroid brings the [Tinydroid](https://github.com/zhinea/tinydroid) runtime to the web as WebAssembly. It is an independent project, not owned by the Tinydroid author. Everything runs locally in the browser tab; APKs are never uploaded.

## Start

```bash
python3 scripts/serve.py 8080
# open http://localhost:8080/
```

Optional helper for raw TCP/UDP sockets and full WebView file uploads (in `dist/`, Python 3):

```bash
python3 tinywasm-helper.py      # Windows: py tinywasm-helper.py
curl http://127.0.0.1:8765/health
```

Or pull the helper straight from GitHub and run it in **one command** (no clone needed):

```bash
# Linux / macOS
curl -fsSL https://raw.githubusercontent.com/soctrungkien/tinywasmsdroid/main/helper/tinywasm-helper.py | python3 -
```
```powershell
# Windows PowerShell
irm https://raw.githubusercontent.com/soctrungkien/tinywasmsdroid/main/helper/tinywasm-helper.py | python -
```

The helper accepts **any origin** (no CORS/origin block), so it works from GitHub Pages, localhost or any static host without flags; it still listens only on `127.0.0.1` and checks the `Host` header. Only start it when you intend to share your computer's network and Chrome engine with a web page. `--allow-origin` / `--allow-any-origin` are still accepted for compatibility. Without the helper, app HTTP/HTTPS networking and WebView still work through the page's own JavaScript (Chrome iframe), subject to browser CORS rules.

## Build on another computer

One command on Windows (WSL2), Linux or macOS:

```bash
python3 scripts/build.py
```

It downloads the original Tinydroid release and the OpenJDK source archive into a local cache, verifies SHA-256, and builds `dist/`. Upstream files are never stored in this repo or uploaded to GitHub. For a UI-only rebuild: `TINYWASM_SKIP_WASM=1 python3 scripts/build.py`.

To pull the build script straight from GitHub and run it on a fresh machine (two one-liners, one per OS family):

```bash
# Linux / macOS
curl -fsSL https://raw.githubusercontent.com/soctrungkien/tinywasmsdroid/main/scripts/build.py | python3 -
```
```powershell
# Windows PowerShell (WSL2 required)
irm https://raw.githubusercontent.com/soctrungkien/tinywasmsdroid/main/scripts/build.py | python -
```

## What you get

- Tinydroid's original home screen with English and Vietnamese (`lang/vi.txt`, follows system language; EN / VI switch in the header).
- 720p portrait display (720×1280) with a Rotate button for landscape (1280×720); Back and Home stay visible in both orientations and fullscreen fills the screen without clipping the bottom bar.
- 8 virtual CPUs and 2 GB RAM; WebGPU with Canvas 2D fallback; F12 logcat (`[logcat] ...`).
- Install `.apk`, loose split sets, `.xapk`, `.apks`, `.apkm`, `.apk+`, `.zip`; bundles auto-open and clean up. Stored APKs use their package name (old data is migrated automatically).
- Dark web workbench with Tinydroid's original light home screen.
- Dynamic clipboard: copying inside Android writes straight to the computer's clipboard; `Ctrl+V` on the web sends text to Android and saves/downloads it to OPFS `pastes/` (pasted APKs are installed).
- Export / import device data as `tinywasmdroid-<YYYYMMDD-HHMMSS>.zip`.
- Two original demo apps: **Tiny Sketch** and **Pocket Notes**. UniKey/Vietnamese input is supported.

## License

- **TinyWasmDroid's own parts** (`site/`, `demo-apps/`, `helper/`, `scripts/`, `web/www/webhost.js`, `lang/vi.txt`, docs): **MIT, copyright (c) 2027 Hihi** — see `LICENSE-TinyWasmDroid.txt`.
- **Embedded Tinydroid runtime, Android system files and libraries**: **PolyForm Noncommercial 1.0.0** (`LICENSE`, `NOTICE`, `NOTICE-android.txt`, `openjdk-classes-src.tar.gz`), with upstream's extra permission for solo developers. Companies or embedding Tinydroid in another product need a paid license from `fadla@biome.id`. Therefore the whole project cannot be MIT; only our original parts are. Keep the license files when deploying.

Android is a trademark of Google LLC. This project is not affiliated with Google or the Tinydroid author.
