#!/bin/bash
# patch.sh [binary]: an app keeps its translated code (core/src/dj/kept.rs), and at the next start another version of a module that it loads later is there, or a patch whose class takes
# the place of one of its own: the fields lie elsewhere then, though the files that the app came with are the same
cd "$(dirname "$0")/.."; . tools/dev/env.sh; B=${1:-$BIN}; D=$(mktemp -d); ok=0; bad=0; T=tests/patch; A=target/patch.apk; P=$TOOLS/android-11/android.jar
make() {
    local p; mkdir -p $D/p/assets; cp -r $T/AndroidManifest.xml $T/src $D/p/
    for p in module1 module2 fix parent grandparent; do
        mkdir -p $D/$p; javac -nowarn --release 8 -cp $P -d $D/$p $(find $T/$p -name '*.java') && (cd $D/$p && jar cf0 ../$p.jar .) || return 1
        java -cp $TOOLS/android-15/lib/d8.jar com.android.tools.r8.D8 --release --min-api 23 --lib $P --output $D/$p $D/$p.jar && cp $D/$p/classes.dex $D/p/assets/$p.dex || return 1
    done
    bash tests/apk.sh $D/p $A $D/module1.jar
}
[ -f $A ] && [ -z "$(find $T -newer $A -type f)" ] || make > $D/log 2>&1 || { tail -5 $D/log; exit 1; }
# what is expected; the data; the module; what the line about files has to say
go() {
    TINYDROID_KEPT=1000 timeout 60 $B $A --sys $SYS --data $D/$2 --no-adb --log 4 --prop debug.split=$3 --script "until patch 20000; wait ${W:-500}; jit" > $D/$2.log 2>&1 < /dev/null
    if grep -aq "Patch: $3: ok" $D/$2.log && grep -aqE "^  kept: $4" $D/$2.log; then ok=$((ok + 1)); else bad=$((bad + 1)); echo "FAILED: $1: $(grep -aE 'Patch: |^  kept|panicked|no memory at' $D/$2.log | head -4 | cut -c1-260)"; fi
}
module() { W=6000 go "a module" m module1 ''; go "the same module" m module1 ''; go "the next version of the module" m module2 ''; go "and the one before" m module1 ''; }
patch() { W=6000 go "code is kept" p '' '0 files.* [1-9][0-9]* methods \([0-9]+ not\) written'; go "and used" p '' '1 files with .*KiB; [1-9]'; go "a patch takes the place of a class" p fix '1 files with .*not used any more'; go "a loader above has a class of ours" p parent '1 files with .*not used any more'; go "and nothing goes on from it" p grandparent '1 files with .*not used any more'; go "a loader above that asks another one" p turn '1 files with .*not used any more'; go "without the patch" p '' '1 files with .*KiB; [1-9]'; }
module; patch; rm -rf $D; echo "$ok ok, $bad failed"; [ $bad = 0 ]
