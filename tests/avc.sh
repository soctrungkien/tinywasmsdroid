#!/bin/bash
# avc.sh: streams from x264 with many settings must decode bit for bit like in ffmpeg. AVC: the example program, if it is built already
cd "$(dirname "$0")/.."; [ -n "$AVC" ] || cargo build --release -q -p tinydroid-core --example avc 2>/dev/null; A=${AVC:-target/release/examples/avc}; D=${D:-$(mktemp -d)}; J=${J:-$(nproc)}; ok=0; bad=0
S="-f lavfi -i testsrc2=s=354x288:r=25:d=1.6,noise=alls=12:allf=t"; M="-f lavfi -i mandelbrot=s=416x240:r=30:end_pts=60 -t 2"
# several at a time: each stream has files of its own, and a line for every finding
t() { while [ $(jobs -rp | wc -l) -ge $J ]; do wait -n; done; one "$@" > $D/$1.txt 2>&1 & }
one() { # name, source, x264 arguments
    ffmpeg -v error -y $2 -pix_fmt yuv420p -c:v libx264 $3 -f h264 $D/$1.h264 < /dev/null || { echo "BAD $1: not encoded"; return; }
    ffmpeg -v error -y -i $D/$1.h264 -f rawvideo -pix_fmt yuv420p $D/$1.a < /dev/null
    r=$(timeout 60 $A $D/$1.h264 $D/$1.b 2>&1 | tail -1)
    q=$(timeout 60 $A $D/$1.h264 --player 2>&1) || echo "BAD $1 in a player: $q"
    # the same with units missing or damaged
    case $1 in slices|sliced-threads|p-refs|main-temporal|high|constrained) l=$(timeout 120 $A $D/$1.h264 --lost 2>&1) || echo "BAD $1 with losses: $l"; q="$q; with losses: $l";; esac
    if cmp -s $D/$1.a $D/$1.b; then echo "ok $1: same, $r; in a player: $q"; else echo "BAD $1: DIFFERENT, $r; $(cmp $D/$1.a $D/$1.b 2>&1 | head -1)"; fi
    rm -f $D/$1.a $D/$1.b
}
t intra-cavlc "$S" "-profile:v baseline -g 1 -qp 24"
t p-cavlc "$S" "-profile:v baseline -g 100 -qp 26 -refs 1 -x264-params no-deblock=1:partitions=none"
t p-cavlc-deblock "$S" "-profile:v baseline -g 100 -qp 30 -refs 1"
t p-refs "$S" "-profile:v baseline -g 100 -qp 28 -refs 4 -preset slower"
t main-intra "$S" "-profile:v main -g 1 -qp 24"
t main-p "$S" "-profile:v main -bf 0 -qp 27 -weightp 0"
t main-b "$S" "-profile:v main -bf 2 -qp 27 -weightp 0 -x264-params weightb=0:b-pyramid=none:direct=spatial"
t main-temporal "$S" "-profile:v main -bf 2 -qp 27 -x264-params weightb=0:b-pyramid=none:direct=temporal"
t main-weight "$S" "-profile:v main -bf 3 -qp 27 -weightp 2 -x264-params weightb=1:b-pyramid=normal:direct=auto"
t high-intra "$S" "-profile:v high -g 1 -qp 22"
t high "$S" "-profile:v high -preset slow -crf 23"
t high-cavlc "$S" "-profile:v high -preset slow -crf 23 -x264-params cabac=0"
t high-veryslow "$S" "-profile:v high -preset veryslow -crf 20"
t slices "$S" "-profile:v high -crf 24 -x264-params slices=4"
t sliced-threads "$S" "-profile:v high -crf 26 -x264-params sliced-threads=1:threads=4" # edges between slices stay as they are
t fade "-f lavfi -i testsrc2=s=320x240:r=25:d=2,fade=in:0:25,fade=out:25:25" "-profile:v high -crf 22 -weightp 2 -bf 3"
t cqm "$S" "-profile:v high -crf 24 -x264-params cqm=jvt"
t constrained "$S" "-profile:v high -crf 24 -x264-params constrained-intra=1"
t fast "$M" "-preset ultrafast"
t phone "$M" "-profile:v high -b:v 600k -maxrate 700k -bufsize 1400k"
t low-qp "$S" "-profile:v high -qp 4"
t high-qp "$S" "-profile:v high -qp 46"
t open-gop "$M" "-profile:v high -g 20 -bf 3 -x264-params open-gop=1"
t tiny "-f lavfi -i testsrc=s=50x34:r=25:d=1" "-profile:v high"
wait; [ -n "$V" ] && cat $D/*.txt || grep -h ^BAD $D/*.txt; ok=$(cat $D/*.txt | grep -c "^ok"); bad=$(cat $D/*.txt | grep -c "^BAD")
echo "$ok same, $bad different"; [ -z "$KEEP" ] && rm -rf $D; [ $bad = 0 ]
