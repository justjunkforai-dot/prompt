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
n s08 .70; n s12 .64; n s07 .62; r s09 .70 ../new/s09 3.95 8; n s02 .62
r s12x .5 ../feed60/s12x; r fa .5 ../feed60/fa; r fb .5 ../feed60/fb
r s11 2.0 ../new/s11 13.34 13.58; n s11 .62
# scenes with real people: need ../ppl.ok (cut-outs and scene code approved)
while [ ! -f ../ppl.ok ]; do sleep 2; done
n s05 .75; n s09 .70
[ -f ../feed60/clips.ok ] || { python3 recclips.py && touch ../feed60/clips.ok; }; r fc .5 ../feed60/fc
r s10 2.2 ../new/s10 6.88 7.46; n s10 .66
python3 plan.py; echo GO2DONE
