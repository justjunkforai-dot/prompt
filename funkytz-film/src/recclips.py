"""small 15 fps copies of finished shots for the prints on the planet: ../final/sXX -> ../feed/clips/sXX (480x270). run after those shots are final, before fc"""
import os,sys,cv2,glob;from concurrent.futures import ProcessPoolExecutor as P
S='/tmp/claude-0/s/605899061506/scratchpad';FD=os.environ.get('S10FEED',S+'/feed/')
def one(a):
    s,d=a;i=cv2.imread(s);cv2.imwrite(d,cv2.resize(i,(480,270),interpolation=cv2.INTER_AREA),[1,92])
if __name__=='__main__':
    J=[]
    for c in sys.argv[1:] or ['s02','s03','s04','s05','s06','s07','s08','s09']:
        f=sorted(glob.glob(f'{S}/final/{c}/[0-9]*.png'));f=[x for x in f if len(os.path.basename(x))==8];need={'s02':180,'s07':240,'s09':240}.get(c,120)
        if len(f)<need:print(c,'skipped, only',len(f),'of',need);continue
        os.makedirs(f'{FD}clips/{c}',exist_ok=True);J+=[(x,f'{FD}clips/{c}/{i:04d}.jpg') for i,x in enumerate(f[::2])]
    with P(3) as p:list(p.map(one,J,chunksize=8))
    print('clips',len(J))
