#!/usr/bin/env sh
# TinyWasmDroid host bridge: app networking, WebView engine and uploads.
# Usage: ./run-helper.sh [--port 8765] [--allow-origin URL] [--offline] ...
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
exec python3 "$HERE/tinywasm-helper.py" "$@"
