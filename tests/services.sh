#!/bin/bash
# services.sh [K=V...]: services of the system that several threads of an app use at the same time (Platform.java, Crowd.java in tests/suite), on a new device each time where the app may
# see the contacts: with short turns, and with files that take 8 ms to open, so that whoever reads one in the middle of a change is not alone. ALONE: nobody is protected from others for longer than so many us, as on a computer that is busy. K=V: only with this setting. A line for each.
# N: how often (1), P: which program (quick)
cd "$(dirname "$0")/.."; export P=${P:-quick} WEB=0; D=$(mktemp -d); bad=0; [ $# -gt 0 ] || set -- plain TINYDROID_SLICE=50 TINYDROID_SLICE=500 TINYDROID_SLOW=8 "TINYDROID_SLOW=8 TINYDROID_SLICE=200" "TINYDROID_GC=64 TINYDROID_SLICE=200" "TINYDROID_ALONE=0 TINYDROID_SLICE=50" "TINYDROID_ALONE=20 TINYDROID_SLICE=500"
[ -f target/suite.apk ] && [ -z "$(find tests/suite tests/apk.sh -newer target/suite.apk -type f)" ] || bash tests/apk.sh tests/suite target/suite.apk > /dev/null 2>&1 || exit 1
one() { local n=$1 k=$2 d=$D/$1; shift 2; mkdir -p $d/data/system/grants; printf 'android.permission.%s\n' READ_CONTACTS WRITE_CONTACTS > $d/data/system/grants/id.tinydroid.suite; [ "$k" = plain ] && k=
  env $k DATA=$d MS=80000 LOGTO=$D/$n.log bash tests/suite.sh --prop "debug.only=${TESTS:-crowd:,each service is there once,services for many}" > $D/$n.txt 2>&1; echo "${k:-plain}: $(tail -1 $D/$n.txt)"; grep -A4 FAILED $D/$n.txt; rm -rf $d; }
i=0; for r in $(seq ${N:-1}); do for k in "$@"; do i=$((i + 1)); one $i "$k"; done; done
a=$(cat $D/*.txt | grep -c 'Suite: .*: ok'); b=$(cat $D/*.txt | grep -c 'Suite: .*FAILED'); [ -z "$KEEP" ] || cp $D/*.log $KEEP; rm -rf $D; echo "$a ok, $b failed"; [ $b = 0 ]
