"""hard-link finished 30 fps frames i to 60 fps slot 2i (same instant, same shutter)"""
import os,sys
S='/tmp/claude-0/s/605899061506/scratchpad'
for n in sys.argv[1:]:
    a,b=f'{S}/final/{n}',f'{S}/final60/{n}';os.makedirs(b,exist_ok=True);k=0
    for f in sorted(os.listdir(a)):
        if len(f)==8 and f.endswith('.png'):
            d=f'{b}/{2*int(f[:4]):04d}.png'
            if not os.path.exists(d):os.link(f'{a}/{f}',d);k+=1
    print(n,'linked',k)
