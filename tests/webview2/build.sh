#!/bin/bash
# build.sh <folder of WebView2.h and EventToken.h, separated by colons> <out>: the stand-in as <out>/EBWebView/x64/EmbeddedBrowserWebView.dll
# Then: TINYDROID_WEBVIEW2=<out> WV2LOG=<file> tinydroid.exe ...; WV2FAIL=start|environment|controller makes that step fail.
set -e
mkdir -p "$2/EBWebView/x64"
python3 -m ziglang cc -target x86_64-windows-gnu -O1 -w -shared -o "$2/EBWebView/x64/EmbeddedBrowserWebView.dll" "$(dirname "$0")/standin.c" $(echo "$1" | tr ':' '\n' | sed 's/^/-I/') -lole32 -luser32 -lgdi32
