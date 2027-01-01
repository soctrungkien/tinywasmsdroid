#!/bin/bash
# restart.sh <tinydroid binary> <image>: an app that ends its process and starts itself again. Needs target/suite.apk (tests/suite.sh) and adb, as adb.sh does
BIN=$(realpath "$1"); IMG=$(realpath "$2"); ADB=${ADB:-${TOOLS:-$HOME/tinydroid-tools}/platform-tools/adb}; P=${PORT:-6210}; D=$(mktemp -d); F=0
cd "$(dirname "$0")/.."
export ANDROID_ADB_SERVER_PORT=${ANDROID_ADB_SERVER_PORT:-15047} HOME=${ADBHOME:-$D} ANDROID_ADB_LOG_PATH=$D/adblog
$BIN target/suite.apk --sys $IMG --data $D/data --adb $P --log 4 --script "wait 600000" > $D/log 2>&1 & M=$!
sleep ${BOOT:-12}; $ADB start-server > /dev/null 2>&1; $ADB connect localhost:$P > /dev/null
# a new process has not seen anything yet; the one that goes on has
for c in "own|own 0|back 0" "phoenix|phoenix 0|back 0" "between|between 0|back 1"; do
  IFS='|' read -r how a b <<< "$c"
  # a fresh process to begin with
  timeout 20 $ADB -s localhost:$P shell "am force-stop id.tinydroid.suite" > /dev/null 2>&1; sleep ${GAP:-3}; : > $D/seen; N=$(wc -l < $D/log)
  timeout 20 $ADB -s localhost:$P shell "am start -n id.tinydroid.suite/.Again --es way $how" > /dev/null 2>&1; sleep ${GAP:-3}
  R=$(tail -n +$((N + 1)) $D/log | grep -o ' I Again: .*' | sed 's/.*Again: //' | paste -sd'|')
  if [ "$R" = "$a|$b" ]; then echo "$how: ok"; else F=$((F + 1)); echo "$how: FAILED, $R instead of $a|$b"; tail -${LINES_:-0} $D/log; fi
done
$ADB kill-server; kill $M; wait $M 2> /dev/null; rm -rf $D; exit $F
