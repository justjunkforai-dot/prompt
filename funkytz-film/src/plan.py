"""which frames of the improved cut must come from ../new (changed scenes) and which stay from ../final60"""
import os,sys
S='/tmp/claude-0/s/605899061506/scratchpad';FPS=60
DUR=dict(s01=4,s02=6,s03=4,s04=4,s05=4,s06=4,s07=8,s08=4,s09=8,s12=8,s10=8,s11=14)
CH=dict(s01=[(.4,4)],s03=[(0,4)],s04=[(0,4)],s06=[(0,4)],s02=[(0,6)],s05=[(0,4)],s08=[(0,4)],s07=[(0,8)],s09=[(0,8)],s12=[(0,8)],s10=[(0,8)],s11=[(0,14)])
def rng(r):return range(int(round(r[0]*FPS)),int(round(r[1]*FPS)))
NEW={n:set(i for r in v for i in rng(r)) for n,v in CH.items()}
def path(n,i):return f'{S}/new/{n}/{i:04d}.png' if i in NEW.get(n,()) else f'{S}/final60/{n}/{i:04d}.png'
def miss(n):return [i for i in range(DUR[n]*FPS) if not os.path.exists(path(n,i))]
def status():
    o={n:(DUR[n]*FPS-len(miss(n)),DUR[n]*FPS) for n in DUR};return o
if __name__=='__main__':
    o=status();print(' '.join(f'{n} {a}/{b}' for n,(a,b) in o.items()));print('done',sum(a for a,_ in o.values()),'of',sum(b for _,b in o.values()))
