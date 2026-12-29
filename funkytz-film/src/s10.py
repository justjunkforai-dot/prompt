from type3d import *
from tee import TWIST
from s08 import Sew
from s09 import WH,BK
import s01,functools
FD=S+'/feed/'
@functools.lru_cache(maxsize=60)
def fr(name,i,w,h):
    import glob
    d=FD+name
    if name not in _n:_n[name]=len(glob.glob(d+'/????.*'))
    n=_n[name];i=max(0,min(n-1,i));f=f'{d}/{i:04d}.jpg';f=f if os.path.exists(f) else f[:-3]+'png';a=cv2.imread(f)
    if a is None:a=np.full((h,w,3),90,'u1')
    return cv2.resize(a,(w,h),interpolation=cv2.INTER_AREA)[:,:,::-1] if a.shape[1]!=w else a[:,:,::-1]
_n={}
FOV=36.;PW=.355;WY=-.250;D0=PW*.945/(2*math.tan(math.radians(FOV/2))*16/9);CHZ=.114;PY=-.31;K=math.log(1.30/D0)/1.5
CLIPS=[('s03',.6),('s09',.3),('s05',1.1),('s07',2.6),('s04',2.4),('s08',.2),('s06',.6),('s07',4.2),('s02',.3),('s05',2.2),('s06',2.6),('s09',5.2),('s03',2.1),('s08',2.3),('s04',.1),('s05',3.2)]
class Shot:
    DUR=8.;N=22;ENV='studio';SHUT=.5
    def n(s,t):return 34 if t>=6.2 else 26 if t<3.0 else 20
    def __init__(s,E):
        E.env('studio');E.env('dark');E.weave('knit');s.tee=garment(E,'tee-m');s.lod=Sew(E);s.lod.pose(22);s.card=quad(E);s.nd=None;s.E=E
        rows=[];Rr=2.46;s.R=Rr
        for j in range(-4,5):
            ph=j*20/57.2958;n=max(3,int(round(2*math.pi*Rr*math.cos(ph)/.70)));w=2*math.pi*Rr*math.cos(ph)/n
            for i in range(n):x=(i-n//2)*w+(w*.5 if j%2 else 0);rows.append((x,j*20/57.2958*Rr,j,i))
        s.g=rows;rng=np.random.default_rng(4);s.til=[int((abs(i)*5+(j+4)*7)%16) for _,_,j,i in rows];s.dk=[(i+j)%2==0 for _,_,j,i in rows];s.buf=E.ctx.buffer(reserve=64*len(rows),dynamic=True);s.at=np.zeros((1080,1920,4),'u1');s.at[...,3]=255
        s.ring=Tube(E,2600,6);a=np.linspace(0,1,2600);an=a*2*math.pi*13;r=3.55+.95*a+.05*np.sin(an*3.1);s.ring.set(np.stack([np.cos(an)*r,.05*np.sin(an*2.3+a*40),np.sin(an)*r],-1),.021);rg=np.random.default_rng(7);s.stars=[(nz(rg.normal(size=3))*rg.uniform(18,30),rg.uniform(.02,.05),rg.uniform(.3,1)) for _ in range(150)]
    def up(s,E,name,a):
        b=np.empty(a.shape[:2]+(4,),'u1');b[...,:3]=a;b[...,3]=255;E.tex(name,b,wrap=False)
    def level(s,E,t,feed,bg,cl_,seed):
        """t 0..1.5 zooming out of the print; then holds"""
        E.defaults();E.env('studio');u=t if t<1.5 else 1.5+.5*(1-math.exp(-(t-1.5)*2))*.12;d=D0*math.exp(K*u);z=pr(0,1.5,t)
        if E.si==0:s.up(E,'lv',feed(E.ft))
        w=ss(.1,1.5,t);e=np.array([.10*math.sin(t*1.4+seed)*w,WY+.03*w,CHZ+d]);g=np.array([0,WY-.080*w,CHZ]);E.cam(e,g,fov=FOV,focus=d,ap=.006*w,near=.04,far=30,roll=(.16*w*(1 if seed%2 else -1))*math.sin(min(t,1.5)*1.6))
        E.u.update(uKeyPos=(-2.2,1.7,2.8),uKeyCol=(1.9,1.86,1.78),uAmb=.72,uSky=.6);E.keyc=(0,-.35,-.1);E.keyr=1.1;E.keysize=.6;E.skyr=1.2
        E.draw(s.card,'plain',tr(0,-.33,-.6)@sc(9,5,1),uBase=tuple(np.array(bg)*.62),uSpec=0.,cast=False)
        cu=s.tee.curve(t+seed);E.draw(s.tee,'tee',tr(0,.012*math.sin(t*3)*w,0)@ry(.16*math.sin(t*2.1)*w),deform=TWIST,tex='lv',uMode=tuple(c*.7*w for c in cu),uBase=cl_,uRough=.88,uSheen=.12,uWeaveS=9.,uWeaveN=.45,uSide=1.,uPrint=(0,PY,PW,PW*9/16),uP0=(1,0,0,0),uP1=(0,0,1.,w))
        return bg
    def A(s,E,t):return s.level(E,t,lambda x:fr('s12x',int(round(x*30)),1920,1080) if x<1.4 else fr('s12x',int(round(1.4*30)),1920,1080),TEAL,WH,1)
    def B(s,E,t):return s.level(E,t,lambda x:fr('fa',int(round(x*30)),1920,1080),ORANGE,BK,2)
    def C(s,E,t):  # 0..3.2.. wall of tees curls into a planet
        E.defaults();E.env('studio');q=min(t,3.2);k=math.log(13./D0)/3.2;d=D0*math.exp(k*q)*(1+.10*max(0,t-3.2));cu=eio(pr(1.35,2.75,t),2.);kap=max(1e-4,cu/s.R);sp=.55*max(0,t-1.7)**1.6*.55;w=ss(.1,1.4,t)
        if E.si==0:
            for n,(c,o) in enumerate(CLIPS):y,x=divmod(n,4);s.at[y*270:(y+1)*270,x*480:(x+1)*480,:3]=fr(c,int((E.ft+o)*15),480,270)
            E.tex('atl',s.at,wrap=False)
            if t<2.2:s.up(E,'lv',fr('fb',int(round(E.ft*30)),1920,1080))
        m=np.zeros((len(s.g),16),'f4');Ry=ry(sp)[:3,:3];C0=np.array([0,0,-1/kap]);cen=None
        for n,(x,y,j,i) in enumerate(s.g):
            ph=y*kap;la=x*kap/max(.2,math.cos(y/s.R*cu));cp,sp_,cl2,sl=math.cos(ph),math.sin(ph),math.cos(la),math.sin(la);nn=np.array([sl*cp,sp_,cl2*cp]);uu=np.array([-sl*sp_,cp,-cl2*sp_]);rr=np.array([cl2,0,-sl]);P=nn/kap+C0
            wob=.10*math.sin(t*3+n*1.7)*w;c,s_=math.cos(wob),math.sin(wob);r2_=rr*c+nn*s_*1.;n2=nn*c-rr*s_
            if cu>0:P=Ry@(P-C0*cu/cu)+C0;r2_,uu,n2=Ry@r2_,Ry@uu,Ry@n2
            if j==0 and x==0:cen=(P,r2_,uu,n2)
            sc_=1.02;Bm=np.stack([r2_*sc_,uu*sc_,n2*sc_],1);o=P-Bm@np.array([0,-.245,0]);m[n,0:3]=Bm[0];m[n,3]=o[0];m[n,4:7]=Bm[1];m[n,7]=o[1];m[n,8:11]=Bm[2];m[n,11]=o[2];cl_=BK if s.dk[n] else WH;m[n,12:15]=cl_;m[n,15]=s.til[n]
            if j==0 and x==0:m[n,15]=16 if t<2.2 else 3;m[n,12:15]=WH
        s.buf.write(m.tobytes());ctr=C0 if cu>.5 else np.array([0,0,-1/kap]);v=eio(pr(1.0,3.0,t),2);tg=mix(np.array([0,0,CHZ]),np.array([0,0,-s.R]),v);el=.34*v;az=-.25*v+.05*math.sin(t*2)*w;dd=d+CHZ+s.R*0
        e=np.array([math.sin(az)*math.cos(el)*dd,math.sin(el)*dd*.9,math.cos(az)*math.cos(el)*dd]);E.cam(e,tg,fov=FOV,focus=max(.2,np.linalg.norm(e-tg)-(s.R*.8)*v),ap=.007*w,near=.04,far=90,roll=.20*v*math.sin(t*1.1))
        E.u.update(uKeyPos=(-9,7,10),uKeyCol=(2.0,1.95,1.85),uAmb=mix(.72,.34,cu),uSky=.5,uRim=tuple(np.array([.9,.30,.08])*1.6*cu),uRimDir=(.7,-.2,-.6));E.keyc=(0,0,-s.R*cu);E.keyr=max(1.8,min(5.4,d*.9+1));E.keysize=1.2;E.skyr=E.keyr
        E.under=sky(E,'space','vec3 sky(vec3 d,vec2 v){vec2 p=v-.5;float r=length(p*vec2(1.78,1.));vec3 a=mix(vec3(.02,.018,.017),mix(vec3(.10,.006,.022),vec3(.004,.002,.004),smoothstep(.1,1.05,r)),uA.x);return a+vec3(.5,.10,.015)*uA.x*exp(-r*5.)*.35;}',t,A=(cu,0,0,0))
        E.draw(s.lod.__class__ and s.lod,'teeA',inst=s.buf,ninst=len(s.g),tex='atl',texb='lv',uRough=.88,uSheen=.12,uWeaveS=9.,uWeaveN=.3,uPrint=(0,PY,PW,PW*9/16),uP1=(0,0,0,w))
        if cu>.02:
            E.draw(s.ring,'thread',tr(0,0,-s.R)@rz(.42)@rx(.16)@ry(t*1.5)@sc(1+3.*(1-eo(cu,2))),uBase=ORANGE,uRough=.7,uSheen=.4,uP0=(3,9.,200,0),cast=cu>.8)
            f=nz(tg-e);r=nz(np.cross(f,(0,1,0)));u=np.cross(r,f);B=np.eye(4);B[:3,0]=r;B[:3,1]=u;B[:3,2]=-f
            for p,z,b in s.stars:
                if np.dot(p-e,f)>1:E.draw(s.card,'bok',tr(*p)@B@sc(2.4*z),blend=True,add=True,cast=False,uSpec=0.,uEmit=(1.6*b*cu,1.2*b*cu,.9*b*cu))
        return (.02,.018,.017)
    def D(s,E,t):  # 0..1.8 back out through the eye of the needle
        if s.nd is None:s.nd=s01.Shot(E)
        E.env('dark');E.weave('canvas')
        if E.si==0:s.up(E,'S2in',fr('fc',int(round(E.ft*30)),1920,1080))
        u=cl(t/1.8);s.nd.lt=3.;s.nd.apk=.62;r=s.nd(E,max(.02,4.-3.98*u**1.3));return r
    def __call__(s,E,t):
        if t<6.2 and s.nd is not None:pass
        if t<1.5:E.weave('knit');return s.A(E,t)
        if t<3.:E.weave('knit');return s.B(E,t-1.5)
        if t<6.2:E.weave('knit');return s.C(E,t-3.)
        return s.D(E,t-6.2)
MATS['teeA']='''void mat_(inout Mat m){vec4 w=texture(uWeave,U*uWeaveS);m.ao=X.r*mix(1.,w.z,.25);m.base=IC.rgb*mix(.9,1.05,w.z);vec2 q=(U-uPrint.xy)/uPrint.zw+.5;q.y=1.-q.y;float ds=length(uCam-P);
 if(K<.5&&gl_FrontFacing&&all(greaterThan(q,vec2(0)))&&all(lessThan(q,vec2(1)))){vec3 c;if(IC.a>15.5)c=textureLod(uTexB,q,clamp(log2(ds*2.),0.,5.)).rgb;else{float n=floor(IC.a+.5);c=textureLod(uTex,(clamp(q,.006,.994)+vec2(mod(n,4.),floor(n/4.)))/4.,clamp(log2(ds*.5),0.,4.)).rgb;}m.emit=c*mix(1.,mix(.8,1.06,w.z),uP1.w);m.base*=0.;m.sheen=0.;}
 if(!gl_FrontFacing){m.base*=.5;m.ao*=.5;}}'''
def post(a,t,x=None):
    if t>=6.2:return s01.post(a,0)
    a=srgb(tone(bloom(a,.06 if t<3. else .12,.9),.80))
    for t0,n in((0.,'s12x'),(1.5,'fa'),(3.,'fb')):
        if t0<=t<t0+.12 and os.path.isdir(FD+n):h,w=a.shape[:2];k=1-ss(.0,.12,t-t0);d=math.exp(K*(t-t0)) if t0<3 else math.exp(math.log(13./D0)/3.2*(t-t0));f=fr(n,int(round((t-t0)*30)),1920,1080).astype('f4')/255.;M=np.array([[w/1920/d,0,w/2*(1-1/d)],[0,h/1080/d,h/2*(1-1/d)]]);g=cv2.warpAffine(f,M,(w,h),flags=cv2.INTER_AREA,borderMode=cv2.BORDER_REPLICATE);a=a*(1-k)+g*k
    return a
