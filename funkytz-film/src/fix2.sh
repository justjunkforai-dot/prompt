#!/bin/bash
# crisp letter drop + clean colour cuts, then the first quarter of the film again
S=/tmp/claude-0/s/605899061506/scratchpad; cd $S/bl
python3 render.py s04 1920 1080 .6 60 ../new/s04 2>&1 | grep -v Fontc | tail -1
python3 render.py s03 1920 1080 .85 60 ../new/s03 2>&1 | grep -v Fontc | tail -1
python3 plan.py | tail -1
while pgrep -f 'bl/fixend.sh' >/dev/null; do sleep 2; done
python3 - <<'P'
import conform as C,multiprocessing as mp,subprocess,os
d=C.S+'/seg';T='Funkytz_Film_Final_1080p60';e=[0,270,570,840,1140];O=[f'{d}/{T}_0{x}.mp4' for x in 'abcd']
P=[mp.Process(target=C.seg,args=(0,e[k],e[k+1],18.,O[k])) for k in range(4)];[p.start() for p in P];[p.join() for p in P]
L=O+[f'{d}/{T}_{k}.mp4' for k in(1,2)]+[f'{d}/{T}_3{x}.mp4' for x in 'abcd'];assert all(os.path.exists(x) for x in L)
open(f'{d}/{T}.txt','w').write(''.join(f"file '{o}'\n" for o in L));out=C.S+'/out/'+T+'.mp4'
subprocess.run(['ffmpeg','-v','error','-y','-f','concat','-safe','0','-i',f'{d}/{T}.txt','-i',C.S+'/audio/master76.wav','-map','0:v','-map','1:a','-c:v','copy','-c:a','aac','-b:a','320k','-movflags','+faststart',out]);print('FILMREADY',round(os.path.getsize(out)/1e6,1),'MB')
P
