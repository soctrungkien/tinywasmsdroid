#!/usr/bin/env bash
# TinyWasmDroid (c) 2027 Hihi — MIT.
# One-command helper launcher for Linux / macOS. Downloads the helper from
# GitHub into a local cache and runs it. No project checkout needed.
set -euo pipefail
BASE="https://raw.githubusercontent.com/soctrungkien/tinywasmsdroid/main/helper"
DIR="${TINYWASM_HELPER_DIR:-$HOME/.cache/tinywasmdroid/helper}"
mkdir -p "$DIR"
if ! command -v python3 >/dev/null 2>&1; then
  if command -v apt-get >/dev/null 2>&1; then
    sudo apt-get update -qq && sudo apt-get install -y -qq python3
  elif command -v dnf >/dev/null 2>&1; then
    sudo dnf install -y -q python3
  elif command -v brew >/dev/null 2>&1; then
    brew install python3
  else
    echo "Python 3 is required to run the helper." >&2
    exit 1
  fi
fi
curl -fsSL --retry 3 -o "$DIR/tinywasm-helper.py" "$BASE/tinywasm-helper.py"
echo "TinyWasmDroid helper: http://127.0.0.1:8765/health"
exec python3 "$DIR/tinywasm-helper.py" "$@"
