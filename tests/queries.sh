#!/bin/bash
# queries.sh <tinydroid binary> <image>: which other apps an app sees, by the <queries> of its manifest. Small apps ask (tests/queries), others are asked for, and one of those comes, changes and goes meanwhile. ADB=<client>
B=$(realpath "$1"); I=$(realpath "$2"); ADB=${ADB:-${TOOLS:-$HOME/tinydroid-tools}/platform-tools/adb}; cd "$(dirname "$0")/.."; T=$(mktemp -d); N=0; F=0; J=0; P=${PORT:-6400}
export ANDROID_ADB_SERVER_PORT=${ANDROID_ADB_SERVER_PORT:-15038} HOME=$T/home ANDROID_ADB_LOG_PATH=$T/adb.log TOOLS=${TOOLS:-$HOME/tinydroid-tools}; mkdir -p $HOME $T/d/data/app
ok() { if eval "$2"; then N=$((N + 1)); else F=$((F + 1)); echo "FAILED: $1"; grep -aE 'queries: |not read|FATAL|panicked' $T/log | grep -a "$W1" | tail -${L:-4} | cut -c1-600; fi; }
# apk <package> <target> <version> <what stands beside the application> <what stands in it>
apk() { local d=$T/$1-$3 m; cp -r tests/queries $d; m=$(<$d/AndroidManifest.xml)
  m=${m/id.tinydroid.queries\"/$1\"}; m=${m/targetSdkVersion=\"30/targetSdkVersion=\"$2}; m=${m/versionCode=\"1/versionCode=\"$3}; m=${m/<!-- queries.sh*for here -->/"$4"}; echo "${m/<!-- and here*others -->/"$5"}" > $d/AndroidManifest.xml
  # (six at a time)
  bash tests/apk.sh $d $T/$1-$3.apk > $d.log 2>&1 & J=$((J + 1)); [ $((J % 6)) != 0 ] || wait; }
built() { wait; local d; for d in $T/id.*[0-9]; do [ -f $d.apk ] || { cat $d.log; exit 1; }; done; }
A='android:name="android.intent.action.' a='android:name="id.tinydroid.'
part() { echo "<$1 android:name=\"$2\" $3>${4:+<intent-filter>$4</intent-filter>}</$1>"; }
opens="$(part activity x.Opens 'android:exported="true"' "<action ${A}VIEW\" /><category android:name=\"android.intent.category.DEFAULT\" /><category android:name=\"android.intent.category.BROWSABLE\" /><data android:scheme=\"tiny\" android:host=\"droid\" android:pathPrefix=\"/in\" />")"
wide="$(part activity x.Wide 'android:exported="true"' "<action ${A}VIEW\" /><category android:name=\"android.intent.category.DEFAULT\" /><data android:scheme=\"wide\" />")"
other() { apk id.tinydroid.other.$1 30 ${3:-1} "" "$2"; }
other plain
other opens "$opens$wide$(part activity x.Takes 'android:exported="true"' "<action ${A}SEND\" /><category android:name=\"android.intent.category.DEFAULT\" /><data android:mimeType=\"image/png\" />")"
other holds "$(part provider x.Holds 'android:exported="true" android:authorities="tiny.first;tiny.second"')$(part service x.Works 'android:exported="true"' "<action ${a}WORK\" />")$(part service x.Off 'android:exported="true" android:enabled="false"' "<action ${a}OFF\" />")$(part receiver x.Hears 'android:exported="true"' "<action ${A}BOOT_COMPLETED\" /><action ${a}NEWS\" />")$(part provider x.Files 'android:exported="true" android:authorities="tiny.files"' "<action ${a}FILES\" />")"
other hides "$(part provider x.Holds 'android:exported="false" android:authorities="tiny.hidden"')$(part service x.Works 'android:exported="false"' "<action ${a}HIDDEN\" />")"
other late "$wide" 1; other late "" 2
# asks <name> <expected> <what stands in <queries>> [target] [more beside it]: once here, looked at below
S="until tinydroid.home 20000; wait 2500" W=()
asks() { apk id.tinydroid.ask.$1 ${4:-30} 1 "${3:+<queries>$3</queries>}$5"; S+="; app id.tinydroid.ask.$1; until id.tinydroid.ask.$1 15000; wait 100"; W+=("$1|$2"); }
all="plain:1<holds opens:1<store holds:1 hides:1"
i() { echo "<intent>$1</intent>"; }
asks named "plain:1 hides:1" '<package android:name="id.tinydroid.other.plain" /><package android:name="id.tinydroid.other.hides" />'
asks none ""
asks every "$all" "" 30 '<uses-permission android:name="android.permission.QUERY_ALL_PACKAGES" />'
asks old "$all" "" 29
asks view "opens:1" "$(i "<action ${A}VIEW\" /><data android:scheme=\"wide\" />")"
# (whoever takes one host only is not found by somebody who names none)
asks nohost "" "$(i "<action ${A}VIEW\" /><data android:scheme=\"tiny\" />")"
asks host "opens:1" "$(i "<action ${A}VIEW\" /><category android:name=\"android.intent.category.BROWSABLE\" /><data android:scheme=\"tiny\" android:host=\"droid\" />")"
asks any "opens:1" "$(i "<action android:name=\"*\" /><data android:scheme=\"tiny\" android:host=\"*\" />")"
asks type "opens:1" "$(i "<action ${A}SEND\" /><data android:mimeType=\"image/*\" />")"
asks near "" "$(i "<action ${A}VIEW\" /><data android:scheme=\"tinier\" />")$(i "<action ${A}VIEW\" /><data android:scheme=\"tiny\" android:host=\"other\" />")$(i "<action ${A}SEND\" /><data android:mimeType=\"text/plain\" />")$(i "<action ${A}VIEW\" /><category android:name=\"android.intent.category.APP_MAPS\" /><data android:scheme=\"tiny\" />")$(i "<action ${A}VIEW\" />")"
asks service "holds:1" "$(i "<action ${a}WORK\" />")"
asks off "holds:1" "$(i "<action ${a}OFF\" />")"
asks receiver "holds:1" "$(i "<action ${a}NEWS\" />")"
asks files "holds:1" "$(i "<action ${a}FILES\" />")"
asks system "" "$(i "<action ${A}BOOT_COMPLETED\" />")"
asks hidden "" "$(i "<action ${a}HIDDEN\" />")<provider android:authorities=\"tiny.hidden\" />"
asks provider "holds:1" '<provider android:authorities="tiny.nobody;tiny.second" />'
asks notprovider "" '<provider android:authorities="tiny.first.more" /><provider android:authorities="tiny" />'
asks tests "opens:1" "" 30 '<instrumentation android:name="id.tinydroid.queries.Tests" android:targetPackage="id.tinydroid.other.opens" />'
asks main "$all" "$(i "<action ${A}MAIN\" />")"
# who brought it is seen, and not the other way round. Who brought another one is said only if he is seen, too
mkdir -p $T/d/data/system/apps; from() { printf %s $2 > $T/d/data/system/apps/data-app-$1-1.apk.from; }
asks brought "opens:1"; from id.tinydroid.ask.brought id.tinydroid.other.opens
asks store ""; from id.tinydroid.other.opens id.tinydroid.ask.store; from id.tinydroid.other.plain id.tinydroid.other.holds
# what is odd: nothing, itself, who is not there, two of them, and hundreds
asks empty "" " "
asks self "" '<package android:name="id.tinydroid.ask.self" /><package android:name="org.example.nobody" />'
asks twice "plain:1<holds holds:1" '<package android:name="id.tinydroid.other.plain" /></queries><queries><provider android:authorities="tiny.first" />'
asks many "opens:1 hides:1" "$(for k in {1..300}; do echo "<package android:name=\"org.example.a$k\" /><provider android:authorities=\"org.example.a$k\" />$(i "<action android:name=\"org.example.a$k\" />")"; done)<package android:name=\"id.tinydroid.other.hides\" />$(i "<action ${A}VIEW\" /><data android:scheme=\"wide\" />")"
# a manifest that no phone would install asks for nothing
asks wrong "" "<package android:name=\"id.tinydroid.other.plain\" />$(i "<action ${A}VIEW\" /><action ${A}SEND\" />")"
apk id.tinydroid.ask.late 30 1 '<queries><package android:name="id.tinydroid.other.late" /></queries>'
built; cp $T/*.apk $T/d/data/app/; rm $T/d/data/app/id.tinydroid.other.late-*
timeout ${LIMIT:-400} $B --sys $I --data $T/d --log 4 --locale en-US --script "$S" > $T/log 2>&1
said() { grep -aoE "queries: $1 .*" $T/log | tr -d '\r' | sed "s/^queries: $1 //" | grep -v '^knows'; }
for w in "${W[@]}"; do W1="${w%%|*} "; ok "${w%%|*}: [${w#*|}]" '[ "$(said ${w%%|*})" = "sees [${w#*|}]" ]'; done
W1=knows; ok "how big an app is only those know that see it" "! grep -aq 'queries: .* knows how big' $T/log"
W1=; ok "nobody falls" "! grep -aqE 'FATAL|panicked|^ *[0-9.]* Crash' $T/log"
# one that comes, becomes another version and goes, while the app that asks is there
a() { timeout 40 $ADB -s localhost:$P "$@" 2>&1; }
cp $T/log $T/first; $B --sys $I --data $T/d --adb $P --log 4 --locale en-US --script "wait 600000" > $T/log 2>&1 & M=$!
for k in $(seq 100); do $ADB connect localhost:$P 2> /dev/null | grep -q "connected to" && break; sleep 0.2; done
# (each answer is waited for: how many there are by then)
again() { local n=$(said $1 | grep -c sees); a shell am start -n id.tinydroid.ask.$1/id.tinydroid.queries.Queries > /dev/null; for k in $(seq 60); do [ $(said $1 | grep -c sees) -gt $n ] && break; sleep 0.2; done; sleep 0.5; }
comes() { again $1; a install $T/id.tinydroid.other.late-1.apk > /dev/null; again $1; a install -r $T/id.tinydroid.other.late-2.apk > /dev/null; again $1; a uninstall id.tinydroid.other.late > /dev/null; again $1; said $1 | paste -sd'|' -; }
L=12 ok "one that is asked for by name comes, changes and goes" '[ "$(comes late)" = "sees []|hears ADDED|sees [late:1]|hears ADDED|hears REPLACED|sees [late:2]|hears REMOVED|hears FULLY_REMOVED|sees []" ]'
L=12 ok "one that is seen for what it opens, until it does not open that any more" '[ "$(comes view)" = "sees [opens:1]|hears ADDED|sees [opens:1 late:1]|hears REPLACED|sees [opens:1]|sees [opens:1]" ]'
L=12 ok "one that nobody has asked for comes and goes without a word" '[ "$(comes none)" = "sees []|sees []|sees []|sees []" ]'
# (as if the store had brought it)
bring() { printf id.tinydroid.ask.store > $T/d/data/system/apps/data-app-id.tinydroid.other.late.apk.from; }
brings() { again store; a install $T/id.tinydroid.other.late-1.apk > /dev/null; bring; a install -r $T/id.tinydroid.other.late-2.apk > /dev/null; bring; again store; a uninstall id.tinydroid.other.late > /dev/null; again store; said store | paste -sd'|' -; }
L=12 ok "who brought one hears of another version and of its end" '[ "$(brings)" = "sees []|hears ADDED|hears REPLACED|sees []|hears REMOVED|sees []" ]'
# what is gone but for its data is not seen any more
kept() { a install $T/id.tinydroid.other.late-1.apk > /dev/null; again late; a shell pm uninstall -k id.tinydroid.other.late > /dev/null; again late; said late | tail -2 | paste -sd'|' -; }
L=12 ok "one that leaves its data behind is gone, too" '[ "$(kept)" = "sees [late:1]|sees []" ]'
tells() { a shell am start -n id.tinydroid.ask.none/id.tinydroid.queries.Queries --es $1 id.tinydroid.other.$2 > /dev/null; }
again none; tells away hides; tells away nobody; sleep 1
ok "to be rid of an app says nothing about whether it is there" '[ "$(said none | grep uninstalls | paste -sd"|" -)" = "uninstalls id.tinydroid.other.hides: -1|uninstalls id.tinydroid.other.nobody: -1" ]'
tells open plain; for k in $(seq 40); do [ "$(a shell pidof id.tinydroid.other.plain)" = 4321 ] && break; sleep 0.2; done
ok "one that is not seen opens all the same" '[ "$(a shell pidof id.tinydroid.other.plain)" = 4321 ]'
ok "an app sees the tests that run in it" 'a shell am instrument -w id.tinydroid.ask.tests/id.tinydroid.queries.Tests | tee -a $T/log | grep -q "seen=true true"'
$ADB kill-server; kill $M; wait $M 2> /dev/null; [ -z "$LOGTO" ] || cat $T/first $T/log > $LOGTO
rm -rf $T; echo "$N ok, $F failed"; [ $F = 0 ]
