#!/bin/bash
# full-quality render, resumable
cd /tmp/claude-0/s/605899061506/scratchpad/bl; F=../final; mkdir -p $F
r(){ nice -n 5 python3 render.py $1 1920 1080 $2 30 $3 2>&1 | grep -v Fontc; }
if [ ! -f $F/feeds.ok ]; then for f in s12x fa fb fc; do rm -rf ../feed/$f.new; r $f .5 ../feed/$f.new; rm -rf ../feed/$f; mv ../feed/$f.new ../feed/$f; done; touch $F/feeds.ok; fi
r s11 .62 $F/s11; r s12 .64 $F/s12; r s02 .68 $F/s02; r s10 .66 $F/s10; r s01 .55 $F/s01; r s09 .70 $F/s09; r s07 .62 $F/s07; r s05 .75 $F/s05; r s03 .70 $F/s03; r s04 .6 $F/s04; r s06 .6 $F/s06; r s08 .70 $F/s08
echo ALLDONE
