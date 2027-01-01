#!/bin/bash
# damaged.sh [binary]: an app starts, what the runtime keeps of its code is damaged as it is when the power goes in the middle, and it has to start again each time;
# and an app whose main thread waits for something that never comes is noticed
cd "$(dirname "$0")/.."; . tools/dev/env.sh; B=${1:-$BIN}; A=$(find ${APPS:-$TOOLS/fdroid} -name "*.apk" -path "*k9*" | head -1); D=$(mktemp -d); ok=0; bad=0
[ -n "$A" ] || { echo "no K-9 Mail: tools/dev/fdroid.sh"; exit 1; }
go() { if timeout 60 $B "$A" --sys $SYS --data $D/r --no-adb --log 5 --script "until com.fsck.k9 ${MS:-20000}; wait ${W:-300}; mem" > $D/log 2>&1 && grep -aq Drawn $D/log && ! grep -aqE 'panicked|NoClassDef|Crash' $D/log; then ok=$((ok + 1)); else bad=$((bad + 1)); echo "FAILED: $1"; grep -aE 'panicked|NoClassDef|Crash' $D/log | head -3; fi; }
# the first $2 bytes of each of those files, and zeros behind them up to its size if there is a $3
cut_() { local f n; for f in $(find $D/r -path '*/cache/*' -name "$1"); do n=$(stat -c %s $f); { head -c $2 $f; [ -z "$3" ] || head -c $((n > $2 ? n - $2 : 0)) /dev/zero; } > $D/x; cat $D/x > $f; done; }
go "first start"; [ -n "$(find $D/r -name 'classes-*.idx')" ] && [ -n "$(find $D/r -path '*/cache/*.bin')" ] || { bad=$((bad + 1)); echo "FAILED: nothing is kept"; }
W=7000 go "a pause"; [ -n "$(find $D/r -name 'facts-*.idx')" ] && [ -z "$(find $D/r -name 'facts-*.new')" ] || { bad=$((bad + 1)); echo "FAILED: what is known about methods is not kept"; }
# a process is ended in the middle of that pause, and its file stays behind
facts() { find $D/$1 -name 'facts-*.idx' | sort | xargs cat | md5sum; }; want=$(facts r)
for f in $(cd $D/r; find . -name 'facts-*.idx'); do mkdir -p $D/old/${f%/*}; head -c 70000 $D/r/$f > $D/old/$f.new; touch -d '2 minutes ago' $D/old/$f.new; done
# (a computer that has much else to do may not get to that pause in nine seconds)
for w in 9000 30000; do timeout 60 $B "$A" --sys $SYS --data $D/old --no-adb --script "wait $w" > /dev/null 2>&1; [ -n "$(find $D/old -name 'facts-*.idx')" ] && break; done
[ "$(facts old)" = "$want" ] && [ -z "$(find $D/old -name 'facts-*.new')" ] && ok=$((ok + 1)) || { bad=$((bad + 1)); echo "FAILED: facts, half of them written: $(find $D/old -name 'facts-*' | xargs -r ls -l | awk '{ print $5, $9 }' | tr '\n' ' ')"; }
cut_ 'facts-*.idx' 5000; go "facts cut off"
cut_ 'facts-*.idx' 5000 0; go "facts with zeros at their end"
cut_ 'classes-*.idx' 5000; go "index cut off"
cut_ 'classes-*.idx' 5000 0; go "index with zeros at its end"
cut_ '*.bin' 5000 0; go "dex with zeros behind its head"
cut_ '*.bin' 0 0; go "dex of zeros"
cut_ '*.bin' 100000; cut_ 'classes-*.idx' 0; go "dex cut off, empty index"
[ -f target/dev.apk ] && [ -z "$(find tests/dev tests/apk.sh -newer target/dev.apk -type f)" ] || bash tests/apk.sh tests/dev target/dev.apk > /dev/null
timeout 60 $B target/dev.apk --sys $SYS --data $D/r --no-adb --log 5 --script "until tinydroid.dev 20000; wait 300; hang; tap 300 600; wait 5800" > $D/log 2>&1
grep -aq 'does not answer' $D/log && ok=$((ok + 1)) || { bad=$((bad + 1)); echo "FAILED: an app that does not answer is noticed"; }
rm -rf $D; echo "$ok ok, $bad failed"; [ $bad = 0 ]
