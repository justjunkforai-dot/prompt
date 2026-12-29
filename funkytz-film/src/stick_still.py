"""stick_still.py W H N out cols t1 t2 ... : one process, little memory. N=0: the scene's own n(t)"""
import sys,os,time,eng,cv2,importlib,numpy as np;m=importlib.import_module(os.environ.get("MOD","stick_person"))
W,H,N,out,cols=int(sys.argv[1]),int(sys.argv[2]),int(sys.argv[3]),sys.argv[4],int(sys.argv[5]);E=eng.Eng(W,H);SH=m.Shot(E);E.env('studio');r=[]
for t in map(float,sys.argv[6:]):
    t0=time.time();SH.Nn=N or int(SH.n(t));x=m.post(E.frame(SH,t,SH.Nn,SH.SHUT),t);i=(x.clip(0,1)*255).astype('u1')[:,:,::-1].copy();cv2.putText(i,f'{t:.3f} {time.time()-t0:.1f}s',(6,16),0,.45,(255,255,255),1);r.append(i)
while len(r)%cols:r.append(r[0]*0)
cv2.imwrite(out,np.vstack([np.hstack(r[i:i+cols]) for i in range(0,len(r),cols)]),[1,91])
