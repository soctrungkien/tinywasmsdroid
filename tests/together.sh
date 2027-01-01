#!/bin/bash
# together.sh [scene...]: what is new only where several parts of the runtime meet (tests/together). photos: photos that are packed, painted by several at once: the same pictures as from one
# painter and with nothing packed. moves: code from files, classes in other places, and objects that move meanwhile. versions: an app is replaced by another version and that by the first again, and
# what each has learned (code, warm, places, facts) stays there in all mixtures: it computes what an ordinary Java machine does. finals: what waits for its finalizer
# is packed and moved. answer: garbage that was packed while it was alive is found although nothing rests. A line for each finding, and at the end how many. From outside: BIN or P, SYS, O (logs), ARGS
cd "$(dirname "$0")/.."; . tools/dev/env.sh; [ -n "$P" ] && BIN=target/$P/tinydroid; O=$(realpath -m ${O:-target/together}); D=$(mktemp -d); mkdir -p $O; rm -f $O/*.log $O/*.ok $O/*.bad $O/*.png
for v in 1 2; do
  [ -f $O/$v.apk ] && [ -z "$(find tests/together tests/apk.sh -newer $O/$v.apk -type f)" ] && continue
  cp -r tests/together $D/$v; python3 tests/together/make.py $v $D/$v/src/id/tinydroid/together; mkdir -p $D/k$v; javac -nowarn -d $D/k$v $D/$v/src/id/tinydroid/together/{Sums,Base,K[0-9]*}.java && java -cp $D/k$v id.tinydroid.together.Sums 400 > $O/$v.txt || exit 1
  bash tests/apk.sh $D/$v $O/$v.apk > $O/$v.apk.log 2>&1 || { tail -5 $O/$v.apk.log; exit 1; }
done
yes() { if [ "$2" = 1 ]; then echo "$1" >> $O/$N.ok; else echo "FAILED: $N: $1" | tee -a $O/$N.bad; fi; }
# go <name> <version> <data> <scene> <script> [arguments]: nothing may fall, whatever is looked for
go() { local n=$1 v=$2 d=$3 s=$4 c=$5; shift 5; L=$O/$N-$n.log
  timeout ${T:-120} $BIN $O/$v.apk --sys $SYS --data $d --no-adb --log 4 --size 480x854 $ARGS "$@" --open "/data/app/base.apk intent:#Intent;action=android.intent.action.MAIN;component=id.tinydroid.together/.Together;S.scene=$s;end" --script "$c" > $L 2>&1 < /dev/null; local r=$?
  ! grep -aqE 'FATAL|panicked|WRONG|no memory at|paint: WRONG|left .* behind' $L && [ $r = 0 ]; yes "$n: nothing falls (exit $r)" $((1 - $?)); }
# the numbers are those of the Java machine, and there are at least so many
same() { local a; grep -ao 'version [0-9]* round .*' $L > $D/$N.is; a=$(wc -l < $D/$N.is); [ $a -ge $2 ] && cmp -s $D/$N.is <(head -$a $O/$1.txt); local r=$?; yes "$(basename $L .log): $a numbers are right" $((1 - r)); }
# (the result is kept first: basename has one of its own)
sees() { grep -aqE "$2" $L; local r=$?; yes "$(basename $L .log): $1" $((1 - r)); }
photos() { N=photos; local s="until Together 30000; wait 2500; cold" i
  for i in {1..14}; do s+="; tap 240 400; shot $D/%-$i.png"; [ $((i % 5)) = 0 ] && s+="; wait 2500; cold"; done
  TINYDROID_STRIPS=0 go one 1 $D/f0 photos "${s//%/one}" --no-pack
  (export TINYDROID_STRIPS=all; go all 1 $D/f1 photos "${s//%/all}" --budget 10; sees "photos are packed" 'packed [0-9]{4,} KiB')
  (export TINYDROID_STRIPS=check TINYDROID_HANDS='4!'; go hands 1 $D/f2 photos "${s//%/hands}" --budget 10; sees "photos are packed" 'packed [0-9]{4,} KiB')
  for i in {1..14}; do for k in all hands; do cmp -s $D/one-$i.png $D/$k-$i.png; r=$?; yes "picture $i, $k" $((r == 0)); [ $r = 0 ] || cp $D/one-$i.png $D/$k-$i.png $O/ 2> /dev/null; done; done; }
moves() { N=moves; for i in 1 2 3; do
    TINYDROID_KEPT=1000 TINYDROID_NEAR=$((i + 1)) ${MORE:+env $MORE} go $i 1 $D/p moves "wait 13000; jit; mem" --trace gc --budget 20; same 1 30; sees "objects moved" 'moved #[0-9]+: [1-9]'; sees "all of them are right" 'moves [2-9]: all right'
    [ $i = 1 ] || sees "code from files" 'kept: .*KiB; [1-9][0-9]* of them'; done; }
versions() { N=versions; local S=$D/v/data/system k m i
  learn() { for i in 1 2; do TINYDROID_KEPT=1000 go $2-$i $1 $D/v sums "wait $((i == 1 ? 22000 : 5000)); jit"; same $1 12; done; sees "code from files" 'kept: .*KiB; [1-9][0-9]* of them'; ls $S/code-* $S/warm-* $S/places-* > /dev/null; yes "$2: it has learned" $((1 - $?)); }
  learn 1 one; cp -a $S $D/s1; learn 2 two; cp -a $S $D/s2; learn 1 back
  # of each kind either what the first version has written or what the second one has
  for m in {1..7}; do for v in 1 2; do rm -rf $D/m$m$v; mkdir -p $D/m$m$v; cp -a $D/v/. $D/m$m$v; i=0; for k in code warm places; do i=$((i + 1)); rm -f $D/m$m$v/data/system/$k-*; cp -a $D/s$((1 + (m >> (i - 1) & 1)))/$k-* $D/m$m$v/data/system/; done; done; done
  for m in {1..7}; do for v in 1 2; do echo "$m $v"; done; done > $D/list
  mix() { TINYDROID_KEPT=1000 go mix-$1-$2 $2 $D/m$1$2 sums "wait 3500; jit"; same $2 6; }
  while read -r m v; do ( D0=$D; D=$D/x$m$v; mkdir -p $D; ln -sfn $D0/m$m$v $D/m$m$v; mix $m $v ); done < $D/list; }
finals() { N=finals; for k in "plain" "steps TINYDROID_STEPS=300" "strict TINYDROID_STRICT_HEAP=1 TINYDROID_HANDS=4!"; do ( set -- $k; n=$1; shift; [ $# = 0 ] || export "$@"; go $n 1 $D/a$n finals "wait 27000; cold; mem" --trace gc --budget 10; sees "all came once" 'finals done'; sees "it was packed" 'packed [0-9]{4,} KiB' ); done; }
answer() { N=answer; go one 1 $D/j answer "wait 34000; cold; mem" --trace gc --budget 12; sees "it was packed" 'packed [0-9]{4,} KiB'; sees "all of it is gone" 'answer: all gone after [0-9]+'; }
for s in "${@:-photos moves versions finals answer}"; do for s in $s; do ( $s ); done; done
b=$(cat $O/*.bad 2> /dev/null | wc -l); echo "$(cat $O/*.ok | wc -l) ok, $b failed"; rm -rf $D; [ $b = 0 ]
