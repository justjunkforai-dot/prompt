#!/bin/bash
# planet -> needle's eye frames again, then the last quarter of the film
S=/tmp/claude-0/s/605899061506/scratchpad; cd $S/bl; export S10FEED=$S/feed60/
mkdir -p ../old/r3/s10sky; for i in $(seq 372 436); do [ -f ../old/r3/s10sky/$(printf %04d $i).png ] || mv ../new/s10/$(printf %04d $i).png ../old/r3/s10sky/; done
python3 render.py s10 1920 1080 2.2 60 ../new/s10 6.88 7.28 2>&1 | grep -v Fontc | tail -1
python3 render.py s10 1920 1080 .80 60 ../new/s10 6.2 7.28 2>&1 | grep -v Fontc | tail -1
python3 plan.py | tail -1
until [ -f ../out/Funkytz_Film_Final_1080p60.mp4 ] && ! pgrep -f 'python3 conform.py' >/dev/null; do sleep 2; done
python3 - <<'P'
import conform as C,multiprocessing as mp,subprocess,os
d=C.S+'/seg';T='Funkytz_Film_Final_1080p60';e=[3420,3720,3990,4260,4560];O=[f'{d}/{T}_3{x}.mp4' for x in 'abcd']
P=[mp.Process(target=C.seg,args=(3,e[k],e[k+1],18.,O[k])) for k in range(4)];[p.start() for p in P];[p.join() for p in P]
open(f'{d}/{T}.txt','w').write(''.join(f"file '{o}'\n" for o in [f'{d}/{T}_{k}.mp4' for k in range(3)]+O));out=C.S+'/out/'+T+'.mp4'
subprocess.run(['ffmpeg','-v','error','-y','-f','concat','-safe','0','-i',f'{d}/{T}.txt','-i',C.S+'/audio/master76.wav','-map','0:v','-map','1:a','-c:v','copy','-c:a','aac','-b:a','320k','-movflags','+faststart',out]);print('FINALDONE',round(os.path.getsize(out)/1e6,1),'MB')
P
