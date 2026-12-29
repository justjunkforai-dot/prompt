"""join check: s10 frame vs the picture it must continue, with difference numbers. usage recj.py out t..."""
import sys,numpy as np,cv2,time;from concurrent.futures import ProcessPoolExecutor as P
def job(t):
    import s10,eng;global E,SH
    if 'E' not in globals():E=eng.Eng(960,540);SH=s10.Shot(E)
    t0=time.time();raw=E.frame(SH,t,12,.5);T0,n=[(a,b) for a,b in((0.,'s12x'),(1.5,'fa'),(3.,'fb')) if a<=t][-1];full=s10.post(raw,t);h,w=raw.shape[:2]
    pure=s10.post(raw,t0+1e3 if False else 1.4) if t<3 else s10.srgb(s10.tone(s10.bloom(raw,.12,.9),.80))   # without the crossfade
    d=np.exp(s10.K*(t-T0)) if T0<3 else np.exp(np.log(13./s10.D0)/3.2*(t-T0));f=s10.fr(n,int(round((t-T0)*30)),1920,1080).astype('f4')/255.;M=np.array([[w/1920/d,0,w/2*(1-1/d)],[0,h/1080/d,h/2*(1-1/d)]]);g=cv2.warpAffine(f,M,(w,h),flags=cv2.INTER_AREA)
    # best sub-pixel shift + residual inside the print
    A=cv2.cvtColor(pure.astype('f4'),cv2.COLOR_RGB2GRAY);B=cv2.cvtColor(g,cv2.COLOR_RGB2GRAY);y0,y1,x0,x1=int(h/2-h/2/d*.92),int(h/2+h/2/d*.92),int(w/2-w/2/d*.92),int(w/2+w/2/d*.92);a,b=A[y0:y1,x0:x1],B[y0:y1,x0:x1];(sx,sy),_=cv2.phaseCorrelate(a.astype('f8'),b.astype('f8'))
    return t,(np.hstack([pure,full])*255).clip(0,255).astype('u1')[:,:,::-1],(sx*2,sy*2),float(np.abs(a-b).mean()*255),float((a-b).mean()*255),time.time()-t0
if __name__=='__main__':
    ts=[float(x) for x in sys.argv[2:]]
    with P(min(4,len(ts))) as p:r=list(p.map(job,ts))
    for t,_,s,e,m,q in r:print(f't={t:.2f} shift px@1080p ({s[0]:+.2f},{s[1]:+.2f}) mean abs diff {e:.1f}/255 bias {m:+.1f}  {q:.1f}s')
    cv2.imwrite(sys.argv[1],np.vstack([cv2.resize(cv2.putText(i,f'{t:.2f} raw | with crossfade',(8,20),0,.6,(255,255,255),2),None,fx=.75,fy=.75,interpolation=cv2.INTER_AREA) for t,i,*_ in r]))
