"""conform.py out.mp4 [t0 t1] : grade + transitions + encode, 4 segments in parallel, then mux audio"""
import sys,os,math,subprocess,multiprocessing as mp,numpy as np,cv2
import plan;cv2.setNumThreads(1);S='/tmp/claude-0/s/605899061506/scratchpad';FPS=60;D=76.;W,H=1920,1080
TL=[('s01',0,4),('s02',4,10),('s03',10,14),('s04',14,18),('s05',18,22),('s06',22,26),('s07',26,34),('s08',34,38),('s09',38,46),('s12',46,54),('s10',54,62),('s11',62,76)]
ZC=[(10.,1.),(14.,.8),(22.,.9),(24.,.7),(26.,.9),(30.,.8),(32.,.55),(34.,.8),(38.,.8),(42.,.8),(46.,.9),(50.,1.),(52.,.8),(62.,1.)]   # zoom-smear cuts
HIT=[(10+i*.25,.45) for i in range(7)]+[(h,.7) for h in(12.,12.5,13.,13.5)]+[(16.,1.),(16.5,.4),(17.,.4),(17.5,.4)]+[(19+i*.5,.45) for i in range(6)]+[(23.5,1.3),(25.,.9),(25.5,.8),(30.,1.2),(30.5,.8),(31.,.8)]+[(34+i*.5,.6) for i in range(4)]+[(36+i*.25,.45) for i in range(6)]+[(38.,1.),(43.5,.6)]+[(46+i*.25,.45) for i in range(8)]+[(48.,.8),(48.5,.7),(49.,.7),(49.25,.7),(52.,.8),(52.5,.7),(53.,.7),(53.5,.8),(54.,.4),(55.5,.5),(57.,.6),(62.,1.2),(64.,1.6),(68.,1.4),(69.,.35),(69.25,.35),(69.5,.35),(73.5,.5)]
FL=[(10.,.35),(16.,.25),(30.,.30),(38.,.25),(64.,.22)]
yy,xx=np.mgrid[0:H,0:W].astype('f4');rr=np.hypot((xx-W/2)/(W/2),(yy-H/2)/(H/2)*.8);VG=(1-.20*np.clip(rr-.45,0,1)**1.7)[...,None].astype('f4')
# cold open: the clothes hit first. two garments, five frames each, on each metal ring
BURST=[]   # the flashes of the first cut looked like flicker; the clothes now ride on the needle itself (s01, steelr)
def src(f):
    t=f/FPS
    for h,L in BURST:
        j=f-int(round(h*FPS))
        if 0<=j<5*len(L):
            n,i=L[j//5];im=cv2.imread(plan.path(n,i+j%5))
            if im is not None:return zoom(despeck(im).astype("f4"),1.045-.009*(j%5))
    for n,a,b in TL:
        if a<=t+1e-6<b:
            i=int(round((t-a)*FPS));p=plan.path(n,i);im=cv2.imread(p)
            if im is None:p=f'{S}/feed/{n}/{i//4:04d}.jpg';im=cv2.imread(p);im=np.full((H,W,3),40,'u1') if im is None else cv2.resize(im,(W,H),interpolation=cv2.INTER_CUBIC)
            return despeck(im).astype('f4')
def despeck(a):
    m=a.max(2);k=np.array([[1,1,1,1,1],[1,0,0,0,1],[1,0,0,0,1],[1,0,0,0,1],[1,1,1,1,1]],'u1');r=cv2.dilate(m,k);h=(m.astype('i2')-r>38);
    if h.any() and h.sum()<4000:h=cv2.dilate(h.astype('u1'),np.ones((3,3),'u1'))>0;b=cv2.medianBlur(a,5);a=a.copy();a[h]=b[h]
    return a
def zoom(a,k,dx=0,dy=0):M=np.array([[k,0,W/2*(1-k)+dx],[0,k,H/2*(1-k)+dy]],'f4');return cv2.warpAffine(a,M,(W,H),flags=cv2.INTER_LINEAR,borderMode=cv2.BORDER_REFLECT_101)
def frame(f,G):
    a=src(f);t=f/FPS
    for c,g in ZC:
        d=(f-int(round(c*FPS)))*30./FPS;am=float(np.interp(d,[-4,-3,-2,-1,-.5],[0,.035,.10,.26,.33]) if d<0 else np.interp(d,[0,1,2,3],[.20,.075,.025,0]))
        if am>.004:
            am*=g;n=6 if am<.04 else 14
            if d<0:a=sum(zoom(a,1+am*(i/n)*1.3) for i in range(n))/n
            else:a=sum(zoom(a,1.+am*(1-i/n)) for i in range(n))/n
    k=0.;z=0.
    for h,g in HIT:
        q=t-h
        if -.001<=q<.5:k+=g*math.exp(-q*15);z+=g*math.exp(-q*12)
    if t<75.9:
        ca=.0007+.0042*min(k,1.8)
        if z>.03:a=zoom(a,1+.010*min(z,1.6),2.4*z*math.sin(t*151),2.4*z*math.cos(t*133))
        a=np.dstack([zoom(a[...,0],1+ca),a[...,1],zoom(a[...,2],1+.00001-ca*.0+ca*.0)]) if 0 else np.dstack([zoom(a[...,0],1+ca),a[...,1],zoom(a[...,2],max(1.,1-ca*.5))]) 
    for h,g in FL:
        q=t-h
        if -.001<=q<.25:a=a+(255-a)*g*math.exp(-q*22)
    a=a*VG;r=np.random.default_rng(f);g=G[r.integers(len(G))];oy,ox=r.integers(0,200,2);g=g[oy:oy+H,ox:ox+W]
    lum=a.mean(2,keepdims=True)/255.;fd=.8+.2*min(1.,max(0.,(D-t)/1.0),t/1.0);a=a+g[...,None]*(1.4+1.9*lum*(1-lum)*2)*fd
    return np.clip(a+.5,0,255).astype('u1')
def seg(k,f0,f1,crf,o):
    rng=np.random.default_rng(9);G=[]
    for i in range(6):n=rng.normal(size=(H+200,W+200)).astype('f4');n=n*.55+cv2.GaussianBlur(n,(0,0),.8)*1.5;G.append(n/n.std())
    p=subprocess.Popen(['ffmpeg','-v','error','-y','-f','rawvideo','-pix_fmt','bgr24','-s',f'{W}x{H}','-r',str(FPS),'-i','-','-vf','scale=out_color_matrix=bt709:out_range=tv,format=yuv420p','-c:v','libx264','-preset','medium','-crf',str(crf),'-profile:v','high','-level','4.2','-tune','film','-g','120','-bf','2','-x264-params','threads=2:open-gop=0','-maxrate','26M','-bufsize','30M','-color_primaries','bt709','-color_trc','bt709','-colorspace','bt709',o],stdin=subprocess.PIPE)
    for f in range(f0,f1):p.stdin.write(frame(f,G).tobytes())
    p.stdin.close();p.wait()
if __name__=='__main__':
    out=sys.argv[1];t0=float(sys.argv[2]) if len(sys.argv)>2 else 0;t1=float(sys.argv[3]) if len(sys.argv)>3 else D;crf=float(os.environ.get('CRF','18'));f0,f1=int(t0*FPS),int(t1*FPS)
    miss=[(n,i) for n,a,b in TL for i in range((b-a)*FPS) if t0<=a+i/FPS<t1 and not os.path.exists(plan.path(n,i))];print('missing final frames',len(miss),sorted({m[0] for m in miss}))
    e=[f0+round((f1-f0)*k/4/30)*30 for k in range(5)];e[-1]=f1;d=S+'/seg';os.makedirs(d,exist_ok=True);tag=os.path.basename(out)[:-4];O=[f'{d}/{tag}_{k}.mp4' for k in range(4)]
    P=[mp.Process(target=seg,args=(k,e[k],e[k+1],crf,O[k])) for k in range(4) if e[k+1]>e[k]];[p.start() for p in P];[p.join() for p in P]
    open(f'{d}/{tag}.txt','w').write(''.join(f"file '{o}'\n" for k,o in enumerate(O) if e[k+1]>e[k]));subprocess.run(['ffmpeg','-v','error','-y','-f','concat','-safe','0','-i',f'{d}/{tag}.txt','-ss',str(t0),'-t',str(t1-t0),'-i',S+'/audio/master76.wav','-map','0:v','-map','1:a','-c:v','copy','-c:a','aac','-b:a','320k','-movflags','+faststart',out]);print(out,round(os.path.getsize(out)/1e6,1),'MB')
