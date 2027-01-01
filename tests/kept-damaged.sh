#!/bin/bash
# kept-damaged.sh [binary]: files with translated code (core/src/dj/kept.rs) that are cut off, damaged, only half written because the process was killed, or of another
# version of the app: the app starts each time as if nothing had happened, takes from them what is good, and in the end there is a whole one again
cd "$(dirname "$0")/.."; . tools/dev/env.sh; B=${1:-$BIN}; A=$(find ${APPS:-$TOOLS/fdroid} -name "*.apk" -path "*k9*" | head -1); D=$(mktemp -d); ok=0; bad=0; S=$D/r/data/system
[ -n "$A" ] || { echo "no K-9 Mail: tools/dev/fdroid.sh"; exit 1; }
[ -f target/feed.apk ] && [ -z "$(find tests/feed tests/apk.sh -newer target/feed.apk -type f)" ] || bash tests/apk.sh tests/feed target/feed.apk > $D/log 2>&1 || { tail -5 $D/log; exit 1; }
yes() { if [ "$2" = 1 ]; then ok=$((ok + 1)); else bad=$((bad + 1)); echo "FAILED: $1: $(grep -aE '^  kept|panicked|no memory at|Crash' $D/log | head -3 | cut -c1-300)"; fi; }
# what is expected; which app; the script; what the line about files has to say
go() { TINYDROID_KEPT=1000 TINYDROID_CLOCK=work timeout 60 $B "$2" --sys $SYS --data $D/r --no-adb --log 4 --script "$3; jit" > $D/log 2>&1; local r=$?
  [ $r = 0 ] && grep -aq Drawn $D/log && ! grep -aqE 'panicked|no memory at|Crash|FATAL' $D/log && grep -aqE "$4" $D/log; yes "$1" $((1 - $?)); }
# (nobody touches K-9 Mail, which is released; our own app is used)
use="start 8000; wait 1300"; touch="start 8000; swipe 360 900 360 300 120; wait 500; tap 600 1200; wait 800"
go "a first file is written" "$A" "$use; wait 9000" 'kept: 0 files.* [1-9][0-9]* methods \([0-9]+ not\) written'
[ -f $S/code-android.0 ]; yes "and one of the platform" $((1 - $?))
cp $S/code-????????.0 $D/good; F=$(ls $S/code-????????.0); G=$S/code-android.0; cp $G $D/all
go "the next start uses it" "$A" "$use" 'kept: 1 files with .*KiB; [1-9][0-9]{3} of them'
# how; which number; the file of the app or that of the platform (all)
put() { rm -f $S/code-*; cp $D/good $F; cp $D/all $G; python3 -I - "$1" $D/${3:-good} $([ "$3" = all ] && echo $G || echo $F) "${2:-0}" <<'END2'
import random, sys
how, a, b, k = sys.argv[1:]; d = bytearray(open(a, "rb").read()); r = random.Random(int(k)); n = len(d)
if how == "cut": d = d[:int(n * .7)]
if how == "short": d = d[:50]
if how == "empty": d = d[:0]
if how == "zeros": d[n // 2:] = bytes(n - n // 2)
if how == "allzeros": d = bytearray(n)
if how == "end": d[-1 - r.randrange(88)] ^= 1 << r.randrange(8)
if how == "tables": d[-100 - r.randrange(100000)] ^= 1 << r.randrange(8)
if how == "bits":
    for _ in range(3000): d[r.randrange(int(n * .8))] ^= 1 << r.randrange(8)
if how == "longer": d += bytes(4096)
open(b, "wb").write(d)
END2
}
for h in cut short empty zeros allzeros end tables longer; do put $h; go "$h" "$A" "$use" 'kept: 0 files'; done
for k in 1 2 3; do put bits $k; go "damaged in many places ($k)" "$A" "$use" 'kept: 1 files with .*KiB; [1-9][0-9]* of them.* [1-9][0-9]* damaged'; done
# the same for that of the platform: the app's own does not need it
for h in cut empty zeros end tables longer; do put $h 0 all; go "platform: $h" "$A" "$use" 'kept: 1 files with .*KiB; [1-9][0-9]* of them.* in [0-9]* ms$'; done
put bits 4 all; go "platform: damaged in many places" "$A" "$use" 'kept: 1 files with .*KiB; [1-9][0-9]* of them.* [1-9][0-9]* damaged.* methods of the platform are there'
put none; rm -f $G; go "without that of the platform it is written again" "$A" "$use; wait 9000" 'kept: 1 files.* [1-9][0-9]* methods \([0-9]+ not\) written'; [ -f $G ]; yes "and is there" $((1 - $?))
put none; rm -f $F; go "without its own the app takes that of the platform" "$A" "$use" 'kept: 0 files.*; [1-9][0-9]* of them.* methods of the platform are there'
# killed while it is being written, sooner and later
half=0
for k in 1 2 3 4 5 6; do
  rm -f $S/code-*
  TINYDROID_KEPT=1000 $B "$A" --sys $SYS --data $D/r --no-adb --log 4 --script "wait 20000" > $D/log 2>&1 & p=$!
  for i in $(seq 400); do ls $S/code-*.new > /dev/null 2>&1 && break; sleep 0.02; done
  sleep 0.0$((k * 13)); kill -9 $p; wait $p 2> /dev/null; ls $S/code-*.new > /dev/null 2>&1 && half=$((half + 1))
done
yes "it was killed while it wrote ($half of 6 times)" $((half > 3))
go "after that" "$A" "$use; wait 9000" 'kept: [01] files'
go "and there is a whole one again" "$A" "start 8000" 'kept: 1 files with .*KiB; [1-9][0-9]{3} of them'; yes "nothing is left of the half ones" $(($(ls $S | grep -c '\.0\.new') == 0))
# another version of an app: the same but for one number in its code
rm -rf $D/r; cp -r tests/feed $D/feed; sed -i 's/^\( *\)\(public class Feed .*{\)$/\1\2 static int version = 2;/' $D/feed/src/id/tinydroid/feed/Feed.java; cmp -s $D/feed/src/id/tinydroid/feed/Feed.java tests/feed/src/id/tinydroid/feed/Feed.java; yes "there are two versions" $(($? != 0))
bash tests/apk.sh $D/feed $D/feed2.apk > $D/apk.log 2>&1 || tail -5 $D/apk.log
go "an app" target/feed.apk "$touch; wait 9000" 'kept: 0 files.* [1-9][0-9]* methods \([0-9]+ not\) written'; one=$(sha256sum $S/code-????????.0)
go "the same version" target/feed.apk "$touch" 'kept: 1 files with .*KiB; [1-9]'
go "a new version does not take it" $D/feed2.apk "$touch; wait 9000" 'kept: 0 files.* [1-9][0-9]* methods \([0-9]+ not\) written'
[ $(ls $S/code-????????.0 | wc -l) = 1 ] && [ "$(sha256sum $S/code-????????.0)" != "$one" ]; yes "but writes its own in its place" $((1 - $?))
go "and takes that" $D/feed2.apk "$touch" 'kept: 1 files with .*KiB; [1-9]'
rm -rf $D; echo "$ok ok, $bad failed"; [ $bad = 0 ]
