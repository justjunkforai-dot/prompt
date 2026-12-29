#!/bin/bash
S=/tmp/claude-0/s/605899061506/scratchpad; cd $S/bl; date -u +%H:%M; pgrep -f 'bl/(go2|go3|early)\.sh' >/dev/null && echo "queue running" || echo "NOT RENDERING"; tail -3 $S/go2.log 2>/dev/null; python3 plan.py; echo "last 5 min $(find $S/new $S/final60 $S/feed60 -name '[0-9]*.png' -mmin -5 -not -name '*.tmp*' | wc -l)"
