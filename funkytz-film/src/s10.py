from type3d import *
from tee import TWIST
from s09 import WH,BK
import s01,functools
FD=os.environ.get('S10FEED',S+'/feed/')
@functools.lru_cache(maxsize=90)
def fr(name,i,w,h):
    import glob
    d=FD+name
    if name not in _n:_n[name]=len(glob.glob(d+'/????.*'))
    n=_n[name];i=max(0,min(n-1,i));f=f'{d}/{i:04d}.jpg';f=f if os.path.exists(f) else f[:-3]+'png';a=cv2.imread(f)
    if a is None:a=np.full((h,w,3),90,'u1')
    return cv2.resize(a,(w,h),interpolation=cv2.INTER_AREA)[:,:,::-1] if a.shape[1]!=w else a[:,:,::-1]
_n={}
def chest(py=-.31):
    '''where the middle of the print sits on the draped tee'''
    z=np.load(A+'/sim/tee.mesh.npz');u,p=z['uv'],z['p'];m=(z['k']<.5)&(np.hypot(u[:,0],u[:,1]-py)<.03);return float(p[m,1].mean()),float(p[m,2].mean())
FOV=36.;PW=.355;PY=-.31;FS=.93;WY,CHZ=chest(PY)   # FS: size of the print while it is held flat to the lens
D0=PW*FS*.998/(2*math.tan(math.radians(FOV/2))*16/9);K=math.log(1.30/D0)/1.5
WT=tuple(np.array(WH)*.85);BT=(.021,.020,.0195)
# the print starts as a flat sheet filling the lens, then the cloth relaxes into its folds (uBend.w: 1 flat .. 0 draped)
FLAT='''void deform(inout vec3 q,inout vec3 m){if(uBend.w>0.&&k<.5){vec2 c=u-vec2(0.,%.5f),o=max(abs(c)-vec2(%.5f,%.5f),0.);float g=uBend.w*exp(-dot(o,o)*170.);q=mix(q,vec3(c*%.5f+vec2(0.,%.5f),%.5f),g);m=normalize(mix(m,vec3(0.,0.,1.),g));}
'''%(PY,PW/2+.012,PW*9/32+.012,FS,WY,CHZ)+TWIST.split('{',1)[1]
relax=lambda t:1-ss(.10,1.15,t)
def ball(E,n=180,m=90):
    a=np.linspace(0,2*np.pi,n+1);b=np.linspace(-np.pi/2,np.pi/2,m+1);A_,B_=np.meshgrid(a,b);P=np.stack([np.cos(B_)*np.sin(A_),np.sin(B_),np.cos(B_)*np.cos(A_)],-1).reshape(-1,3);i=np.arange((n+1)*(m+1)).reshape(m+1,n+1);q=np.stack([i[:-1,:-1],i[:-1,1:],i[1:,1:],i[:-1,:-1],i[1:,1:],i[1:,:-1]],-1).reshape(-1);return Mesh(E,P,P,q,np.stack([A_/6.2832,B_/3.1416+.5],-1).reshape(-1,2))
def lodtee(E,step=.0165):
    '''light tee for the crowd: a sparse, even subset of the draped points, re-triangulated in the flat pattern'''
    f=A+'/sim/s10lod.npz';src=A+'/sim/tee.mesh.npz'
    if not os.path.exists(f) or os.path.getmtime(f)<os.path.getmtime(src):
        from scipy.spatial import cKDTree,Delaunay
        z=np.load(src);uv,k,ix=z['uv'],z['k'],z['idx'];keep=[];tri=[]
        for kk in(0,1):
            v=np.where(k==kk)[0];T_=ix[np.isin(ix,v).all(1)].astype('i8');ed=np.sort(np.vstack([T_[:,[0,1]],T_[:,[1,2]],T_[:,[2,0]]]),axis=1);e,c=np.unique(ed,axis=0,return_counts=True);b=np.unique(e[c==1]);inn=np.setdiff1d(np.unique(T_),b)
            U=uv.astype('f8');sel=[]
            def add(c,r):
                o=np.lexsort((np.round(U[c,0],4),np.round(U[c,1],4)));
                for i in c[o]:
                    if all((U[i]-U[j])@(U[i]-U[j])>r*r for j in sel):sel.append(i)
            add(b,step*.72);bs=len(sel);cn=np.array(sel)
            rg=np.random.default_rng(kk);cand=rg.permutation(inn);q=[U[i] for i in sel]
            for i in cand:
                d=np.linalg.norm(np.array(q)-U[i],axis=1).min()
                if d>step*.86:sel.append(i);q.append(U[i])
            sel=np.array(sel);D=Delaunay(U[sel]).simplices;ce=U[sel][D].mean(1);tc=cKDTree(U[T_].mean(1));dd,_=tc.query(ce);D=D[dd<.0058]
            a=U[sel][D];ab,ac=a[:,1]-a[:,0],a[:,2]-a[:,0];ar=ab[:,0]*ac[:,1]-ab[:,1]*ac[:,0];D=D[np.abs(ar)>1e-7];ar=ar[np.abs(ar)>1e-7];o=sum(map(len,keep))
            P_=z['p'][sel];fn=np.cross(P_[D[:,1]]-P_[D[:,0]],P_[D[:,2]]-P_[D[:,0]]);fl=(fn*z['n'][sel][D].mean(1)).sum(1)<0;D[fl]=D[fl][:,::-1];keep.append(sel);tri.append(D+o)
        i=np.concatenate(keep);tmp=f+f'.{os.getpid()}.npz';np.savez(tmp,p=z['p'][i],n=z['n'][i],uv=z['uv'][i],ext=z['ext'][i],k=z['k'][i],idx=np.vstack(tri).astype('u4'));os.replace(tmp,f)
    z=np.load(f);return Mesh(E,z['p'],z['n'],z['idx'].reshape(-1),z['uv'],z['ext'],z['k'])
# clip, first and last good second: each plays back and forth in its window, so no tee ever rests on a smear or a black frame
CLIPS=[('s03',.6,2.7),('s09',.3,3.3),('s05',1.1,2.9),('s07',2.6,6.1),('s04',2.4,3.9),('s08',.2,3.3),('s06',.6,3.8),('s07',4.3,7.2),('s02',.3,5.6),('s05',2.55,3.9),('s06',2.6,3.9),('s09',5.2,7.8),('s03',1.5,2.8),('s08',1.55,3.3),('s04',.5,3.6),('s09',4.6,6.9)]
def clip(n,t):
    '''frame of print n; uses the small copies made from the finished shots (recclips.py) when they are there'''
    c,a,b=CLIPS[n];L=b-a;u=(t*.9)%(2*L);x=a+(u if u<L else 2*L-u);d='clips/'+c;return fr(d if os.path.isdir(FD+d) else c,int(x*15),480,270)
# whose back: photo, print centre, height, end distance, where the lens settles
BACK=dict(a=('dragon-touch-tee_1',-.006,.030,1.50,2.12,.01,-.01),b=('heart-mini-pink_1',-.012,-.045,1.50,2.05,.02,.09))
class Shot:
    DUR=8.;N=22;ENV='studio';SHUT=.36;SHJ=.012;CLEAN=1.
    def n(s,t):return 34 if t>=6.2 else 30 if t<3.0 else 20
    def __init__(s,E):
        E.env('studio');E.env('dark');E.weave('knit');s.tee=garment(E,'tee-m');s.lod=lodtee(E);s.card=quad(E);s.nd=None;s.E=E
        rows=[];Rr=2.46;s.R=Rr
        for j in range(-4,5):
            ph=j*20/57.2958;n=max(3,int(round(2*math.pi*Rr*math.cos(ph)/.70)));w=2*math.pi*Rr*math.cos(ph)/n
            for i in range(n):x=(i-n//2)*w+(w*.5 if j%2 else 0);rows.append((x,j*20/57.2958*Rr,j,i))
        s.g=rows;rng=np.random.default_rng(4);s.til=[int((abs(i)*5+(j+4)*7)%16) for _,_,j,i in rows];s.dk=[(i+j)%2==0 for _,_,j,i in rows];s.buf=E.ctx.buffer(reserve=64*len(rows),dynamic=True);s.at=np.zeros((1080,1920,4),'u1');s.at[...,3]=255
        s.ring=Tube(E,2600,6);a=np.linspace(0,1,2600);an=a*2*math.pi*13;r=3.55+.95*a+.05*np.sin(an*3.1);s.ring.set(np.stack([np.cos(an)*r,.05*np.sin(an*2.3+a*40),np.sin(an)*r],-1),.021);rb=r+.0365;s.ring2=Tube(E,2600,6);s.ring2.set(np.stack([np.cos(an)*rb,.05*np.sin(an*2.3+a*40)-.018,np.sin(an)*rb],-1),.025);s.core=ball(E);rg=np.random.default_rng(7);s.stars=[(nz(rg.normal(size=3))*rg.uniform(18,30),rg.uniform(.02,.05),rg.uniform(.3,1)) for _ in range(150)]
    def up(s,E,name,a):
        b=np.empty(a.shape[:2]+(4,),'u1');b[...,:3]=a;b[...,3]=255;E.tex(name,b,wrap=False)
    def level(s,E,t,feed,bg,cl_,seed):
        """t 0..1.5 zooming out of the print; then holds"""
        E.defaults();E.env('studio');u=t if t<1.5 else 1.5+.5*(1-math.exp(-(t-1.5)*2))*.12;d=D0*math.exp(K*u);z=pr(0,1.5,t)
        if E.si==0:s.up(E,'lv',feed(t))   # local time: the frame that follows the join
        w=ss(.1,1.5,t);e=np.array([.10*math.sin(t*1.4+seed)*w,WY+.03*w,CHZ+d]);g=np.array([0,WY-.080*w,CHZ]);E.cam(e,g,fov=FOV,focus=d,ap=.0042*w,near=.04,far=30,roll=(.16*w*(1 if seed%2 else -1))*math.sin(min(t,1.5)*1.6))
        E.u.update(uKeyPos=(-2.2,1.7,2.8),uKeyCol=(1.9,1.86,1.78),uAmb=.72,uSky=.6,uRim=tuple(np.array([.62,.62,.66])*w*(1. if cl_[0]<.1 else .35)),uRimDir=(.65,.35,-.65));E.keyc=(0,-.35,-.1);E.keyr=1.45;E.keysize=.20;E.skyr=1.6
        E.draw(s.card,'plain',tr(0,-.33,-.6)@sc(9,5,1),uBase=tuple(np.array(bg)*.62),uSpec=0.,cast=False)
        cu=s.tee.curve(t+seed);E.draw(s.tee,'teeR',tr(0,.012*math.sin(t*3)*w,0)@ry(.16*math.sin(t*2.1)*w),deform=FLAT,tex='lv',uMode=tuple(c*.7*w for c in cu),uBend=(0,0,0,relax(t)),uBase=cl_,uRough=.88,uSheen=.12,uWeaveS=9.,uWeaveN=.45,uSide=1.,uPrint=(0,PY,PW,PW*9/16),uP0=(1,0,0,0),uP1=(0,0,1.-.62*w,w),uSpec=.002+w)
        return bg
    def worn(s,E,t,feed,bg,who_,seed):
        """t 0..1.5: the picture fills the lens, the lens pulls back, and it is printed on somebody's back"""
        import ppl
        f,cx,cy,H,De,gx,gy=who_;pw=.300;E.defaults();E.env('studio');p=ppl.patch(E,f,cx,cy,pw);zc=p.zc;D0_=pw*H*.998/(2*math.tan(math.radians(FOV/2))*16/9);k=math.log(De/D0_)/1.5;u=t if t<1.5 else 1.5+.5*(1-math.exp(-(t-1.5)*2))*.12;d=D0_*math.exp(k*u);w=ss(.1,1.5,t);v=ss(.25,1.5,t)
        if E.si==0:s.up(E,'lv',feed(t))
        sd=1 if seed%2 else -1;P0=np.array([cx*H,cy*H,zc*H]);g=P0+np.array([gx,gy,0])*v;an=sd*(.16*math.sin((t-.15)*1.5))*w;e=g+np.array([math.sin(an)*d,.02*w,math.cos(an)*d]);E.cam(e,g,fov=FOV,focus=d,ap=.0040*w,near=.03,far=30,roll=-.10*sd*w*math.sin(min(t,1.5)*1.9))
        E.u.update(uKeyPos=(-1.9*sd,1.7,2.6),uKeyCol=(1.95,1.9,1.82),uAmb=.70,uSky=.6,uRim=(0,0,0));E.keyc=(0,0,-.2);E.keyr=1.5;E.keysize=.20;E.skyr=1.6
        E.draw(s.card,'plain',tr(0,0,-.62)@sc(11,6,1),uBase=tuple(np.array(bg)*.66),uSpec=0.,cast=False);r=relax(t);M=sc(H)
        ppl.put(E,f,M,wrap=bg,sw=-.7+1.1*t,wr=.26*w,deform=ppl.FLATP,uBend=(cx,cy,zc,r));E.draw(p,'pvid',M,deform=ppl.FLATV,tex='lv',uP0=(pw,0,0,0),uP1=(mix(1.,.93,w),0,0,1-r),uBend=(cx,cy,zc,r),uSpec=0.,cast=False)
        return bg
    def A(s,E,t):return s.worn(E,t,lambda x:fr('s12x',int(round(min(x,1.4)*60)),1920,1080),TEAL,BACK['a'],1)
    def B(s,E,t):return s.worn(E,t,lambda x:fr('fa',int(round(x*60)),1920,1080),ORANGE,BACK['b'],2)
    def C(s,E,t):  # 0..3.2.. wall of tees curls into a planet
        E.defaults();E.env('studio');q=min(t,3.2);k=math.log(13./D0)/3.2;d=D0*math.exp(k*q)*(1+.10*max(0,t-3.2));cu=eio(pr(1.35,2.75,t),2.);kap=max(1e-4,cu/s.R);sp=.55*max(0,t-1.7)**1.6*.55;w=ss(.1,1.4,t)
        if E.si==0:
            for n in range(16):y,x=divmod(n,4);s.at[y*270:(y+1)*270,x*480:(x+1)*480,:3]=clip(n,t)
            E.tex('atl',s.at,wrap=False)
            if t<2.3 or 'lv' not in E.texs:s.up(E,'lv',fr('fb',int(round(t*60)),1920,1080))
        m=np.zeros((len(s.g),16),'f4');Ry=ry(sp)[:3,:3];C0=np.array([0,0,-1/kap]);cen=None
        for n,(x,y,j,i) in enumerate(s.g):
            ph=y*kap;la=x*kap/max(.2,math.cos(y/s.R*cu));cp,sp_,cl2,sl=math.cos(ph),math.sin(ph),math.cos(la),math.sin(la);nn=np.array([sl*cp,sp_,cl2*cp]);uu=np.array([-sl*sp_,cp,-cl2*sp_]);rr=np.array([cl2,0,-sl]);P=nn/kap+C0
            wob=.10*math.sin(t*3+n*1.7)*w;c,s_=math.cos(wob),math.sin(wob);r2_=rr*c+nn*s_*1.;n2=nn*c-rr*s_
            if cu>0:P=Ry@(P-C0*cu/cu)+C0;r2_,uu,n2=Ry@r2_,Ry@uu,Ry@n2
            if j==0 and x==0:cen=(P,r2_,uu,n2)
            sc_=1.;Bm=np.stack([r2_*sc_,uu*sc_,n2*sc_],1);o=P-Bm@np.array([0,WY,0]);m[n,0:3]=Bm[0];m[n,3]=o[0];m[n,4:7]=Bm[1];m[n,7]=o[1];m[n,8:11]=Bm[2];m[n,11]=o[2];cl_=BT if s.dk[n] else WT;m[n,12:15]=cl_;m[n,15]=s.til[n]
            if j==0 and x==0:M0=np.eye(4);M0[:3]=m[n,:12].reshape(3,4);m[n,:12]=0
        s.buf.write(m.tobytes());ctr=C0 if cu>.5 else np.array([0,0,-1/kap]);v=eio(pr(1.0,3.0,t),2);tg=mix(np.array([0,0,CHZ]),np.array([0,0,-s.R]),v);el=.34*v;az=-.25*v+.05*math.sin(t*2)*w;dd=d+CHZ+s.R*0
        e=np.array([math.sin(az)*math.cos(el)*dd,math.sin(el)*dd*.9,math.cos(az)*math.cos(el)*dd]);E.cam(e,tg,fov=FOV,focus=max(.2,np.linalg.norm(e-tg)-(s.R*.8)*v),ap=.007*w,near=.04,far=90,roll=.20*v*math.sin(t*1.1))
        E.u.update(uKeyPos=(-9,7,10),uKeyCol=(2.0,1.95,1.85),uAmb=mix(.72,.34,cu),uSky=.5,uRim=tuple(np.array([.9,.30,.08])*1.6*cu),uRimDir=(.7,-.2,-.6));E.keyc=(0,0,-s.R*cu);E.keyr=max(1.8,min(5.4,d*.9+1));E.keysize=1.2;E.skyr=E.keyr
        E.under=sky(E,'space','vec3 sky(vec3 d,vec2 v){vec2 p=v-.5;float r=length(p*vec2(1.78,1.));vec3 a=mix(vec3(.02,.018,.017),mix(vec3(.10,.006,.022),vec3(.004,.002,.004),smoothstep(.1,1.05,r)),uA.x);return a+vec3(.5,.10,.015)*uA.x*exp(-r*5.)*.35;}',t,A=(cu,0,0,0))
        if cu>.02:   # the ground of the planet: hides the far side
            rr_=1/kap-.24;E.draw(s.core,'plain',tr(0,0,-1/kap)@sc(rr_),uBase=(.060*cu,.0045*cu,.016*cu),uEmit=tuple(np.array([.02,.018,.017])*(1-cu)),uRough=.9,uSpec=.2,uRim=tuple(np.array([.5,.10,.03])*cu),cast=False)
        E.draw(s.lod,'teeA',inst=s.buf,ninst=len(s.g),tex='atl',uRough=.88,uSheen=.12,uWeaveS=9.,uWeaveN=.3,uPrint=(0,PY,PW,PW*9/16),uP1=(0,0,0,w))
        # the middle tee is the full one: it opens flat to the lens like the others
        E.draw(s.tee,'teeR',M0,deform=FLAT,tex='lv',uBend=(0,0,0,relax(t)),uBase=WT,uRough=.88,uSheen=.12,uWeaveS=9.,uWeaveN=.45,uSide=1.,uPrint=(0,PY,PW,PW*9/16),uP0=(1,0,0,0),uP1=(0,0,1.-.62*w,w),uSpec=.002+w)
        if cu>.02:
            E.draw(s.ring2,'thread',tr(0,0,-s.R)@rz(.42)@rx(.16)@ry(t*1.5)@sc(1+3.*(1-eo(cu,2))),uBase=tuple(np.array(ORANGE)*.42),uRough=.8,uSheen=.2,uP0=(3,9.,200,0),cast=False)
            E.draw(s.ring,'thread',tr(0,0,-s.R)@rz(.42)@rx(.16)@ry(t*1.5)@sc(1+3.*(1-eo(cu,2))),uBase=ORANGE,uRough=.7,uSheen=.4,uP0=(3,9.,200,0),cast=cu>.8)
            f=nz(tg-e);r=nz(np.cross(f,(0,1,0)));u=np.cross(r,f);B=np.eye(4);B[:3,0]=r;B[:3,1]=u;B[:3,2]=-f
            for p,z,b in s.stars:
                if np.dot(p-e,f)>1:E.draw(s.card,'bok',tr(*p)@B@sc(2.4*z),blend=True,add=True,cast=False,uSpec=0.,uEmit=(1.6*b*cu,1.2*b*cu,.9*b*cu))
        return (.02,.018,.017)
    def D(s,E,t):  # 0..1.8 back out through the eye of the needle
        if s.nd is None:s.nd=s01.Shot(E)
        E.env('dark');E.weave('canvas')
        if E.si==0:s.up(E,'S2in',wide(fr('fc',int(round(t*60)),1920,1080)));E.ov=2.
        u=cl(t/1.8);s.nd.lt=3.;s.nd.apk=.62;r=s.nd(E,max(.02,4.-3.98*u**1.3));return r
    def __call__(s,E,t):
        if t<6.2 and s.nd is not None:pass
        if t<1.5:E.weave('knit');return s.A(E,t)
        if t<3.:E.weave('knit');return s.B(E,t-1.5)
        if t<6.2:E.weave('knit');return s.C(E,t-3.)
        return s.D(E,t-6.2)
_wd=[]
def wide(a):
    """the planet picture on a sky twice as wide: the radial glow carries on past the edge of the picture"""
    h,w=a.shape[:2]
    if not _wd:
        Y,X=np.mgrid[0:2*h,0:2*w].astype('f4');r=np.hypot((X+.5-w)/w*1.78,(Y+.5-h)/h)
        x=np.minimum(np.arange(w)+.5,w-np.arange(w)-.5)/w*1.78;y=np.minimum(np.arange(h)+.5,h-np.arange(h)-.5)/h;m=np.minimum(x[None],y[:,None]);m=np.clip(m/.11,0,1);m=(m*m*(3-2*m)).astype('f4')[...,None]
        b=np.minimum((r[h//2:h//2+h,w//2:w//2+w]*100).astype('i4'),140);_wd.extend([r,m,b])
    r,m,b=_wd;c=[]
    e=np.ones((h,w),bool);e[int(h*.12):int(h*.88),int(w*.12):int(w*.88)]=False
    for k in range(46,103):q=a[e&(b==k)];c.append(np.median(q,0) if len(q)>40 else (c[-1] if c else np.array([30.,8,16])))
    c=cv2.GaussianBlur(np.array(c,'f4'),(1,9),0);o=np.stack([np.interp(r,np.arange(46,103)/100.+.005,c[:,i]) for i in range(3)],-1).astype('f4')
    s=o[h//2:h//2+h,w//2:w//2+w];s[:]=s*(1-m)+a.astype('f4')*m
    return np.clip(o+np.random.default_rng(1).random(o.shape[:2])[...,None],0,255).astype('u1')
_z='if(uP1.z>0.){m.emit=mix(m.emit,t.rgb*mix(1.,mix(.8,1.06,w.z),uP1.w),a*uP1.z);m.base*=1.-a*uP1.z;m.sheen*=1.-a*uP1.z;}'
assert _z in MATS['tee'],'s10: tee print code changed'
# as 'tee', but the print goes from a lit screen to ink on cloth as the camera leaves it
MATS['teeR']=MATS['tee'].replace(_z,'if(uP1.z>0.){m.emit=t.rgb*mix(1.,mix(.86,1.04,w.z),uP1.w)*a*uP1.z;m.base=mix(m.base,m.base*.60*(1.-uP1.z),a);m.sheen*=1.-a;}')
MATS['teeA']='''void mat_(inout Mat m){vec4 w=texture(uWeave,U*uWeaveS*2.9);m.ao=X.r*mix(1.,w.z,.2);m.base=IC.rgb*mix(.9,1.05,w.z);vec2 q=(U-uPrint.xy)/uPrint.zw+.5;q.y=1.-q.y;float ds=length(uCam-P);
 float f1=fwidth(X.b)+1e-5,f2=fwidth(X.g)+1e-5;m.base*=1.-.34*smoothstep(.03+f1,.0,abs(X.b-.175))*min(1.,.06/f1)-.22*smoothstep(.03+f2,.0,abs(X.g-.27))*min(1.,.06/f2);
 if(K<.5&&gl_FrontFacing&&all(greaterThan(q,vec2(0)))&&all(lessThan(q,vec2(1)))){float n=floor(IC.a+.5);vec3 c=textureLod(uTex,(clamp(q,.006,.994)+vec2(mod(n,4.),floor(n/4.)))/4.,clamp(log2(ds*.5),0.,4.)).rgb;m.emit=c*.42;m.base=c*.40;m.sheen=0.;}
 if(!gl_FrontFacing){m.base*=.5;m.ao*=.5;}}'''
def post(a,t,x=None):
    if t>=6.2:return s01.post(a,0)
    a=srgb(tone(bloom(a,.06 if t<3. else .12,.9),.80))
    for t0,n in((0.,'s12x'),(1.5,'fa'),(3.,'fb')):
        if t0<=t<t0+.07 and os.path.isdir(FD+n):h,w=a.shape[:2];k=1-ss(.0,.07,t-t0);d=math.exp(math.log(BACK['a' if t0<1 else 'b'][4]/(.300*BACK['a'][3]*.998/(2*math.tan(math.radians(FOV/2))*16/9)))/1.5*(t-t0)) if t0<3 else math.exp(math.log(13./D0)/3.2*(t-t0));f=fr(n,int((t-t0)*60+.01),1920,1080).astype('f4')/255.;M=np.array([[w/1920/d,0,w/2*(1-1/d)],[0,h/1080/d,h/2*(1-1/d)]]);g=cv2.warpAffine(f,M,(w,h),flags=cv2.INTER_AREA,borderMode=cv2.BORDER_REPLICATE);a=a*(1-k)+g*k
    return a
