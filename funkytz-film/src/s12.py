from type3d import *
from custom_art import *
from stitch import *;import needle
from tee import TWIST
from letters import sticker_word,chenille
from s08 import Shot as S8,BEAT
from s09 import WH,BK
CX=(0.,0.,-2.0);PXR=1536;RG=(0,-.29,.62,.66)
STM=[('smile',.30,.40,.30,-14),('bolt',.68,.33,.31,12),('heart',.50,.62,.36,-6),('flame',.24,.70,.27,-18),('eye',.74,.60,.30,10),('punjab',.50,.24,.27,4),('check',.75,.82,.25,-8),('logo',.40,.45,.40,-10)]
BG1=[(0.,ORANGE,'YOUR',BLACK),(1.,TEAL,'STICKERS',ORANGE),(2.,MAROON,'STICK',GOLD),(2.5,PINK,'IT',MAROON),(3.,ORANGE,'EVERY',TEAL),(3.25,TEAL,'WHERE',RED)]
BG2=[(6.,TEAL,'HOODIES',CREAM),(6.5,PINK,'TEES',CREAM),(7.,GOLD,'SHIRTS',CREAM),(7.5,ORANGE,'ANYTHING',CREAM)]
FELT={'HOODIES':MAROON,'TEES':tuple(np.array(TEAL)*.55),'SHIRTS':MAROON,'ANYTHING':BLACK}
BIKE=Mesh
ROSE=dict(hood=(0,1.38,262/574.,.590),tee=(0,1.38,303/655.,.580),shirt=(0,1.5,.6015,.515),jacket=(0,1.5,.6165,.520))  # height, where the rose sits
def bake(E0=None):
    f=T+'/rose.png'
    if os.path.exists(f):return
    E=Eng(1100,1500);R=Rose(E)
    def mk(bg):
        def sc_(E,t):
            E.defaults();E.env('studio');E.cam((0,-.55,20),(0,-.55,0),fov=2*math.degrees(math.atan(1.95/20)),near=1,far=60);E.u.update(uKeyPos=(-6,8,9),uKeyCol=(2.4,2.3,2.2),uAmb=.55);E.keyr=3;E.keyc=(0,-.5,0);R.draw(E,1e9,1.);return bg
        return sc_
    a=[E.frame(mk((b,b,b)),0,24) for b in(0.,1.)];al=np.clip(1-(a[1]-a[0]).mean(2),0,1);c=srgb(a[0]/np.maximum(al,.02)[...,None]);cv2.imwrite(f,(np.dstack([c[...,::-1],al])*255).clip(0,255).astype('u1'));print('rose baked')
class Rose:
    """the artwork as satin stitches, 3.9 units tall, centred near the origin"""
    def __init__(s,E,pitch=.0185):
        st=[];co=[];un=[];uc=[];uo=[];k=1/190.
        for p,c in rose():
            b=p.computeTightBounds();W=b.width()*k
            q,_=satin(p,W,pitch,R=max(200,int(W*330)),over=.008,smooth=7.);cx,cy=(b.left()+b.right())/2*k,-(b.top()+b.bottom())/2*k+.35;q=q+np.array([cx,cy,cx,cy]);n0=sum(map(len,st));st.append(q);co.append(np.tile(np.array(c),(len(q),1)))
            t=tatami(p,W,.021,.4,R=max(200,int(W*330)))+np.array([cx,cy,cx,cy]);un.append(t);uc.append(np.tile(np.array(c)*.7,(len(t),1)));uo.append(np.full(len(t),n0))
        s.st=np.vstack(st);s.co=np.vstack(co)*.92;s.un=np.vstack(un);s.uc=np.vstack(uc);s.uo=np.concatenate(uo);s.z=np.interp(np.arange(len(s.st)),[0,len(s.st)],[.010,.075]);s.uz=np.interp(s.uo,[0,len(s.st)],[.0,.062]);s.a=Thread(E,len(s.st)+4);s.b=Thread(E,len(s.un)+4,3,3);from scipy.ndimage import gaussian_filter1d as gf;c=(s.st[:,:2]+s.st[:,2:])/2;s.c0=gf(c,4,axis=0,mode='nearest');s.c1=gf(c,70,axis=0,mode='nearest')
    def put(s,h):
        i=np.arange(len(s.st));s.a.set(s.st,s.co,.0235,np.clip(h-i,0,1),s.z);s.b.set(s.un,s.uc,.023,(s.uo<h)*1.,s.uz)
    def draw(s,E,h,amt=1.):
        if E.si==0:s.put(h)
        for t in(s.b,s.a):
            if t.n:E.draw(t.mesh,'silk',inst=t.buf,ninst=t.n,uSpec=.3,uP0=(amt,0,0,0))
def collar(E):
    from drape import neck;a=np.radians(np.linspace(5,355,90));q_=neck('tee')(a)*np.array([1.055,.965,1.03]);rr=np.hypot(q_[:,0],q_[:,2])*1.0+.004;yy=q_[:,1]+.006;fr=np.exp(-(np.minimum(a,2*math.pi-a)/.42)**2);rows=[(-.004,-.006),(.000,.020),(.006,.033),(.016,.030),(.034,.004)];P=[]
    for i,(dr,dy) in enumerate(rows+[(.046,-.022)]):
        R=rr+dr+(.012*fr if i==5 else 0);Y=yy+dy-(.050*fr if i==5 else .018*fr if i==4 else 0);P.append(np.stack([np.sin(a)*R*1.03,Y,np.cos(a)*R*1.03],1))
    P=np.array(P);du=np.gradient(P,axis=1);dv=np.gradient(P,axis=0);n=np.cross(du,dv);n/=np.linalg.norm(n,axis=2,keepdims=True)+1e-9
    if (n[4,45]@np.array([0,0,-1]))<0:n=-n
    h,w=P.shape[:2];i=np.arange(h*w).reshape(h,w);q=np.stack([i[:-1,:-1],i[:-1,1:],i[1:,1:],i[:-1,:-1],i[1:,1:],i[1:,:-1]],-1).reshape(-1,3);pp=P.reshape(-1,3);c=np.cross(pp[q[0,1]]-pp[q[0,0]],pp[q[0,2]]-pp[q[0,0]]);nn=n.reshape(-1,3)
    q=np.vstack([q,q[:,::-1]]) if False else (q if c@nn[q[0,0]]>0 else q[:,::-1]);return Mesh(E,pp,nn,q.reshape(-1),pp[:,:2].copy(),k=np.ones(len(pp)))
class Shot:
    DUR=8.;N=24;ENV='studio';SHUT=.55;SHJ=0.;CLEAN=1.
    def __init__(s,E):
        bake() if not os.path.exists(T+'/rose.png') else 0
        E.env('studio');E.env('dark');E.weave('canvas');E.weave('knit');s.hd=garment(E,'hoodie-m');s.tee=garment(E,'tee-m');s.pt=garment(E,'pants-m');s.col=collar(E);s.card=quad(E);s.bg=S8.__new__(S8)
        # sweep backdrop from the build shot
        import s08;x=s08.Shot.__init__.__code__;prof=[]
        for v in np.linspace(0,1,60):
            if v<.4:prof.append((-1.02,2.2-v/.4*4.4))
            elif v<.7:a=(v-.4)/.3*math.pi/2;prof.append((-1.02+.9*(1-math.cos(a)),-2.2-.9*math.sin(a)))
            else:prof.append((-.12+(v-.7)/.3*4.,-3.1))
        prof=np.array(prof);xs=np.linspace(-16,16,3);P=np.array([[xx,y,zz] for y,zz in prof for xx in xs]);g=np.gradient(prof,axis=0);n=np.stack([0*g[:,0],-g[:,1],g[:,0]],1);n/=np.linalg.norm(n,axis=1,keepdims=True);n=np.repeat(n,3,0);i=np.arange(180).reshape(60,3);ix=np.stack([i[:-1,:-1],i[:-1,1:],i[1:,1:],i[:-1,:-1],i[1:,1:],i[1:,:-1]],-1).reshape(-1);s.sweep=Mesh(E,P,n,ix,P[:,:2]*1.)
        s.L={w:sticker_word(E,w,c) for _,_,w,c in BG1};s.CH={w:chenille(E,w,c,FELT[w]) for _,_,w,c in BG2};s.im={};X,Y,q=grid(26,26,1,1);s.cq=Mesh(E,np.stack([X,Y,0*X],-1).reshape(-1,3),np.tile([0,0,1.],(X.size,1)),q,np.stack([X+.5,.5-Y],-1).reshape(-1,2))
        for k in STK:a=sticker(k);E.tex('st_'+k,a,wrap=False);s.im[k]=skia.Image.fromarray(a.copy(),colorType=skia.kRGBA_8888_ColorType,copy=True) if False else skia.Image.fromarray(np.ascontiguousarray(np.dstack([(a[...,:3]*(a[...,3:]/255.)).astype('u1'),a[...,3]])),skia.kRGBA_8888_ColorType)
        s.sf=sk.Surf(PXR,PXR);s.wl=sk.Surf(2592,1458);rg=np.random.default_rng(12);s.bomb=[(STK[rg.integers(8)],rg.uniform(-.02,1.02),rg.uniform(-.02,1.02),rg.uniform(.19,.30),rg.uniform(-40,40),2.0+.125*(i//6)) for i in range(72)]
        gp=[(i,j) for i in range(20) for j in range(12)];rg.shuffle(gp);s.wall=[(STK[rg.integers(8)],(i+.5+rg.uniform(-.25,.25)+.5*(j%2))/20,(j+.5+rg.uniform(-.25,.25))/12,rg.uniform(.16,.22),rg.uniform(-35,35),2.0+.125*(n*12//len(gp))) for n,(i,j) in enumerate(gp)];s.wall=[(a,x,min(y,.742-w*.40),w,r,h) for a,x,y,w,r,h in s.wall if y<.80]
        s.R=Rose(E);s.cap,_=satin(shape_path('dela','YOUR EMBROIDERY',400),4.3,.0125,over=.004);s.cap[:,[1,3]]-=2.62;s.ct=Thread(E,len(s.cap)+4,4,4);s.nd=needle.build(E);s.th=Tube(E,160,10);s.fl=Mesh(E,np.array([[-20,-13,0],[20,-13,0],[20,13,0],[-20,13,0.]])*4,np.tile([0,0,1.],(4,1)),[0,1,2,0,2,3],np.array([[-20,-13],[20,-13],[20,13],[-20,13.]])*4)
        r=cv2.cvtColor(cv2.imread(T+'/rose2.png',-1),cv2.COLOR_BGRA2RGBA);E.tex('rose',r,wrap=False);s.ra=r.shape[0]/r.shape[1]
        # shirt front: placket, buttons, pocket rose
        z=sk.Surf(1200,1280);c=z.c;c.clear(0);ln=sk.P((.10,.003,.012),1,stroke=5);X0=600;[c.drawLine(x,60,x,1280,ln) for x in(X0-46,X0+46)];d=sk.P((.95,.7,.25),1,stroke=4);d.setPathEffect(skia.DashPathEffect.Make([14,10],0));[c.drawLine(x,60,x,1280,d) for x in(X0-36,X0+36)]
        for y in range(150,1280,190):c.drawCircle(X0,y,19,sk.P((.93,.86,.70)));c.drawCircle(X0,y,19,sk.P((.35,.2,.05),1,stroke=4));[c.drawCircle(X0+a,y+b,3.4,sk.P((.1,.03,.02))) for a in(-5,5) for b in(-5,5)]
        im=skia.Image.fromarray(np.ascontiguousarray(np.dstack([(r[...,:3]*(r[...,3:]/255.)).astype('u1'),r[...,3]])),skia.kRGBA_8888_ColorType);c.drawImageRect(im,skia.Rect.MakeXYWH(720,230,300,300*s.ra),skia.SamplingOptions(skia.CubicResampler.Mitchell()));E.tex('shirtp',sk.straight(z.np()),wrap=False)
    def blit(s,c,k,x,y,w,rot):
        c.save();c.translate(x,y);c.rotate(rot);h=w/2;sp=skia.Paint(AntiAlias=True);sp.setImageFilter(skia.ImageFilters.DropShadow(w*.012,w*.02,w*.018,w*.018,skia.Color4f(0,0,0,.45).toColor()));c.drawImageRect(s.im[k],skia.Rect.MakeXYWH(-h,-h,w,w),skia.SamplingOptions(skia.FilterMode.kLinear,skia.MipmapMode.kLinear),sp);c.restore()
    def stick(s,E,t):
        E.defaults();E.weave('knit');k=sum(t>=b[0]-1e-4 for b in BG1)-1;tb,bg,wd,fc=BG1[k];q=t-tb;hits=[.25*i for i in range(8)];hk=sum(math.exp(-(t-h)*13) for h in hits if t>=h);bk=math.exp(-((t-2.)%.125)*26) if 2.<=t<3.5 else 0;kick=math.exp(-q*10);fin=ei(pr(3.72,4.,t),3)
        a=.34*math.sin(t*1.25-.8);R=1.70-.05*kick-.08*pr(0,2,t)-1.12*fin;e=np.array([math.sin(a)*R,-.20+.10*math.sin(t*1.7),math.cos(a)*R]);g=np.array([0,-.175-.10*fin,0]);E.cam(e,g,fov=39,focus=R-.16,ap=.010,near=.05,far=40,roll=.06*math.sin(t*2.1)+.03*kick*(1 if k%2 else -1)+.6*fin)
        E.u.update(uKeyPos=(-2.6,2.3,2.3),uKeyCol=(2.05,2.,1.9),uAmb=.62,uSky=.72,uRim=(.30,.30,.32),uRimDir=(.5,.4,-.75));E.keyc=(0,-.45,-.4);E.keyr=1.75;E.keysize=.7;E.skyr=1.9
        if E.si==0:
            c=s.sf.c;c.clear(0);T0=E.ft
            for i,(n,x,y,w,r) in enumerate(STM):
                if T0>=hits[i]:p=1+.16*math.exp(-(T0-hits[i])*16)*math.cos((T0-hits[i])*50);s.blit(c,n,x*PXR,y*PXR,w*PXR*p,r)
            for n,x,y,w,r,h in s.bomb:
                if T0>=h:s.blit(c,n,x*PXR,y*PXR,w*PXR*(1+.35*math.exp(-(T0-h)*22)),r)
            E.tex('stk',sk.straight(s.sf.np()),wrap=False)
            if T0>=2.:
                c=s.wl.c;c.clear(0)
                for n,x,y,w,r,h in s.wall:
                    if T0>=h:s.blit(c,n,x*2592,y*1458,w*1080*(1+.4*math.exp(-(T0-h)*22)),r)
                E.tex('wal',sk.straight(s.wl.np()),wrap=False)
        E.draw(s.sweep,'plain',uBase=tuple(np.array(bg)*.66),uRough=.95,uSpec=0.,cast=False)
        if t>=2.:E.draw(s.card,'ink3',tr(0,-.02,-1.9)@sc(7.155*(1+.015*bk),4.025*(1+.015*bk),1),blend=True,cast=False,tex='wal',uSpec=0.)
        jolt=.10*hk*math.sin(t*60)*.4;yaw=a*.4+.14*math.sin(t*2.)+(2*math.pi*eio(pr(1.74,2.02,t),2.2) if t<2.1 else 0)+(2*math.pi*eio(pr(2.75,3.05,t),2.2) if t>2.5 else 0);M=tr(0,.015*math.sin(t*3)+.01,0)@rx(-.06*hk)@ry(yaw)@sc(.99+.012*bk);cu=s.hd.curve(t*1.2)
        E.draw(s.hd,'tee',M,deform=TWIST,tex='stk',uMode=tuple(c*.8 for c in cu),uBend=(jolt,0,0,0),uBase=BK if True else 0,uRough=.88,uSheen=.12,uWeaveS=9.,uWeaveN=.45,uSide=1.,uPrint=RG,uP0=(1,.9,0,0))
        # stickers in flight: they peel off the lens and slap down
        for i,(n,x,y,w,r) in enumerate(STM):
            h=hits[i];d=.20
            if h-d<t<h:
                u=pr(h-d,h,t);z=np.array([(x-.5)*RG[2]+RG[0],(.5-y)*RG[3]+RG[1]+.05,.155]);sd=1 if x>.5 else -1;st=np.array([z[0]+sd*.42,z[1]+.24,1.02]);p=mix(st,z,u**1.7);S0=w*RG[2]*mix(1.3,1.,u);E.draw(s.cq,'stkm',tr(*p)@rz(-math.radians(r)+(1-u)*1.4*sd)@rx(.9*(1-u))@sc(S0),deform=CURL,tex='st_'+n,blend=True,cast=False,uBend=(mix(3.4,0.,u**2.2),sd,0,0),uSpec=1.,uRough=.35)
        L,lw=s.L[wd];wi=min(1.27,.30*len(wd)+.10);hs=min(.205,wi/lw);
        for i,(n,cx,wa,ha,cy) in enumerate(L):
            q0=q-.03*i+.03
            if q0<=0:continue
            u=pr(0,.13,q0);v=u**1.5;st=.10*math.exp(-max(0,q0-.13)*16)*math.cos(max(0,q0-.13)*48) if u>=1 else 0;j=(hash1(i*3.7+len(wd)*1.3)-.5)
            pz=mix(np.array([cx*hs+j*.40,.26+.2*j,.27]),np.array([cx*hs,cy*hs*1.15+j*.022,.004*i]),v);S0=hs*mix(1.55,1.,v)*(1+st)
            E.draw(s.cq,'stkm',ry(a*.75)@tr(0,-.452+(.030 if wd in('YOUR','WHERE') else 0.),.46)@tr(*pz)@rz(j*.22+(1-v)*1.1*(1 if i%2 else -1))@rx(.7*(1-v))@sc(S0*wa,S0*ha*1.18,S0),deform=CURL,tex=n,blend=True,cast=True,uBend=(mix(1.7,.10+.05*j,u**2),1 if j>0 else -1,0,0),uSpec=1.2,uRough=.28)
        return tuple(np.array(bg)*.9)
    def emb(s,E,t):  # 0..2
        E.defaults();E.weave('canvas');n=len(s.R.st);hd=lambda x:float(np.interp(x,[0,.35,1.0,1.5],[n*.10,n*.22,n*.62,n]));h=hd(t);f=hd(E.ft-4.)
        if E.si==0:s.ct.set(s.cap,np.tile(np.array((.012,.010,.010)),(len(s.cap),1)),.0165,np.clip((pr(.95,1.62,E.ft-4.)*len(s.cap)*1.02-np.arange(len(s.cap)))/3.,0,1),np.full(len(s.cap),.006))
        at=lambda C:np.array([np.interp(h,np.arange(len(C)),C[:,0]),np.interp(h,np.arange(len(C)),C[:,1]),0.]);foc=mix(at(s.R.c0),at(s.R.c1),.75);v=eio(pr(.55,1.35,t),2.2);kk=math.exp(-(t-1.5)*9) if t>1.5 else 0;H=mix(7.7,7.0,pr(1.3,2.,t))-.15*kk;c=mix(foc+np.array([-.75+.5*t,-1.25,.85]),np.array([.5-.8*pr(.9,2.,t),-.95-H*.30,H*.92]),v);g=mix(foc+np.array([.05,.06,.05]),np.array([0,-.78,0]),v);d=np.linalg.norm(c-g);fin=ei(pr(1.80,2.,t),3);c=c+np.array([0,0,-3.2])*fin
        E.cam(c,g,up=(0,1,0),fov=mix(36,40,v),focus=mix(np.linalg.norm(c-foc),d,v),ap=.022*(1-.6*v),near=.05,far=60,roll=mix(-.18,.05,v)+.05*math.sin(t*2))
        L=t*2.2;E.u.update(uFog=mix(.55,.04,v),uFog0=mix(2.6,8.,v),uFogCol=tuple(np.array(CREAM)*.6),uKeyPos=(foc[0]*(1-v)-4.5*math.cos(L*.6),3.5+1.5*math.sin(L),4.0),uKeyCol=(2.3,2.2,2.05),uAmb=.42,uSky=.6);E.keyc=tuple(foc*(1-v)+np.array([0,-.4,0])*v);E.keyr=mix(1.6,4.2,v);E.keysize=.5;E.skyr=E.keyr
        E.draw(s.fl,'cloth2',uBase=(.60,.55,.45),uRough=.95,uSheen=.10,uSpec=0.,uWeaveS=.62,uWeaveN=1.1);s.R.draw(E,f,.8)
        if s.ct.n and t>.94:E.draw(s.ct.mesh,'silk',inst=s.ct.buf,ninst=s.ct.n,uSpec=.3,uP0=(1.,0,0,0))
        if t<1.7:
            ph=t*15;pc=at(s.R.c0);tip=np.array([pc[0]+.10*math.cos(ph*math.pi),pc[1]+.05*math.cos(ph*math.pi),.06+.34*abs(math.sin(math.pi*ph))**.8+5*ei(pr(1.48,1.7,t),2)]);ey=tip+np.array([.12,.55,2.2])*1.05;E.draw(s.nd,'steel',needle.place(tip,ey)@sc(1,2.1,2.1),uBase=(.85,.85,.87),uRough=.18,uMetal=1.,ENV='dark',uAmb=1.6)
            eh=tip+(ey-tip)*.92;last=np.array([pc[0],pc[1],.07]);q=np.linspace(0,1,160)[:,None];pts=last*(1-q)**3+3*(last+np.array([-.05,-.05,.35]))*q*(1-q)**2+3*(eh+np.array([-.45,-.3,.55]))*q*q*(1-q)+eh*q**3;s.th.set(pts,.0115);E.draw(s.th,'thread',uBase=tuple(s.R.co[min(n-1,int(h))]),uRough=.7,uSheen=.3,uP0=(3,30.,900,0))
        return tuple(np.array(CREAM)*.6)
    def many(s,E,t):  # 6..8  the rose stays where it is, everything round it changes; then one panel each
        import ppl
        E.defaults();E.weave('knit');k=max(0,sum(t>=b[0]-1e-4 for b in BG2)-1);tb,bg,wd,fc=BG2[k];q=t-tb;kick=math.exp(-q*10);fl=math.exp(-q*15);wide=k==3;RY=-.36
        E.u.update(uKeyPos=(-2.6,2.3,2.3),uKeyCol=(2.05,2.,1.9),uAmb=.62,uSky=.72,uRim=(0,0,0));E.keyc=(0,-.4,-.2);E.keyr=1.7;E.keysize=.3;E.skyr=E.keyr
        def who(n,x,y,M=np.eye(4),clip=(-99.,99.),sc_=1.,**u):  # person n with the rose at (x,y)
            f,h,cx,cy=ROSE[n];m=ppl.person(E,'rose-'+n);h=h*sc_;ppl.put(E,'rose-'+n,tr(x,y,0)@M@tr(-(cx-.5)*m.w*h,-(.5-cy)*h,0)@sc(h),clip=clip,**u)
        if not wide:
            R=1.90-.05*kick-.10*q;sd=1 if k%2 else -1;a=sd*(.05-.20*q);e=np.array([math.sin(a)*R,-.24,math.cos(a)*R]);E.cam(e,(0,-.24,0),fov=39,focus=R-.05,ap=.010,near=.05,far=40,roll=.025*kick*sd)
            E.draw(s.card,'plain',tr(0,0,-.75)@sc(12,7,1),uBase=tuple(np.array(bg)*(.66+.3*fl)),uRough=1.,uSpec=0.,cast=False)
            v=eo(q/.17,3);who(('hood','tee','shirt')[k],0,RY,ry(-sd*(1-v)*1.15)@sc(1+.05*math.sin(min(1,q/.2)*math.pi)),wrap=bg,sw=-.7+2.4*q,fl=.50*fl,wr=.28)
            n,asp=s.CH[wd];u=eo((q+.03)/.11,3);sq=.16*math.exp(-q*13)*math.cos(q*42);W0=min(1.02,asp*.185);fe=np.array(FELT[wd]);Mt=ry(a*.6)@tr(0,-.600-(1-u)*.8,.30)@rz(.03*sd+(1-u)*.4)@rx(-.08-.5*(1-u))
        else:
            R=2.02-.10*eo(q/.5,2)-.03*max(0,q-.5);Vh=2*R*math.tan(math.radians(19.5));W_=Vh*16/9*1.02;p=W_/4;a=.0;yc=-.24;e=np.array([.015*math.sin(q*2.),yc,R]);E.cam(e,(e[0],yc,0),fov=39,focus=R-.05,ap=.004,near=.05,far=40)
            E.draw(s.card,'plain',tr(0,yc,-.30)@sc(12,7,1),uBase=tuple(np.array(GOLD)*.66*(1-ss(.12,.36,q))+.010),uRough=1.,uSpec=0.,cast=False);Hp=Vh*1.16
            for i,(n,c) in enumerate((('hood',TEAL),('tee',PINK),('shirt',GOLD),('jacket',ORANGE))):
                v=pr(i*.040-.035,.20+i*.040,q);b=1-(1-v)**3*math.cos(v*3.5) if v<1 else 1.;dy=(1-b)*Hp*1.05*(1 if i%2 else -1);x=(i-1.5)*p;f=math.exp(-max(0,q-.12-i*.045)*12);g=.006
                E.draw(s.card,'plain',tr(x,yc+dy,-.012)@sc(p-g,Hp,1),uBase=tuple(np.array(c)*(.66+.3*f)),uRough=1.,uSpec=0.,cast=False)
                who(n,x+(.055 if i>1 else 0.),-.365+dy+.010*math.sin(t*3.2+i*1.5),clip=(x-(p-g)/2,x+(p-g)/2),sc_=1.07+.03*math.sin(t*1.7+i*1.3),wrap=c,sw=-.7+1.2*q+i*.2,fl=.4*f,wr=.26,cast=False)
            n,asp=s.CH[wd];qq=q-.20;u=eo((qq+.03)/.12,3) if qq>-.03 else 0.;sq=.16*math.exp(-max(0,qq)*13)*math.cos(qq*42);W0=1.50;fe=np.array(FELT[wd]);Mt=tr(0,-.655-(1-u)*1.,.22)@rz(.03+(1-u)*.4)@rx(-.08-.5*(1-u))
        for i in range(6):E.draw(s.card,'patchc',Mt@tr(0,0,.0045*i)@sc(W0*(1+sq*.4),W0/asp*1.12*(1-sq),1),tex=n,cut=.5,uBase=tuple(fe*.55),uP0=(1. if i==5 else 0.,0,0,0),uSpec=0.,cast=i in(0,5))
        return tuple(np.array(bg)*.9)
    def __call__(s,E,t):
        s.SHJ=.014 if t<4 or t>=6 else 0.
        if t<4:return s.stick(E,t)
        return s.emb(E,t-4.) if t<6 else s.many(E,t)
MATS['cloth2']=MATS['weave'].replace('*X.r','').replace('mix(1.,w.z,.85)','mix(1.,w.z,.75)')
MATS['ink3']='void mat_(inout Mat m){vec4 t=texture(uTex,U);m.a=t.a*uAlpha;m.base=vec3(0);m.ao=0.;m.sheen=0.;m.emit=t.rgb*.95+.002;}'
MATS['stkm']='void mat_(inout Mat m){vec4 t=texture(uTex,U);m.a=t.a;m.base=gl_FrontFacing?t.rgb*.66:vec3(.40,.39,.37);m.rough=.6;m.sheen=0.;m.ao=1.;}'
MATS['patchc']='''void mat_(inout Mat m){vec4 t=texture(uTex,U);if(t.a<.5)discard;if(uP0.x<.5){m.base=uBase*(.6+.4*vn(U*vec2(600.,120.)));}else{float l=dot(t.rgb,vec3(.3,.6,.1));vec2 d=vec2(dFdx(l),dFdy(l));m.base=t.rgb*.80;m.n=normalize(m.n+vec3(-d*1.6,0.));}m.sheen=.10;m.rough=.9;m.ao=1.;}'''
CURL='void deform(inout vec3 q,inout vec3 m){float k=uBend.x;if(k>.02){float s=(q.x*uBend.y+q.y*.6+.55);s=max(s,0.);float r=1./k;float a=s/r;float d=s-r*sin(a);q.x-=uBend.y*d*.86;q.y-=d*.51;q.z+=r*(1.-cos(a));m=normalize(vec3(-uBend.y*sin(a)*.86,-sin(a)*.51,cos(a)));}}'
def post(a,t):return srgb(tone(bloom(a,.05,.9),.76))
