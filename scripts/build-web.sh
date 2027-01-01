#!/usr/bin/env bash
# Build the deployable TinyWasmDroid site into dist/.
#
# Needs Linux or WSL2 with Rust (+ wasm32-unknown-unknown), JDK 17, python3,
# tar, sha256sum, zip, unzip, and a Tinydroid system image. See README.md
# ("Building from source") for the one-time setup.
#
# Environment:
#   TINYDROID_IMAGE      path to the image directory (default: auto-detected)
#   TINYWASM_BUILD_DIR   cache for the source copy, Cargo target, APKs and
#                        metadata (default: ~/.cache/tinywasmdroid)
#   TINYWASM_TOOLS       Android build-tools root (default: ~/tinydroid-tools)
#   TINYWASM_INDEX       class index file (default: build/idx/tinydroid.idx)
#   TINYWASM_SKIP_WASM=1 reuse the cached WebAssembly build
#   TINYWASM_OUT         output directory (default: <project>/dist)
set -euo pipefail
export PATH="$HOME/.cargo/bin:$PATH"

HERE=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
ROOT=$(cd "$HERE/.." && pwd)

say()  { printf '\n==> %s\n' "$*"; }
warn() { printf 'warning: %s\n' "$*" >&2; }
die()  { printf 'error: %s\n' "$*" >&2; exit 1; }
need() { command -v "$1" >/dev/null 2>&1 || die "missing command '$1'. See README.md for what to install."; }

for t in bash python3 cargo rustc java zip unzip tar sha256sum; do need "$t"; done

# ---- directories ------------------------------------------------------------
TOOLS=${TINYWASM_TOOLS:-${TOOLS:-$HOME/tinydroid-tools}}
WORK=${TINYWASM_BUILD_DIR:-$HOME/.cache/tinywasmdroid}
OUT=${TINYWASM_OUT:-$ROOT/dist}
SRC=$WORK/src
TARGET=$WORK/target
APKS=$WORK/apks
KNOWN=$WORK/known
IDX=$WORK/tinydroid.idx
mkdir -p "$WORK" "$APKS" "$TARGET"

# ---- the system image -------------------------------------------------------
find_image() {
  local c
  for c in "${TINYDROID_IMAGE:-}" "$ROOT/image" "$HOME/tinydroid/image" /root/tinydroid/image; do
    if [ -n "$c" ] && [ -f "$c/system/app/home.apk" ] && { [ -f "$c/system/framework/tinydroid.dex" ] || [ -f "$c/system/framework/classes.dex" ]; }; then
      (cd "$c" && pwd)
      return 0
    fi
  done
  return 1
}
IMAGE=$(find_image) || die "No Tinydroid system image found. Put one in \$HOME/tinydroid/image or set TINYDROID_IMAGE=/path/to/image (see README.md)."
[ -f "$IMAGE/NOTICE.txt" ] || die "$IMAGE/NOTICE.txt is missing; licences.sh needs the notices that come with the image."
say "Checking upstream Tinydroid source"
bash "$ROOT/scripts/fetch-upstream.sh"
IMAGE=$(find_image) || die "No Tinydroid system image found. Put one in \$HOME/tinydroid/image or set TINYDROID_IMAGE=/path/to/image (see README.md)."
[ -f "$IMAGE/NOTICE.txt" ] || die "$IMAGE/NOTICE.txt is missing; licences.sh needs the notices that come with the image."
say "System image: $IMAGE"

# ---- copy the project source to a Linux filesystem --------------------------
say "Syncing project source"
rm -rf "$SRC.new"; mkdir -p "$SRC.new"
tar -C "$ROOT" --exclude=./target --exclude=./dist --exclude=./.git --exclude=./image --exclude=./storage -cf - . | tar -C "$SRC.new" -xf -
rm -rf "$SRC"; mv "$SRC.new" "$SRC"

# ---- build the WebAssembly runtime ------------------------------------------
WASM=$TARGET/wasm32-unknown-unknown/release/tinydroid_web.wasm
if [ "${TINYWASM_SKIP_WASM:-0}" = 1 ] && [ -f "$WASM" ]; then
  say "Reusing WebAssembly runtime: $WASM"
else
  if ! rustup target list --installed 2>/dev/null | grep -qx wasm32-unknown-unknown; then
    die "The Rust target wasm32-unknown-unknown is not installed. Run: rustup target add wasm32-unknown-unknown"
  fi
  say "Building the WebAssembly runtime (release)"
  (cd "$SRC" && CARGO_TARGET_DIR="$TARGET" cargo build --release --locked -p tinydroid-web --target wasm32-unknown-unknown)
fi
[ -f "$WASM" ] || die "The wasm build did not produce $WASM"

# ---- demo apps --------------------------------------------------------------
BT=${BT:-$TOOLS/android-15}
PF=${PF:-$TOOLS/android-11/android.jar}

# The upstream image carries a prebuilt tinydroid.dex. Rebuild it here so our
# Java changes (e.g. clipboard events to the host) are always in the browser
# build, on a developer's machine and in CI alike.
if [ -x "$BT/aapt2" ] && [ -f "$PF" ] && [ -f "$BT/lib/d8.jar" ]; then
  say "Rebuilding java/tinydroid into the system image"
  (cd "$SRC" && SYS="$IMAGE" WSYS="$WORK/no-image-win" bash tools/dev/java.sh)
else
  warn "Android build tools missing; keeping the image's prebuilt tinydroid.dex"
fi

build_apk() { # <apk name> <demo-apps subdirectory>
  local name=$1 dir=$2
  if [ -x "$BT/aapt2" ] && [ -f "$PF" ] && [ -f "$BT/lib/d8.jar" ]; then
    if ! TOOLS="$TOOLS" BT="$BT" PF="$PF" bash "$SRC/tests/apk.sh" "$SRC/demo-apps/$dir" "$APKS/$name.apk" > "$WORK/apk-$name.log" 2>&1; then
      tail -n 30 "$WORK/apk-$name.log" >&2
      die "Building demo app $name failed (full log: $WORK/apk-$name.log)."
    fi
    echo "  built $name.apk ($(stat -c %s "$APKS/$name.apk") bytes)"
  elif [ -f "$ROOT/build/apks/$name.apk" ]; then
    warn "Android build-tools not found under $TOOLS; using prebuilt build/apks/$name.apk"
    cp "$ROOT/build/apks/$name.apk" "$APKS/$name.apk"
  else
    die "Cannot build $name.apk: missing $BT/aapt2 or $PF, and no prebuilt build/apks/$name.apk"
  fi
}
say "Building demo apps"
build_apk tiny-sketch sketch
build_apk pocket-notes notes

# ---- app metadata and class index -------------------------------------------
rm -rf "$KNOWN"; mkdir -p "$KNOWN"
if [ -d "$ROOT/build/known" ]; then cp -a "$ROOT/build/known/." "$KNOWN/"; fi
check_known() { # <guest name> <apk>
  local name=$1 apk=$2 txt="$KNOWN/data-app-$1.apk.txt" size first
  [ -f "$txt" ] || { warn "No metadata for $name; the device will scan it at first start."; return 0; }
  size=$(stat -c %s "$apk"); first=$(head -n 1 "$txt")
  if [ "$first" != "3 $size" ]; then
    warn "Metadata for $name does not match its APK ($first vs 3 $size). Dropping it; the device rescans the app at first start."
    rm -f "$KNOWN/data-app-$name.apk."*
  fi
}
check_known sketch "$APKS/tiny-sketch.apk"
check_known notes "$APKS/pocket-notes.apk"
if [ -n "${TINYWASM_INDEX:-}" ]; then IDX=$TINYWASM_INDEX; fi
if [ ! -f "$IDX" ]; then
  if [ -f "$ROOT/build/idx/tinydroid.idx" ]; then
    cp "$ROOT/build/idx/tinydroid.idx" "$IDX"
  else
    die "Class index is missing (expected build/idx/tinydroid.idx or TINYWASM_INDEX)."
  fi
fi

# ---- licences and notices ---------------------------------------------------
say "Collecting licences and notices"
rm -rf "$OUT"; mkdir -p "$OUT"
mkdir -p "$SRC/target"
for cached in "$WORK/openjdk-classes-src.tar.gz" /root/tinydroid/target/openjdk-classes-src.tar.gz; do
  if [ ! -f "$SRC/target/openjdk-classes-src.tar.gz" ] && [ -f "$cached" ]; then
    cp "$cached" "$SRC/target/openjdk-classes-src.tar.gz"
  fi
done
bash "$SRC/tools/licences.sh" "$IMAGE" "$OUT"
cp "$SRC/target/openjdk-classes-src.tar.gz" "$WORK/openjdk-classes-src.tar.gz"
cp "$SRC/LICENSE" "$OUT/LICENSE.txt"
cp "$SRC/LICENSE-TinyWasmDroid.txt" "$OUT/LICENSE-TinyWasmDroid.txt"
cp "$IMAGE/NOTICE.txt" "$OUT/NOTICE-android.txt"

python3 -I - "$SRC/NOTICE" "$OUT/NOTICE.txt" <<'PY'
import re, sys

src, dst = sys.argv[1:3]
text = open(src, encoding='utf-8').read()
part4 = """====================================================================================================
Part 4  Apps in the browser version
====================================================================================================

This browser version carries no apps of others. The demo apps that come with it are original works
written for TinyWasmDroid for this project, not F-Droid packages:

  Tiny Sketch 1.0, in app-sketch.pack
      An original drawing demo (dev.tinywasmdroid.sketch). Source code: demo-apps/sketch/ in the
      TinyWasmDroid project source tree.

  Pocket Notes 1.0, in app-notes.pack
      An original notes demo (dev.tinywasmdroid.notes). Source code: demo-apps/notes/ in the
      TinyWasmDroid project source tree.

Both demo apps, and the TinyWasmDroid web page, helper, bridge fallback and build scripts,
are copyright (c) 2027 Hihi and released under the MIT License; see LICENSE-TinyWasmDroid.txt
in the files that come with this copy. The Tinydroid runtime, including the system packs,
stays under the licence named at the top of this file.


"""
pat = re.compile(r'={10,}\nPart 4  Apps in the browser version\n={10,}\n.*?(?=={10,}\nPart 5  Where the source code is\n={10,}\n)', re.S)
out, n = pat.subn(lambda m: part4, text)
if n != 1:
    raise SystemExit('NOTICE: could not find Part 4 to replace')
open(dst, 'w', encoding='utf-8', newline='\n').write(out)
PY

# ---- packs ------------------------------------------------------------------
say "Packing the system image and demo apps for the browser"
python3 -B "$SRC/tools/mkimage.py" --world "$IMAGE"
python3 -I "$SRC/tools/mkpack.py" "$IMAGE" "$IMAGE/system/framework/tinydroid.dex" "$IDX" "$OUT" \
  --known "$KNOWN" sketch="$APKS/tiny-sketch.apk" notes="$APKS/pocket-notes.apk"

# ---- the page ---------------------------------------------------------------
say "Assembling the site"
rt=$SRC/web/www
cp "$rt/device.js" "$rt/gamepad.js" "$rt/webhost.js" "$OUT/"
cp "$WASM" "$OUT/tinydroid.wasm"
for f in index.html styles.css i18n.js app.js favicon.svg manifest.webmanifest sw.js \
         icon-192.png icon-512.png icon-maskable-512.png; do
  cp "$SRC/site/$f" "$OUT/$f"
done
# Optional host helper: app networking, WebView engine and uploads. It is run
# by hand on the computer, not fetched by the page, so it is not in the service worker cache.
for f in tinywasm-helper.py run-helper.cmd run-helper.sh; do
  cp "$SRC/helper/$f" "$OUT/$f"
done
chmod +x "$OUT/run-helper.sh" "$OUT/tinywasm-helper.py"

# One cache name per build, so a new deployment replaces old cached files.
VERSION=${TINYWASM_CACHE_VERSION:-$(cd "$OUT" && cat index.html styles.css i18n.js app.js device.js gamepad.js webhost.js \
  favicon.svg manifest.webmanifest icon-192.png icon-512.png packs.json tinydroid.wasm *.pack | sha256sum | cut -c1-12)}
case "$VERSION" in *[!A-Za-z0-9._-]*|'') die "TINYWASM_CACHE_VERSION must be short and alphanumeric.";; esac
sed -i "s/__CACHE_VERSION__/$VERSION/g" "$OUT/sw.js"
if grep -q '__CACHE_VERSION__' "$OUT/sw.js"; then die "sw.js still contains the cache version placeholder."; fi

say "Done: $OUT (cache version $VERSION)"
ls -lh "$OUT"
