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
# scenes render in any order: whichever is approved (its ok file exists) and not finished goes next
job(){ case $1 in s12a) r s12 .85 ../new/s12 0 4;; s12b) r s12 .85 ../new/s12 4 8;; s07a) r s07 .80 ../new/s07 0 4;; s07b) r s07 .85 ../new/s07 4 8;; s11) n s11 .75;; s02) n s02 .75;; s05) n s05 .80;; s09) n s09 .85;; s08) n s08 .80;; s06) n s06 .80;; esac; }
left="s06 s05 s09 s08 s12a s12b s07b s07a s11 s02"
while [ -n "$left" ]; do ran=0
  for j in $left; do if [ -f ../r3_$j.ok ]; then job $j; left=$(echo " $left " | sed "s/ $j / /;s/^ *//;s/ *$//"); ran=1; break; fi; done
  [ $ran = 1 ] || sleep 3
done
while [ ! -f ../s10.ok ]; do sleep 3; done
r s12x .6 ../feed60/s12x; r fa .6 ../feed60/fa; r fb .6 ../feed60/fb
[ -f ../feed60/clips.ok ] || { python3 recclips.py && touch ../feed60/clips.ok; }; r fc .5 ../feed60/fc
r s10 2.2 ../new/s10 6.88 7.46; n s10 .80
python3 plan.py; echo GO2DONE
