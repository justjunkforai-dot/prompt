#!/bin/bash
# when the enlarged photos the scenes need are there: build textures and let the queue render the people scenes
S=/tmp/claude-0/s/605899061506/scratchpad; cd $S/bl; C=../assets/ppl/cut
for f in king-stay-focused_0 saragarhi-1897_0 dealer_0 too-cute-panda_0 balance_0 dragon-touch-tee_0; do until [ -f $C/${f}_s.png ]; do sleep 2; pgrep -f upp.py >/dev/null || break; done; done
sleep 1; pkill -f "upp.py" ; nice -n 8 python3 pplprep.py 2>&1 | grep -v Font && touch ../ppl.ok && echo PPLREADY
