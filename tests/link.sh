#!/bin/bash
# link.sh <tinydroid binary> <image>: an app opens a page in the browser of the computer, and the answer comes back to it: while the app is there,
# after somebody has left it, and when no Tinydroid runs any more. What the system was told for that is gone afterwards. And first, where a page of the Play Store leads.
B=$(realpath "$1"); I=$(realpath "$2"); cd "$(dirname "$0")/.."; T=$(mktemp -d); N=0; F=0
export XDG_DATA_HOME=$T/share; S=$XDG_DATA_HOME/applications/tinydroid-links.desktop; U='id.tinydroid.suite:/back?code=a%20b&state=1#x'
# (the file has a name as downloads have them)
A='/data/app/suite (1).apk'; mkdir -p $T/d/data/app; cp target/suite.apk "$T/d$A"
ok() { if eval "$2"; then N=$((N + 1)); else F=$((F + 1)); echo "FAILED: $1"; tail -${L:-4} $T/log | cut -c1-200; fi; }
run() { : > $T/log; $B --sys $I --data $T/d --log 4 "$@" >> $T/log 2>&1 & M=$!; }
heard() { for i in $(seq 100); do grep -qF -- "$1" $T/log && return 0; sleep 0.1; done; return 1; }
page() { run --open "$A intent:#Intent;component=id.tinydroid.suite/.Restart%24Answer;end" --script "$1"; heard "the browser may answer to id.tinydroid.suite"; }
back() { $B --sys $I --data $T/d --log 4 --script "wait 6000" --link "$1" >> $T/log 2>&1; }
# ---- a page of the Play Store: there is none here, so what is offered instead has to lead somewhere ----
shop() { run --open "$A intent://details?id=org.example#Intent;scheme=market;action=android.intent.action.VIEW;end" --script "until tinydroid.Install 20000; wait 300; tap 360 $1; wait 1000; $2"; wait $M; }
shop 1000; ok "the site of F-Droid" "grep -qF 'url https://search.f-droid.org/?q=org.example' $T/log"
shop 1096; ok "the page itself in the browser" "grep -qF 'url https://play.google.com/store/apps/details?id=org.example' $T/log"
# something in the place of F-Droid, which the home screen has seen
mkdir -p $T/p/src; echo 'package org.fdroid.fdroid; public class Screen extends android.app.Activity { protected void onCreate(android.os.Bundle b) { super.onCreate(b); android.util.Log.i("Screen", "looks for " + getIntent().getData()); } }' > $T/p/src/Screen.java
echo '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.fdroid.fdroid" android:versionCode="1" android:versionName="1"><uses-sdk android:minSdkVersion="26" android:targetSdkVersion="30" /><application android:label="F-Droid"><activity android:name=".Screen"><intent-filter><action android:name="android.intent.action.MAIN" /><category android:name="android.intent.category.LAUNCHER" /></intent-filter><intent-filter><action android:name="android.intent.action.VIEW" /><category android:name="android.intent.category.DEFAULT" /><data android:scheme="market" android:host="details" /></intent-filter></activity></application></manifest>' > $T/p/AndroidManifest.xml
bash tests/apk.sh $T/p $T/d/data/app/shop.apk > $T/apk.log 2>&1 || cat $T/apk.log; run --script "until tinydroid.home 20000; wait 1500"; wait $M
shop 1000 "until org.fdroid.fdroid 20000"; ok "a store that is installed" "heard 'looks for market://details?id=org.example' && ! grep -qF 'url http' $T/log"; rm $T/d/data/app/shop.apk
# ---- and pages of others ----
page "wait 20000"
ok "the system knows the name" "grep -q 'x-scheme-handler/id.tinydroid.suite;' $S"
ok "nobody else can read or knock" "[ \"\$(stat -c %a $T/d/data/system/schemes $T/d/data/system/schemes.s | tr '\n' ' ')\" = '600 600 ' ]"
for u in 'https://a.b/' 'other.app:/x' 'id.tinydroid.suite:/a b' 'id.tinydroid.suite:/"--data'; do back "$u"; done
ok "wrong addresses go nowhere" "! grep -q 'Suite: answer [^n]' $T/log && [ \$(grep -c 'nobody waits' $T/log) = 4 ]"
back "$U"
ok "the app that waits gets it" "heard 'answer $U'"
ok "the system has forgotten the name" "[ ! -e $S -a ! -e $T/d/data/system/schemes ]"
back "$U"
ok "it is good for one answer" "[ \$(grep -c 'answer id' $T/log) = 1 ]"
kill $M; wait $M 2> /dev/null
page "wait 1000; key 3; wait 20000"; heard 'Drawn("id.tinydroid.home'
back "$U"
ok "an app that was left is there again" "heard 'answer $U' && heard 'still there null'"
kill $M; wait $M 2> /dev/null
page "wait 500"; wait $M
back "$U" & 
ok "without a Tinydroid one starts" "heard 'answer $U'"
ok "and the name is gone" "[ ! -e $S -a ! -e $T/d/data/system/schemes ]"
wait
page "wait 500"; wait $M; cp $S $T/before; run --script "wait 500"; wait $M
ok "the next start clears up" "[ -s $T/before -a ! -e $S -a ! -e $T/d/data/system/schemes ]"
# another app comes: the name stays until its time is over
page "wait 1000; key 3; wait 7000"; echo "$(($(date +%s) + 4)) id.tinydroid.suite $A" > $T/d/data/system/schemes
ok "another app comes, the name stays" "heard 'Drawn(\"id.tinydroid.home' && [ -e $S -a -e $T/d/data/system/schemes ]"
wait $M
ok "nobody has answered in time" "[ ! -e $S -a ! -e $T/d/data/system/schemes ]"
rm -rf $T; echo "$N ok, $F failed"; [ $F = 0 ]
