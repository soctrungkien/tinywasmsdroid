#!/usr/bin/env bash
# Download the original Tinydroid release and turn it into the TinyWasmDroid inputs.
# Called by scripts/build-web.sh on every build; never starts a Tinydroid instance.
# Nothing from the upstream release is written into the repository: downloads live
# in the local cache and are never uploaded to this project's GitHub repository.
set -euo pipefail

VER=${TINYDROID_UPSTREAM_VERSION:-v0.11.5}
ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
WORK=${TINYWASM_BUILD_DIR:-$HOME/.cache/tinywasmdroid}
DL=$WORK/upstream/$VER
IMAGE=${TINYDROID_IMAGE:-$HOME/tinydroid/image}
BASE="https://github.com/zhinea/tinydroid/releases/download/$VER"
ZIP="tinydroid-$VER.zip"

need() { command -v "$1" >/dev/null 2>&1 || { echo "error: missing '$1'" >&2; exit 1; }; }
say() { printf '\n==> %s\n' "$*"; }
need curl
need sha256sum

mkdir -p "$DL" "$WORK"
cd "$DL"
if [ ! -f SHA256SUMS ]; then
  curl -fL --retry 3 -o SHA256SUMS "$BASE/SHA256SUMS"
fi

# The OpenJDK class library source archive is required by its GPL+Classpath
# license to travel with the runtime. Always fetch it at build time into cache.
JDK="$WORK/openjdk-classes-src.tar.gz"
if [ ! -f "$JDK" ]; then
  say "Downloading OpenJDK class library source from Tinydroid $VER"
  curl -fL --retry 3 -o "$JDK" "$BASE/openjdk-classes-src.tar.gz"
  want=$(awk '$2 == "openjdk-classes-src.tar.gz" || $2 == "*openjdk-classes-src.tar.gz" { print $1 }' SHA256SUMS | head -1)
  got=$(sha256sum "$JDK" | awk '{print $1}')
  if [ -n "$want" ] && [ "$want" != "$got" ]; then
    rm -f "$JDK"
    echo "error: checksum mismatch for openjdk-classes-src.tar.gz ($got != $want)" >&2
    exit 1
  fi
fi

if [ "${TINYWASM_FETCH_UPSTREAM:-0}" != 1 ] && [ -f "$IMAGE/system/app/home.apk" ] && { [ -f "$IMAGE/system/framework/tinydroid.dex" ] || [ -f "$IMAGE/system/framework/classes.dex" ]; }; then
  say "Using existing Tinydroid system image: $IMAGE (OpenJDK source cached at $JDK)"
  exit 0
fi

need unzip
if [ ! -f "$ZIP" ]; then
  say "Downloading original Tinydroid $VER"
  curl -fL --retry 3 -o "$ZIP" "$BASE/$ZIP"
fi
want=$(awk -v n="$ZIP" '$2 == n || $2 == "*" n { print $1 }' SHA256SUMS | head -1)
[ -n "$want" ] || { echo "error: $ZIP not in SHA256SUMS" >&2; exit 1; }
got=$(sha256sum "$ZIP" | awk '{print $1}')
if [ "$want" != "$got" ]; then
  echo "error: checksum mismatch for $ZIP ($got != $want); delete $DL/$ZIP and retry" >&2
  exit 1
fi
say "Checksum OK: $got"

rm -rf "$DL/extracted"
mkdir -p "$DL/extracted"
unzip -q "$ZIP" -d "$DL/extracted"
SRC=$(find "$DL/extracted" -type d -path '*/image/system/framework' -print -quit | sed 's|/system/framework$||')
[ -n "$SRC" ] || { echo "error: no image/ folder inside $ZIP" >&2; exit 1; }

say "Installing Tinydroid system image into $IMAGE"
mkdir -p "$(dirname "$IMAGE")"
rm -rf "$IMAGE.new"
cp -a "$SRC" "$IMAGE.new"
rm -rf "$IMAGE"
mv "$IMAGE.new" "$IMAGE"

for f in LICENSE NOTICE; do
  [ -f "$DL/extracted/$f" ] && cp -n "$DL/extracted/$f" "$WORK/$f"
done

say "TinyWasmDroid inputs ready from Tinydroid $VER (cache: $WORK, image: $IMAGE)."
say "Nothing from the upstream release was written into the repository."
say "The browser build turns them into TinyWasmDroid: its own start page,"
say "WebGPU/2D worker, browser-JS networking/WebView bridge, Vietnamese lang/vi.txt,"
say "multi-format installer, MIT parts (2027 Hihi) and Part 4 NOTICE."
