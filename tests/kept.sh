#!/bin/bash
# kept.sh [name] [K=V...]: the suite three times with what a start learns and keeps for the next one (translated code, core/src/dj/kept.rs, and the lists of methods and
# classes) and nothing else of its data. The first start writes a file with code, the second one uses it and writes another, the third one uses both. At last a first start
# with the code of the platform that another app has written (code-android.0): K-9 Mail of tools/dev/fdroid.sh; START=other: only that one. More settings
# for the suite as K=V: TINYDROID_KEPT_ANEW=1 makes all files once more at each start, as when there is no room left. One line for each start: the suite, and how much code from files came to work. From outside: P, SYS, O (logs)
cd "$(dirname "$0")/.."; n=${1:-ordinary}; shift; O=$(realpath -m ${O:-target/kept}); D=$O/$n; rm -rf $D $D.*; mkdir -p $D.kept; bad=0
[ -f target/suite.apk ] && [ -z "$(find tests/suite tests/apk.sh -newer target/suite.apk -type f)" ] || bash tests/apk.sh tests/suite target/suite.apk > $D.apk.log 2>&1 || { tail -5 $D.apk.log; exit 1; }
A=$(find ${APPS:-${TOOLS:-$HOME/tinydroid-tools}/fdroid} -name '*.apk' -path '*k9*' 2> /dev/null | head -1); [ -n "$A" ] || echo "no K-9 Mail (tools/dev/fdroid.sh): not tried with the file of another app"
for i in ${START:-1 2 3 ${A:+other}}; do
  if [ $i = other ]; then
    env TINYDROID_KEPT=1000 "$@" timeout 90 target/${P:-quick}/tinydroid "$A" --sys ${SYS:-image} --data $D.k9 --no-adb --script "start 8000; wait 9000" > $D.k9.log 2>&1
    rm -f $D.kept/*; cp $D.k9/data/system/code-android.0 $D.kept/ || { echo "FAILED: the other app has written nothing for the platform"; bad=1; }
    rm -rf $D.k9
  fi
  mkdir -p $D/data/system; chmod 700 $D/data $D/data/system; cp $D.kept/* $D/data/system/ 2> /dev/null
  env TINYDROID_KEPT=1000 "$@" LOGTO=$D.$i.log DATA=$D WEB=0 P=${P:-quick} SCRIPT="suite ${MS:-240000}; jit; mem" bash tests/suite.sh > $D.$i.out 2>&1
  r=$(tail -1 $D.$i.out); k=$(grep -a '^  kept' $D.$i.log | cut -c3-); echo "$n, start $i: $r; $k"
  grep -E ': FAILED|panick|no memory at' -A3 $D.$i.out | cut -c1-200 | head -20
  [[ "$r" = *" 0 failed"* ]] && grep -aq "Suite: done" $D.$i.log || bad=1
  # from the second start on there has to be some
  [ $i != other ] || [[ "$k" = *"of the platform are there"* ]] || { echo "FAILED: that of the platform was not used"; bad=1; }
  [ $i = 1 ] || [[ "$k" =~ KiB\;\ [1-9] ]] || { echo "FAILED: no code came from a file"; bad=1; }
  cp $D/data/system/{code,warm,places}* $D.kept/ 2> /dev/null; rm -rf $D
done
exit $bad
