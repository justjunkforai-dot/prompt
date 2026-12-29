"""still.py mod W H N out t1 t2 ... : contact sheet of local times, 4 procs"""
import sys,importlib,time;from concurrent.futures import ProcessPoolExecutor as Pool
def job(a):
    mod,W,H,N,t=a;import eng;global E,SH
    if 'E' not in globals():
        m=importlib.import_module(mod);E=eng.Eng(W,H);SH=m.Shot(E);E.env(SH.ENV);globals()['M']=m
        if hasattr(m,'pre'):m.pre(E)
    k=SH.n(t) if hasattr(SH,'n') else SH.N if hasattr(SH,'N') else N;N=N or k
    t0=time.time();x=M.post(E.frame(SH,t,N,getattr(SH,'SHUT',.5)),t) if not hasattr(SH,'render') else SH.render(E,t,N);return t,(x.clip(0,1)*255).astype('u1')[:,:,::-1],time.time()-t0
if __name__=='__main__':
    mod,W,H,N,out=sys.argv[1],int(sys.argv[2]),int(sys.argv[3]),int(sys.argv[4]),sys.argv[5];ts=[float(x) for x in sys.argv[6:]]
    with Pool(min(4,len(ts))) as p:r=list(p.map(job,[(mod,W,H,N,t) for t in ts]))
    import numpy as np,cv2;c=int(np.ceil(np.sqrt(len(r))));c=min(c,3) if len(r)<=9 else 4
    ims=[cv2.putText(i.copy(),f'{t:.2f}s {d:.1f}s',(6,16),0,.45,(255,255,255),1) for t,i,d in r]
    while len(ims)%c:ims.append(ims[0]*0)
    cv2.imwrite(out,np.vstack([np.hstack(ims[i:i+c]) for i in range(0,len(ims),c)]),[1,90])
