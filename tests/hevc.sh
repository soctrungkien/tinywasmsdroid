#!/bin/bash
# hevc.sh [names]: streams from x265 with many settings must decode to the pictures that the encoder saw (it adds checksums), and bit for bit like in ffmpeg. AVC: the example program, if it is built already. V=1: a line for each
cd "$(dirname "$0")/.."; [ -n "$AVC" ] || cargo build --release -q -p tinydroid-core --example avc 2>/dev/null; A=${AVC:-target/release/examples/avc}; D=${D:-$(mktemp -d)}; J=${J:-$(nproc)}; W=" $* "
S="-f lavfi -i testsrc2=s=354x288:r=25:d=1.6,noise=alls=12:allf=t"; M="-f lavfi -i mandelbrot=s=416x240:r=30:end_pts=60 -t 2"
# several at a time: each stream has files of its own, and a line for every finding
t() { [ "$W" = "  " ] || [[ "$W" = *" $1 "* ]] || return; while [ $(jobs -rp | wc -l) -ge $J ]; do wait -n; done; one "$@" > $D/$1.txt 2>&1 & }
one() { # name, source, x265 parameters, more for ffmpeg
    ffmpeg -v error -y $2 -pix_fmt yuv420p -c:v libx265 $4 -x265-params log-level=none:pools=1:frame-threads=1:hash=3:$3 -f hevc $D/$1.h265 < /dev/null || { echo "BAD $1: not encoded"; return; }
    ffmpeg -v error -y -i $D/$1.h265 -f rawvideo -pix_fmt yuv420p $D/$1.a < /dev/null
    w=$(ffprobe -v error -select_streams v -show_entries stream=coded_width -of csv=p=0 $D/$1.h265 | head -1)
    c=$(timeout 60 $A $D/$1.h265 --sum $w 2>&1) || echo "BAD $1: not what the encoder made: $c"
    r=$(timeout 60 $A $D/$1.h265 $D/$1.b 2>&1 | tail -1)
    q=$(timeout 60 $A $D/$1.h265 --player 2>&1) || echo "BAD $1 in a player: $q"
    # the same with units missing or damaged
    case $1 in slices|wpp-slices|ctu16|medium|constrained|lossless-cu) l=$(timeout 120 $A $D/$1.h265 --lost 2>&1) || echo "BAD $1 with losses: $l"; q="$q; with losses: $l";; esac
    if cmp -s $D/$1.a $D/$1.b; then echo "ok $1: same, $r; in a player: $q"
    # ffmpeg 6.1 makes mistakes in the chroma of units of 16x16 (x265 and libde265 agree with each other)
    elif [ $1 = ctu16 ] && [ "${c%, 0 wrong}" != "$c" ]; then echo "ok $1: like the encoder's, not like ffmpeg's; $r; in a player: $q"
    else echo "BAD $1: DIFFERENT, $r; $(cmp $D/$1.a $D/$1.b 2>&1 | head -1)"; fi
    rm -f $D/$1.a $D/$1.b
}
t intra-plain "$S" "keyint=1:qp=27:no-sao=1:no-deblock=1:no-signhide=1:wpp=0"
t intra "$S" "keyint=1:qp=27:wpp=0"
t intra-32 "$M" "keyint=1:crf=30:ctu=32"
t p "$S" "bframes=0:keyint=100:qp=28:no-sao=1:no-deblock=1:no-weightp=1:wpp=0"
t p-filters "$S" "bframes=0:keyint=100:qp=30:wpp=0"
t b "$S" "bframes=3:keyint=100:qp=28:no-weightb=1"
t medium "$M" "crf=24" "-preset medium"
t slow "$S" "crf=22:rect=1:amp=1:tu-inter-depth=4:tu-intra-depth=4:max-merge=5:bframes=8:ref=5" "-preset slower"
t veryslow "$M" "crf=18" "-preset veryslow"
t fast "$M" "crf=28" "-preset ultrafast"
t phone "$M" "bitrate=500:vbv-maxrate=700:vbv-bufsize=1000"
t ctu16 "$S" "ctu=16:crf=25:amp=1:rect=1"
t ctu32 "$S" "ctu=32:min-cu-size=16:crf=25"
t min32 "$M" "ctu=64:min-cu-size=32:crf=25"
t tu8 "$S" "max-tu-size=8:crf=25:ctu=32"
t aq "$S" "aq-mode=3:aq-strength=2:qg-size=8:crf=26:cbqpoffs=5:crqpoffs=-6"
t aq32 "$S" "aq-mode=2:aq-strength=3:qg-size=32:crf=26"
t slices "$S" "slices=4:crf=26"
t wpp-slices "$S" "slices=3:crf=26:ctu=32"
t tskip "$S" "tskip=1:crf=20" "-preset slow"
t lists "$S" "scaling-list=default:crf=24:tskip=1"
t constrained "$S" "constrained-intra=1:crf=25:intra-refresh=0"
t refresh "$S" "intra-refresh=1:crf=25:keyint=20:constrained-intra=1"
t weight "-f lavfi -i testsrc2=s=320x240:r=25:d=2,fade=in:0:25,fade=out:25:25" "weightp=1:weightb=1:crf=22:bframes=3"
t lossless "$M" "lossless=1" "-t 0.6"
t lossless-cu "$S" "cu-lossless=1:crf=8" "-t 1 -preset slow"
t strong "-f lavfi -i gradients=s=640x360:r=25:d=1" "crf=16:strong-intra-smoothing=1"
t deblock "$S" "deblock=6,-6:crf=34"
t deblock2 "$S" "deblock=-6,6:crf=34"
t low-qp "$S" "qp=3" "-t 0.8"
t high-qp "$S" "qp=50"
t open-gop "$M" "open-gop=1:keyint=15:min-keyint=15:bframes=4:b-pyramid=1:crf=26"
t layers "$M" "temporal-layers=2:bframes=3:crf=26"
t merge-level "$M" "pme=1:pmode=1:crf=26:limit-refs=0:max-merge=3"
t tmvp-off "$S" "no-temporal-mvp=1:crf=26:max-merge=2"
t tiny "-f lavfi -i testsrc=s=50x34:r=25:d=1" "crf=20:ctu=16"
t tall "-f lavfi -i testsrc2=s=136x632:r=25:d=1" "crf=24"
wait; [ -n "$V" ] && cat $D/*.txt || grep -h ^BAD $D/*.txt; ok=$(cat $D/*.txt | grep -c "^ok"); bad=$(cat $D/*.txt | grep -c "^BAD")
echo "$ok same, $bad different"; [ -z "$KEEP" ] && rm -rf $D; [ $bad = 0 ]
