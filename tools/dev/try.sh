#!/bin/bash
# try.sh <apk> [script]: open an app without network in a fresh device, 720x1280; the log is /tmp/attempt-<name>.log, pictures /tmp/attempt-<name>-*.png
# BIN=, SYS=, LOG= (2..7), XARGS= (more arguments), FROM=<folder>: starts with that data
. "$(dirname "$0")/env.sh"; A=$(realpath "$1"); N=$(basename "$A" .apk); D=${D:-/tmp/attempt-$N}; rm -rf "$D"; [ -n "$FROM" ] && cp -r "$FROM" "$D"
S=${2:-"wait 12000; shot /tmp/attempt-$N-1.png; wait 12000; shot /tmp/attempt-$N-2.png; mem; threads"}
timeout ${T:-120} "$BIN" "$A" --sys "$SYS" --data "$D" --log ${LOG:-4} $XARGS --script "$S" > "/tmp/attempt-$N.log" 2>&1; r=$?
echo "== $N: exit $r"; grep -E "Crash|crash\"|panick| mem :|^exit|frames per second" "/tmp/attempt-$N.log" | cut -c1-330 | tail -${LINES_:-8}
