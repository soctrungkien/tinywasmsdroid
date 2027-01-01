#!/bin/bash
# kill.sh [n]: an app writes to a database and to preferences without end and is killed with -9, n times. After every
# death the database has to be whole and nothing that was finished may be missing. Every third life has --safe-writes.
cd "$(dirname "$0")/.."
[ -f target/suite.apk ] && [ -z "$(find tests/suite tests/apk.sh -newer target/suite.apk -type f)" ] || bash tests/apk.sh tests/suite target/suite.apk > /dev/null || exit 1
D=$(mktemp -d); last=0; bad=0
for k in $(seq 1 ${1:-12}); do
  : > $D/log   # (or the one before is read, and this life ends before it has begun)
  target/${P:-debug}/tinydroid target/suite.apk --sys ${SYS:-image} --data $D/root --prop debug.write=1 --log 4 $XARGS $([ $((k % 3)) = 0 ] && echo --safe-writes) --script "wait 60000" > $D/log 2>&1 & p=$!
  for i in $(seq 1 600); do grep -aq "Suite: rows" $D/log && break; sleep 0.05; done
  sleep 0.$((RANDOM % 9))$((RANDOM % 10)); kill -9 $p; wait $p 2> /dev/null
  s=$(grep -ao "found .*" $D/log); n=$(echo "$s" | sed 's/found \([0-9]*\) rows.*/\1/')
  if [ -z "$s" ] || [ "$n" -lt $last ] || ! echo "$s" | grep -q "found $n rows, twice $n, .*check ok"; then bad=$((bad + 1)); echo "BAD after $last rows: $s"; grep -am3 Exception $D/log; fi
  last=$(grep -ao "Suite: rows [0-9]*" $D/log | tail -1 | cut -d" " -f3); last=${last:-0}
done
echo "$k deaths, $last rows, $bad bad"; rm -rf $D; [ $bad = 0 ]
