#!/bin/bash
# full.sh: databases on a disk that is full: nothing that was written before may be lost. As root, for it needs a small disk (tmpfs).
cd "$(dirname "$0")/.."; . tools/dev/env.sh
bash tests/apk.sh tests/full target/full.apk > /dev/null || exit 1
D=$(mktemp -d); mount -t tmpfs -o size=${MB:-60}m tmpfs $D || { rmdir $D; echo "full: no small disk (mount needs root)"; exit 1; }
timeout 60 "$BIN" target/full.apk --sys "$SYS" --data $D --log 4 --script "wait ${MS:-9000}" 2>&1 | grep -aE " Full: |panick" | tee $D.log; umount $D; rmdir $D
n=$(grep -c ": ok" $D.log); rm $D.log; echo "full: $n of 8 ok"; [ $n = 8 ]
