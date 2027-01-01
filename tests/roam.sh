#!/bin/bash
# roam.sh <package.apk, or a folder of that name with its parts> [rounds] [actions] [first number]: somebody who does not know the app does anything with it (host/src/roam.rs; it has to be under development, android:debuggable),
# each round with another number, on one device that is kept. Prints what went wrong and with which number; O=<folder> has the logs. ARGS=more options, FIRST=ms until the first action,
# NET= without a network, for apps that make an account with one tap; TINYDROID_STRICT_HEAP=1 looks at every block of the program's heap, LINES_=how much of each error, MUTE=1: types nothing (for apps that ask for an account)
cd "$(dirname "$0")/.."; M=${BIN:-target/${P:-quick}/tinydroid}; A=$(realpath "$1"); R=${2:-4}; N=${3:-150}; S=${4:-1}; p=$(basename "$A" .apk); D=${O:-target/roam}/$p; mkdir -p "$D"
bad=0; W='uncaught in|FATAL EXC|Crash\(|panicked|Fatal signal|^heap|stood still for [0-9]{4,}|does not answer|verify:'
for ((k = S; k < S + R; k++)); do
  l=$D/$k.log
  timeout ${T:-240} $M "$A" --sys ${IMAGE:-image} --data "$D/data" ${NET---net} --no-adb --locale id-ID --log 4 $ARGS --script "wait ${FIRST:-6000}; roam $N $k $p ${MUTE:+mute}; wait 1000; mem" > "$l" 2>&1; e=$?
  w=$(grep -acE "$W" "$l")
  echo "$p $k: exit $e, $w bad, $(grep -acE ' roam [0-9]+: ' "$l") actions, $(grep -a ' mem :' "$l" | tail -1 | grep -oE 'rss [0-9]+ KiB')"
  [ $w = 0 ] && [ $e = 0 ] || { bad=$((bad + 1)); grep -aE -A${LINES_:-9} "$W" "$l" | cut -c1-220 | head -${MOST:-24}; }
done
echo "$p: $bad of $R rounds went wrong"; [ $bad = 0 ]
