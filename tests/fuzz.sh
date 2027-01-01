#!/bin/bash
# fuzz.sh [first seed] [how many] [methods in each]: random Java programs (fuzz.py), interpreted, translated, and on the JVM of this computer,
# must print the same. All programs are in one DEX file (two from about 140 on), laid out in the two ways that d8 knows. What takes long is d8, so the
# programs stay in target/fuzz until fuzz.py changes. When something differs, the logs are in $O (default target/fuzz/log).
#   MAKE=1         only make the programs, which needs no device
#   GC="1024 96"   collect after so many KiB (each of them; less than 64 is: after every object)   HOW="0 all kept"   what to compare (TINYDROID_DEX; kept: translated, and four times with the same data, so that the later ones take their code from files, the last one from what the third one made of them)
cd "$(dirname "$0")/.."; F=${1:-1}; N=${2:-24}; M=${3:-40}; H=$(sha256sum tests/fuzz.py | cut -c1-12); C=target/fuzz/$H-$F-$N-$M; O=${O:-target/fuzz/log}; rm -rf $O; mkdir -p $O
B=${BT:-${TOOLS:-$HOME/tinydroid-tools}/android-15}; BIN=$(realpath ${BIN:-target/${P:-quick}/tinydroid}); SYS=$(realpath ${SYS:-image}); A=${PF:-${TOOLS:-$HOME/tinydroid-tools}/android-11/android.jar}
make() {
    find target/fuzz -mindepth 1 -maxdepth 1 -name '*-*-*-*' ! -name "$H-*" -exec rm -rf {} +
    rm -rf $C; mkdir -p $C/{s,c,d,g}; python3 -I tests/fuzz.py $C/s $F $N $M || return 1
    javac -J-Xshare:auto -nowarn --release 8 -Xlint:none -d $C/c $C/s/Main.java $C/s/a*/Main.java 2> $C/log || { echo "no program: $(grep -m3 error $C/log)"; return 1; }
    (cd $C/c && jar cf0 ../c.jar .); java -Xshare:auto -cp $C/c Main > $C/jvm.txt 2>> $C/log & local v=$! x D="java -Xshare:auto -cp $B/lib/d8.jar com.android.tools.r8.D8 --min-api 23 --lib $A"
    $D --release --output $C/d $C/c.jar >> $C/log 2>&1 & x=$!
    $D --debug --output $C/g $C/c.jar >> $C/log 2>&1 && wait $x && wait $v || { echo "d8 or the JVM: $(grep -m1 -i error $C/log)"; return 1; }
    rm -rf $C/c $C/c.jar; : > $C/ready
}
[ -f $C/ready ] || make || exit 2
[ -z "$MAKE" ] || exit 0
one() { TINYDROID_GC=$3 TINYDROID_DEX=$1 timeout ${T:-120} $BIN --sys $SYS --data $O/r$n --raw 'LMain;' $C/$2/classes*.dex > $O/$n.log 2>&1; echo $? > $O/$n.exit; }
run() { local n=$1-$2-$3 k; mkdir -p $O/r$n; if [ $1 = kept ]; then for k in 1 2 3 4; do [ $k = 3 ] && export TINYDROID_KEPT_ANEW=1 || unset TINYDROID_KEPT_ANEW; TINYDROID_KEPT=1 one all $2 $3; grep -a '^  kept' $O/$n.log >> $O/$n.kept; done; grep -q 'KiB; [1-9]' $O/$n.kept || echo 9 > $O/$n.exit; else one $1 $2 $3; fi; rm -rf $O/r$n; }
for h in ${HOW:-0 all kept}; do for c in d g; do for k in ${GC:-1024 96}; do run $h $c $k; done; done; done
python3 -I - $C $O $N <<'PY'
import glob, os, sys
c, o, many = sys.argv[1], sys.argv[2], int(sys.argv[3])
def read(n): return dict(l[l.index("FUZZ "):].rstrip("\n").split(" ", 2)[1:] for l in open(n, errors="replace") if l.count("FUZZ ") and l.count(" ") > 1)
right = read(f"{c}/jvm.txt"); bad = set()
for n in sorted(glob.glob(f"{o}/*.exit")):
    h, k, gc = os.path.basename(n)[:-5].split("-"); e = open(n).read().strip(); got = read(n[:-4] + "log"); wrong = {}
    w = f"{'interpreted' if h == '0' else 'translated'} ({h}), {'release' if k == 'd' else 'debug'}, GC {gc}"
    for x, v in right.items():
        if got.get(x) != v: wrong.setdefault(int(x.split(".")[0]), []).append((x, v, got.get(x)))
    for s in list(wrong)[:4]: x, v, g = wrong[s][0]; print(f"seed {s}: {w}: {len(wrong[s])} lines differ, the first: {x} is {v}, not {g}")
    if e != "0": print(f"seed ?: {w}: exit {e} after {len(got)} of {len(right)} lines")
    bad |= set(wrong) | ({-1} if e != "0" else set())
print(f"fuzz: {many - len(bad - {-1})} of {many} programs are the same everywhere ({len(right)} lines)"); sys.exit(1 if bad else 0)
PY
