#!/bin/bash
# everything still to render, in order; safe to start any number of times: one copy runs, finished frames are skipped
cd /tmp/claude-0/s/605899061506/scratchpad/bl; export S10FEED=/tmp/claude-0/s/605899061506/scratchpad/feed60/
exec 9>../go.lock; flock -n 9 || { echo already running; exit 0; }
while pgrep -f 'bl/q[23]\.sh' >/dev/null; do sleep 5; done   # let the older queues finish first
find ../final ../final60 ../feed60 -name '*.tmp.*' -delete 2>/dev/null
r(){ nice -n 10 python3 render.py $1 1920 1080 $2 $3 $4 $5 $6 2>&1 | grep -v Fontc; }
r s05 .75 30 ../final/s05; r s08 .70 30 ../final/s08; r s07 .62 30 ../final/s07; r s09 .70 30 ../final/s09; r s11 .62 30 ../final/s11
mkdir -p ../feed60/s12x ../final60
for f in ../feed/s12x/[0-9]*.png; do i=$((10#$(basename $f .png))); ln -f $f ../feed60/s12x/$(printf %04d $((2*i))).png; done
r s12x .5 60 ../feed60/s12x; r fa .5 60 ../feed60/fa; r fb .5 60 ../feed60/fb; [ -f ../feed60/clips.ok ] || { python3 recclips.py && touch ../feed60/clips.ok; }; r fc .5 60 ../feed60/fc
r s10 .66 60 ../final60/s10
python3 to60.py s01 s02 s03 s04 s05 s06 s07 s08 s09 s11 s12
for x in "s01 .55" "s11 .62" "s12 .64" "s09 .70" "s05 .75" "s08 .70" "s07 .62" "s02 .68" "s03 .70" "s04 .6" "s06 .6"; do set -- $x; r $1 $2 60 ../final60/$1; done
echo GODONE
