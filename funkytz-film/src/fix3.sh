#!/bin/bash
# after the last check: opening with the prints on the needle, whole words on the wall, clean wall shadow, soft dust; then the parts of the film that hold them
S=/tmp/claude-0/s/605899061506/scratchpad; cd $S/bl; export S10FEED=$S/feed60/; O=$S/old/r4
mv_(){ mkdir -p $O/$1; for i in $(seq $2 $3); do f=$(printf %04d $i).png; [ -f $S/new/$1/$f ] && [ ! -f $O/$1/$f ] && mv $S/new/$1/$f $O/$1/$f; done; }
r(){ python3 render.py $1 1920 1080 $2 60 ../new/$1 $3 $4 2>&1 | grep -v Fontc | tail -1; }
mv_ s12 360 449; mv_ s09 240 479; mv_ s10 372 479
r s01 .70 .4 4; r s12 .85 6 7.5; r s09 .80 4 8; r s10 2.2 6.88 7.28; r s10 .80 6.2 8
python3 plan.py | tail -1
python3 - <<'P'
import conform as C,multiprocessing as mp,subprocess,os
d=C.S+'/seg';T='Funkytz_Film_Final_1080p60';J=[(0,0,270,'0a'),(2,2280,2565,'2a'),(2,2565,2850,'2b'),(2,2850,3135,'2c'),(2,3135,3420,'2d'),(3,3420,3570,'3a1'),(3,3570,3720,'3a2')]
with mp.Pool(4) as p:p.starmap(C.seg,[(k,a,b,18.,f'{d}/{T}_{n}.mp4') for k,a,b,n in J],chunksize=1)
L=[f'{d}/{T}_{n}.mp4' for n in '0a 0b 0c 0d 1 2a 2b 2c 2d 3a1 3a2 3b 3c 3d'.split()];assert all(os.path.exists(x) for x in L)
open(f'{d}/{T}.txt','w').write(''.join(f"file '{o}'\n" for o in L));out=C.S+'/out/Funkytz_Film_Final_v2_1080p60.mp4'
subprocess.run(['ffmpeg','-v','error','-y','-f','concat','-safe','0','-i',f'{d}/{T}.txt','-i',C.S+'/audio/master76.wav','-map','0:v','-map','1:a','-c:v','copy','-c:a','aac','-b:a','320k','-movflags','+faststart',out]);print('V2READY',round(os.path.getsize(out)/1e6,1),'MB')
P
