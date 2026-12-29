#!/bin/bash
# improved cut: changed frames go to ../new, untouched odd frames to ../final60. safe to start again at any time
cd /tmp/claude-0/s/605899061506/scratchpad/bl; S=/tmp/claude-0/s/605899061506/scratchpad; export S10FEED=$S/feed60/
exec 9>../go2.lock; flock -n 9 || { echo already running; exit 0; }
while pgrep -f 'bl/early\.sh' >/dev/null; do sleep 2; done
find ../new ../final60 ../feed60 -name '*.tmp.*' -delete 2>/dev/null
r(){ nice -n 10 python3 render.py $1 1920 1080 $2 60 $3 $4 $5 2>&1 | grep -v Fontc; }
n(){ python3 - $1 <<'P' | while read a b; do r $1 $2 ../new/$1 $a $b </dev/null; done
import sys;sys.path.insert(0,'.');import plan
for a,b in plan.CH[sys.argv[1]]:print(a,b)
P
}
r s07 .62 ../final60/s07; r s03 .70 ../final60/s03
# scenes render in any order: whichever is approved (its ok file exists) and not finished goes next
#        name  gates (ok files)  command
job(){ case $1 in
 s12) n s12 1.0;; s07b) r s07 1.0 ../new/s07 6 8;; s07a) n s07 .75;; s11) r s11 2.0 ../new/s11 13.34 13.58; n s11 .70;; s02) n s02 .75;;
 s05) n s05 .75;; s09) n s09 .85;; s08) n s08 .80;; s03) n s03 .75;; s06) n s06 .75;; esac; }
gate(){ case $1 in s07b) echo s07;; s07a) echo s07w;; s05) echo ppl;; s09) echo "ppl s09";; *) echo $1;; esac; }
left="s12 s07b s03 s06 s11 s02 s07a s05 s09 s08"
while [ -n "$left" ]; do ran=0
  for j in $left; do ok=1; for x in $(gate $j); do [ -f ../$x.ok ] || ok=0; done
    if [ $ok = 1 ]; then job $j; left=$(echo " $left " | sed "s/ $j / /;s/^ *//;s/ *$//"); ran=1; break; fi; done
  [ $ran = 1 ] || sleep 3
done
while [ ! -f ../s10.ok ]; do sleep 3; done
r s12x .6 ../feed60/s12x; r fa .6 ../feed60/fa; r fb .6 ../feed60/fb
[ -f ../feed60/clips.ok ] || { python3 recclips.py && touch ../feed60/clips.ok; }; r fc .5 ../feed60/fc
r s10 2.2 ../new/s10 6.88 7.46; n s10 .80
python3 plan.py; echo GO2DONE
