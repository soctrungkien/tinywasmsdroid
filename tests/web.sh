#!/bin/bash
# web.sh [more arguments for tinydroid]: what apps expect from a WebView, with the browser that is on this computer (or TINYDROID_BROWSER). Without
# one there is nothing to test. The browser does not run as root with its protection on, so root lends this to the user nobody.
cd "$(dirname "$0")/.."
B=${TINYDROID_BROWSER:-$(command -v google-chrome-stable google-chrome chromium chromium-browser microsoft-edge brave-browser; ls -d /opt/google/chrome/chrome 2>/dev/null)}; B=$(echo "$B" | head -1)
[ -n "$B" ] || { echo "no browser here, so no web pages"; echo "0 ok, 0 failed"; exit 0; }
[ -f target/web.apk ] && [ -z "$(find tests/web tests/apk.sh -newer target/web.apk -type f)" ] || bash tests/apk.sh tests/web target/web.apk > /dev/null || exit 1
D=$(mktemp -d); mkdir $D/home; R=; [ "$(id -u)" = 0 ] && { chmod 755 $D; chown nobody $D/home; R="runuser -u nobody --"; }
python3 tests/web.py > $D/port & S=$!
while [ ! -s $D/port ]; do sleep 0.05; done
run() { $R env HOME=$D/home TINYDROID_BROWSER="$B" timeout ${T:-100} "$PWD/target/${P:-debug}/tinydroid" "$PWD/target/web.apk" --sys ${SYS:-image} --data $D/home/root --net --prop debug.port=$(cat $D/port) --log 4 "$@" --script "${SCRIPT:-suite 90000; mem}" >> $D/log 2>&1; }
run "$@"
# a browser that has lost its way: no picture comes after the first start, and the page has to ask once more
[ $# -gt 0 ] || run --prop debug.web.deaf=1 --prop debug.only=quiet,base,picture
kill $S
awk '/Test: .*FAILED|panick|Crash/ { n = 5; print substr($0, 1, 240); next } n > 0 { n--; print substr($0, 1, 160) }' $D/log
F=$(grep -c 'Test: .*: FAILED' $D/log); echo "$(grep -c 'Test: .*: ok' $D/log) ok, $F failed"; cp $D/log /tmp/web.log; rm -rf $D; [ $F = 0 ]
