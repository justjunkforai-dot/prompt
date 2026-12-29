from type3d import *
from stitch import *;import needle,wa;from neat import neat,ab,bar;from wa import rm,T0,X;from fix112_end import curve
LY=.77   # height of the badge: clear air between it and the address
LINE='funkytz.com';OR=tuple(np.array(ORANGE)*np.array([.62,.60,.60]))
def dot(a):
    """the full stop reads as a full stop: a solid round satin dot instead of a tiny star"""
    c=(a[:,:2]+a[:,2:])/2;m=(c[:,0]>.535)&(c[:,0]<.72)&(c[:,1]<-.45);r=.084;cx,cy=.628,-.594+r;v=np.arange(-r+.008,r-.004,.0125);h=np.sqrt(r*r-v*v);n=np.stack([cx+v,cy-h,cx+v+.004,cy+h],1);return np.concatenate([a[~m],n])
class Shot:
    """Finale: the needle lands, stitches the address, the badge drops, thread is cut"""
    DUR=14.;N=30;ENV='studio';SHUT=.34
    def __init__(s,E):
        E.env('studio');E.env('dark');E.weave('canvas')
        f=T+'/fin4.npz'
        if os.path.exists(f):z=np.load(f);s.st,s.un,s.tg=z['a'],z['b'],z['c']
        else:
            p=sk.text_path('dela',LINE,500,0,0,track=6);s.st,_=neat(p,4.6,.0152,over=.002,R=2600);s.un=tatami(p,4.6,.022,.5);s.tg,_=neat(ab('WEAR YOUR FUNK',300,30),3.56,.0105);np.savez(f,a=s.st,b=s.un,c=s.tg)
        s.wa=wa.WA(E);s.rt=0.;s.st=s.st+np.array([0,-.42,0,-.42]);s.un=s.un+np.array([0,-.42,0,-.42]);s.tg=s.tg+np.array([0,-1.20,0,-1.20]);o=np.argsort((s.tg[:,0]+s.tg[:,2])*.5);s.tg=s.tg[o];c=(s.st[:,:2]+s.st[:,2:])/2
        # the satin walker may hop between letters; order whole letters left to right
        s.st=dot(s.st);c=(s.st[:,:2]+s.st[:,2:])/2;n=len(s.st);from scipy.ndimage import gaussian_filter1d as gf;from scipy.spatial import cKDTree
        # stroke by stroke inside a letter, letter after letter
        fn=sk.font('dela',500);e=np.cumsum([w+6 for w in fn.getWidths(fn.textToGlyphs(LINE))]);b_=sk.text_path('dela',LINE,500,0,0,track=6,align='l').computeTightBounds();e=(e-3-b_.left())/b_.width()*4.6-2.3;k=np.argsort(np.searchsorted(e[:-1],c[:,0]),kind='stable');s.st=s.st[k];c=c[k];s.c0=gf(c,7,axis=0,mode='nearest');s.c1=gf(c,55,axis=0,mode='nearest');_,i=cKDTree(c).query((s.un[:,:2]+s.un[:,2:])/2);s.uo=i
        s.fall,s.wa.link=curve(s.st[-1,2:].copy(),s.wa.out[0].copy())
        s.A=Thread(E,n+4);s.B=Thread(E,len(s.un)+4,3,3);s.C=Thread(E,len(s.tg)+4,4,4);s.nd=needle.build(E);s.th=Tube(E,240,10)
        nx,ny=170,110;X,Y,q=grid(nx,ny,2,2);s.X=np.sign(X)*np.abs(X)**1.5*20;s.Y=np.sign(Y)*np.abs(Y)**1.5*10;s.nx,s.ny=nx,ny;z=np.zeros((nx*ny,3));s.g=Mesh(E,z,z,q,dyn=True);s.uv=np.stack([s.X,s.Y],-1).reshape(-1,2)
        a=cv2.imread(S+'/assets/img/logo.webp',-1);up=cv2.imread(S+'/sr/out/logo.png');h,w=a.shape[:2]
        if up is None:up=cv2.resize(a[...,:3],None,fx=4,fy=4,interpolation=cv2.INTER_CUBIC)
        up=cv2.resize(up,(w*3,h*3),interpolation=cv2.INTER_AREA);al=cv2.GaussianBlur(cv2.resize(a[...,3],(w*3,h*3),interpolation=cv2.INTER_CUBIC),(0,0),1.6);al=np.clip((al.astype('f4')-110)/40,0,1)*255;E.tex('logo',np.dstack([up[:,:,::-1],al.astype('u1')]),wrap=False);s.la=h/w
        # raised badge: stacked cut-outs give it a real edge
        s.card=quad(E);rng=np.random.default_rng(3);s.lint=[(rng.normal(size=3)*np.array([1,.6,.5]),rng.uniform(.004,.012)) for _ in range(90)]
    def n(s,t):
        if 6.6<t<7.0 or 7.78<t<8.62:return 44
        t=rm(t);return 30 if t<6.45 else 64 if t<6.86 else 42 if t<7.34 else 72 if t<7.58 else 16
    def head(s,t):n=len(s.st);return float(np.interp(t,[.05,.5,1.0,1.95],[0,n*.13,n*.36,n+2]))
    def hgt(s,X,Y,t):
        H=s.wa.hgt(X,Y,s.rt) if s.rt>5.2 else np.zeros_like(X)
        for h,x,y,a in((0.,-2.27,-.42,.10),(2.,0,LY,.085),(4.93,1.55,-1.62,.012)):
            d=t-h
            if 0<d<1.4:r=np.hypot(X-x,Y-y);H=H+a*math.exp(-d*3.4)*np.sin(r*6.5-d*34)*np.exp(-((r-d*4.8)/(.45+d*1.5))**2)
        return H
    def ground(s,t):
        H=s.hgt(s.X,s.Y,t)
        # seams pull the cloth in a little
        nx=-np.gradient(H,axis=1)/np.gradient(s.X,axis=1);ny=-np.gradient(H,axis=0)/np.gradient(s.Y,axis=0);l=1/np.sqrt(nx*nx+ny*ny+1);s.g.update(np.stack([s.X,s.Y,H],-1).reshape(-1,3),np.stack([nx*l,ny*l,l],-1).reshape(-1,3),uv=s.uv)
    # ---------- the loop: after the needle has come to rest the lens falls through its eye, back to the first frame of the film
    TS,TE=6.42,7.50;F1=42.;DC=4.
    EYE=np.array([1.43+.798*math.cos(.10),-1.74+.798*math.sin(.10),.07])
    def dive(s,t,c,g,fov,foc,ap):
        Q=s.EYE;c0=c-Q;d0=np.linalg.norm(c0);dir0=c0/d0;u=pr(s.TS,s.TE,t);w=u**2.2;D1=.11;v=D1*math.log(d0/D1)*2.2/(s.TE-s.TS);T2=8.-s.TE;ZF=v*T2/1.6-D1
        ant=.26*math.sin(math.pi*pr(5.75,6.74,t))**2   # a breath back before the fall
        if t<s.TE:
            d=(d0+ant)*math.exp(math.log(D1/d0)*w);a=eio(pr(6.52,7.40,t),1.9);dr=nz(dir0*(1-a)+np.array([0,0,1.])*a+np.array([-.62,-.50,0])*math.sin(math.pi*pr(6.52,7.44,t))**1.5)
        else:d=D1-(D1+ZF)*(1-(1-(t-s.TE)/T2)**1.6);dr=np.array([0,0,1.])
        P=Q+dr*d;k=eio(pr(6.48,7.06,t),2.2);f=nz(nz(g-c)*(1-k)-dr*k);ro=.42*math.sin(math.pi*pr(6.52,7.46,t))**1.3-.10*ss(6.95,7.5,t);fv=mix(fov,s.F1,ss(7.1,7.62,t))+11*math.sin(math.pi*pr(6.6,7.62,t))**2
        near=.05 if d>1.2 else max(.0025,.05*max(d,0)/1.2);fd=mix(foc,max(d,.02),ss(6.45,6.9,t));A=mix(ap,.026*max(d,0.),ss(6.45,7.0,t))*ss(.10,.95,d) if t<s.TE else .0
        s.zf=ZF;s.dr=dr;return P,P+f,float(fv),float(fd),float(A),near,ro,d
    def __call__(s,E,t):
        rt=t;t=rm(rt);s.rt=E.ft;tn=rt if rt<T0+X else max(t,5.7)
        E.defaults();ft=rm(E.ft);h=s.head(t);n=len(s.st)
        if E.si==0:
            s.ground(ft);f=s.head(ft);hz=lambda q:s.hgt((q[:,0]+q[:,2])/2,(q[:,1]+q[:,3])/2,ft)+.012;s.A.set(s.st,np.tile(np.array((.70,.625,.48)),(n,1)),.0200,np.clip(f-np.arange(n),0,1),hz(s.st)+.008);s.B.set(s.un,np.tile(np.array((.62,.55,.42)),(len(s.un),1)),.024,(s.uo<f)*1.,hz(s.un)-.006);m=len(s.tg);s.C.set(s.tg,np.tile(np.array((.70,.625,.48)),(m,1)),.0155,np.clip((pr(2.5,3.35,ft)*m*1.03-np.arange(m))/4.,0,1),hz(s.tg)-.004)
        at=lambda C:np.array([np.interp(h,np.arange(n),C[:,0]),np.interp(h,np.arange(n),C[:,1]),0.]);foc=mix(at(s.c0),at(s.c1),.85);v=eio(pr(1.05,2.0,t),2.3)
        kk=(math.exp(-(t-2.)*8) if t>2. else 0)+(math.exp(-t*7)*1.2 if t<1 else 0);H=5.95+.55*math.exp(-max(0,t-2.)*.9)-.05*max(0,t-2)-.16*kk*(t>1);an=mix(-.30,.0,eo(pr(1.2,4.5,t),2))+.05*math.sin(max(0,t-2)*.5)
        c1=foc+np.array([-.95+.35*t,-1.15,.62+.22*t]);g1=foc+np.array([.12,.10,.10]);c2=np.array([math.sin(an)*H,-.22-H*.20+.0,H*.96]);c=mix(c1,c2,v);g=mix(g1,np.array([0,-.20,0]),v);d=np.linalg.norm(c-g);sh_=.02*kk;c=c+np.array([math.sin(t*88),math.cos(t*79),0])*sh_;c,g=s.wa.cam(c,g,rt);d=np.linalg.norm(c-g);wb=eio(pr(5.5,6.0,rt),2);wl=eio(pr(7.8,8.8,rt),2);KC=np.array([0,mix(mix(-.2,-2.8,wb),-1.3,wl),0]);KR=mix(mix(4.3,3.7,wb),5.5,wl)
        fall=t>5.75;dd=9.
        if fall:
            P,g,fv,fd,A,ne,ro,dd=s.dive(t,c,g,37.,d-.05,.024*.45);E.cam(P,g,fov=fv,focus=fd,ap=A,near=ne,far=60,roll=ro+.02*math.sin(t*.8)*(1-ss(6.4,7.3,t)));c=P
        else:E.cam(c,g,fov=mix(38,37,v),focus=mix(np.linalg.norm(c-foc),d-.05,v),ap=.024*(1-.55*v),near=.05,far=60,roll=mix(-.20,0,v)+.02*math.sin(t*.8))
        L=mix(-.6,1.5,pr(1.8,7.2,t))+.42*math.sin((rt-6.)*.72)*ss(6.,7.5,rt)*(1-ss(11.2,12.6,rt));E.u.update(uKeyPos=(foc[0]*(1-v)+5.2*math.sin(L*1.6-.9),3.4,4.3),uKeyCol=(2.35,2.25,2.05),uAmb=.44,uSky=.6,uFog=mix(.55,.03,v),uFog0=mix(2.6,8.,v),uFogCol=tuple(np.array(OR)*.5));E.keyc=tuple(foc*(1-v)+KC*v);E.keyr=mix(1.6,KR,v);E.keysize=.55;E.skyr=E.keyr
        G=dict(uBase=OR,uRough=.95,uSheen=.08,uSpec=0.,uWeaveS=.62,uWeaveN=1.1);dim=1.
        if fall:
            k=ss(3.2,.8,dd);E.keyc=tuple(KC*(1-k)+s.EYE*k);E.keyr=E.skyr=float(np.clip(dd*1.15,.35,KR));E.keysize=.55
            x=np.array([math.cos(.10),math.sin(.10),0]);MN=needle.place(s.EYE-x*1.748,s.EYE+x*.152)@sc(1,1.7,1.7)
            if dd>0.:E.draw(s.g,'cloth3',uNI=np.linalg.inv(MN),**G)
            # the first second of the film waits behind the eye, running backwards to its first frame
            if E.si==0:
                i=int(cl(480-int(ft*60+1e-3),1,68));a=cv2.imread(f'{S}/final/s01/{i//2:04d}.png' if i%2==0 else f'{S}/final60/s01/{i:04d}.png')[:,:,::-1];b=np.empty(a.shape[:2]+(4,),'u1');b[...,:3]=a;b[...,3]=255;E.tex('S1in',b,wrap=False)
            hh=2*math.tan(math.radians(s.F1)/2)*s.DC;E.draw(s.card,'port',tr(*(s.EYE-s.dr*(s.zf+s.DC)))@rz(.10)@sc(6*hh*16/9,6*hh,1),tex='S1in',cast=False,uSpec=0.,uFog=0.)
        else:E.draw(s.g,'cloth2',**G)
        for th in(s.B,s.A,s.C):
            if th.n:E.draw(th.mesh,'silk2',inst=th.buf,ninst=th.n,uSpec=.3,uP0=(1.,0,0,0),uTime=rt,uP1=(*bar(rt),2.6,ss(8.8,9.4,rt)*(1-ss(12.3,12.6,rt))))
        # badge
        if t>1.72:
            u=pr(1.72,2.,t);z=mix(4.2,.02,ei(u,2.4));sq=.05*math.exp(-(t-2)*9)*math.cos((t-2)*38) if t>2 else 0;W=3.25*(1+sq);M=tr(0,LY,z)@rz(mix(.5,.0,eo(u,2))+.0)@rx(mix(-.7,0,u))
            for i in range(7):E.draw(s.card,'patch',M@tr(0,0,.010*i)@sc(W,W*s.la,1),tex='logo',cut=.5,uP0=(1. if i==6 else 0.,0,0,0),uP1=(mix(-.5,1.9,pr(5.30,6.15,t)),1. if 5.3<t<6.15 else 0.,0,0),uSpec=.8,uRough=.42,cast=i in(0,6))
        # needle and thread
        T1=1.96
        if t<2.4:
            ph=t*15.;pc=at(s.c0);dv=(1-ei(pr(0,.05,t),1)) if t<.05 else 0;tip=np.array([pc[0]+.03*math.cos(ph*math.pi),pc[1]+.13*math.cos(ph*math.pi),.02+.36*abs(math.sin(math.pi*ph))**.8+3.*dv+6*ei(pr(T1,2.35,t),2)]);ey=tip+np.array([.18,.50,2.2])*1.05
            E.draw(s.nd,'steel',needle.place(tip,ey)@sc(1,2.1,2.1),uBase=(.85,.85,.87),uRough=.18,uMetal=1.,ENV='dark',uAmb=1.6);eh=tip+(ey-tip)*.92;last=np.array([pc[0],pc[1],.03]);q=np.linspace(0,1,240)[:,None];pts=last*(1-q)**3+3*(last+np.array([-.05,-.05,.4]))*q*(1-q)**2+3*(eh+np.array([-.5,-.35,.6]))*q*q*(1-q)+eh*q**3
        else:
            # thread runs up out of frame, is cut at 4.6, falls; the needle drops beside the line
            end=s.st[-1,2:];last=np.array([end[0],end[1],.03]);q=np.linspace(0,1,240)[:,None];up=last*(1-q)**3+3*(last+np.array([.10,-.05,1.2]))*q*(1-q)**2+3*np.array([2.9,.9,3.4])*q*q*(1-q)+np.array([3.4,2.2,7.])*q**3;w=np.linspace(0,1,240);fall=np.concatenate([s.fall,(.018+.012*w)[:,None]],1);k=ei(pr(4.62,5.12,t),1.7);k2=np.clip(k*1.6-(1-w)*.0-(w*.0),0,1)[:,None];pts=up*(1-k2)+(fall+s.wa.sway(rt,.5*w))*k2
            if t>4.6:
                f=pr(4.62,4.93,tn);b=tn-4.93;bz=0.
                if b>0:
                    for t0,du,hh in((0,.20,.34),(.20,.12,.11),(.32,.07,.03)):
                        if t0<=b<t0+du:x=(b-t0)/du;bz=4*hh*x*(1-x)
                ang=mix(1.5,.0,eo(pr(4.62,5.3,tn),1.6));ctr=np.array([1.25+.18*eo(pr(4.93,5.6,tn),2),-1.74,.07+4.*(1-f*f)*(b<0)+bz]);dr=np.array([math.cos(.10+ang*.8),math.sin(.10+ang*.8),.55*(1-f)+.35*bz]);dr=nz(dr);rq=E.ft+(rt-E.ft)*.34 if 6.6<E.ft<8.28 else rt;_p=s.wa.pose(ctr,dr,rq);E.draw(s.nd,'steel',needle.place(*_p)@sc(1,1.7,1.7),uBase=(.85,.85,.87),uRough=.18,uMetal=1.,ENV='dark',uAmb=1.5*dim+.02)
        if 5.28<t<6.75:
            x=np.array([math.cos(.10),math.sin(.10),0]);q=eio(pr(5.38,5.97,t),1.7);R=nz(np.cross(nz(g-c),(0,1,0)));U_=np.cross(R,nz(g-c));B=np.eye(4);B[:3,0]=R;B[:3,1]=U_;B[:3,2]=-nz(g-c)
            if t<6.02:a_=math.sin(math.pi*pr(5.32,6.02,t))**.7;E.draw(s.card,'star',tr(*(s.EYE+x*(-1.70+1.83*q)+[0,0,.075]))@B@sc(.62*a_+.01),blend=True,add=True,cast=False,uSpec=0.,uEmit=tuple(np.array([1.,.93,.82])*1.5*a_))
            if t>5.93:b_=pr(5.93,6.0,t)*math.exp(-max(0,t-6.0)*6.5);E.draw(s.card,'star',tr(*(s.EYE+x*.13+[0,0,.08]))@B@rz(.5*(t-5.9))@sc(1.75*b_**.6+.01),blend=True,add=True,cast=False,uSpec=0.,uEmit=tuple(np.array([1.,.95,.88])*3.*b_))
        if 8.62<rt<9.72:   # a first glint runs up the resting needle, so the held picture stays alive
            f_=nz(g-c);x=np.array([math.cos(.10),math.sin(.10),0]);q=eio(pr(8.70,9.36,rt),1.6);R=nz(np.cross(f_,(0,1,0)));U_=np.cross(R,f_);B=np.eye(4);B[:3,0]=R;B[:3,1]=U_;B[:3,2]=-f_;a_=math.sin(math.pi*pr(8.62,9.42,rt))**.7
            if a_>0:E.draw(s.card,'star',tr(*(s.EYE+x*(-1.70+1.83*q)+[0,0,.075]))@B@sc(.78*a_+.01),blend=True,add=True,cast=False,uSpec=0.,uEmit=tuple(np.array([1.,.95,.86])*1.7*a_))
            b_=pr(9.24,9.32,rt)*math.exp(-max(0,rt-9.32)*8)
            if b_>.01:E.draw(s.card,'star',tr(*(s.EYE+x*.13+[0,0,.08]))@B@rz(.4)@sc(1.05*b_**.6+.01),blend=True,add=True,cast=False,uSpec=0.,uEmit=tuple(np.array([1.,.95,.88])*1.9*b_))
        if 6.5<t<7.46:
            f_=nz(g-c);R=nz(np.cross(f_,(0,1,0)));U_=np.cross(R,f_);B=np.eye(4);B[:3,0]=R;B[:3,1]=U_;B[:3,2]=-f_;al=math.sin(math.pi*pr(6.5,7.46,t))
            for i,(v_,z) in enumerate(s.lint):
                p=s.EYE+np.array([v_[0]*.55-.35*(i%3),v_[1]*.8-.25*(i%3),.10+abs(v_[2])*3.2*(i/90.)**1.2]);
                if np.dot(p-c,f_)>.12:E.draw(s.card,'mote',tr(*p)@B@sc(z*1.5),blend=True,add=True,cast=False,uSpec=0.,uEmit=tuple(np.array([.9,.62,.4])*.55*al))
        gk=ss(5.30,5.52,rt);_w=np.linspace(0,1,240);s.th.set(pts,.0115+.0185*gk*_w*_w*(3-2*_w));E.draw(s.th,'thread',uBase=tuple(mix(np.array((.70,.625,.48)),np.array(wa.GC),gk)),uRough=.7,uSheen=.3,uP0=(3,mix(30.,11.,gk),mix(900.,340.,gk),0))
        if rt>T0:s.wa.draw(E,rt,pts[-1],c)
        if 1.98<t<4.4:
            for i,(v_,z) in enumerate(s.lint):
                q=t-2.;k=1-math.exp(-q*3.2);p=np.array([v_[0]*1.7*k,LY+v_[1]*1.5*k,.10+abs(v_[2])*2.0*k-.35*q*q*.3]);al=(1-pr(2.4,4.3,t))
                if p[2]>0:E.draw(s.card,'mote',tr(*p)@sc(z*4),blend=True,add=True,cast=False,uSpec=0.,uEmit=(.9*al,.6*al,.35*al))
        return tuple(np.array(OR)*.5*dim)
import s01
MATS['cloth2']=MATS['weave'].replace('*X.r','').replace('mix(1.,w.z,.85)','mix(1.,w.z,.75)')
MATS['patch']='''void mat_(inout Mat m){vec4 t=texture(uTex,U);if(t.a<.5)discard;vec3 c=t.rgb;float e=1.-uP0.x;m.base=mix(c*.62,vec3(.004,.20,.23),e);float st=vn(U*vec2(900.,300.));m.base*=.94+.12*st;m.n=normalize(m.n+vec3((st-.5)*.10,(vn(U*vec2(700.,400.)+9.)-.5)*.10,0.)*uP0.x);m.sheen=.05;float bd=U.x+(1.-U.y)*.25-uP1.x;m.emit+=uP0.x*uP1.y*c*vec3(1.,.97,.9)*.55*exp(-bd*bd*90.);}'''
EYT='''vec3 cN=(uNI*vec4(uCam,1.)).xyz,pN=(uNI*vec4(P,1.)).xyz;'''
MATS['cloth3']='uniform mat4 uNI;'+MATS['cloth2'].replace('void mat_(inout Mat m){','void mat_(inout Mat m){'+EYT+'if(cN.z<=0.)discard;vec3 hN=cN+(pN-cN)*(cN.z/(cN.z-pN.z));if(length(vec2(hN.x-clamp(hN.x,%.3f,%.3f),hN.y))<%.4f)discard;'%(needle.HX0,needle.HX1,needle.HR+.012),1)
MATS['port']='void mat_(inout Mat m){vec2 q=(U-.5)*6.,o=max(abs(q)-.5,0.);vec3 c=texture(uTex,clamp(q+.5,.0005,.9995)).rgb;c=mix(c,.76-.24*log(max(1.-(c-.76)/.24,.02)),step(.76,c));m.base=vec3(0);m.ao=0.;m.sheen=0.;m.emit=c*exp(-dot(o,o)*7.);}'
MATS['star']='void mat_(inout Mat m){vec2 q=(U-.5)*2.;float r=length(q);float s=exp(-abs(q.y)*46.)*exp(-abs(q.x)*3.6)+.7*exp(-abs(q.x)*46.)*exp(-abs(q.y)*5.5)+.9*exp(-r*r*140.)+.10*exp(-r*7.);m.base=vec3(0);m.a=1.;m.ao=0.;m.sheen=0.;m.emit=uEmit*s*smoothstep(1.,.6,r);}'
def post(a,t):
    t=rm(t)
    a=srgb(tone(bloom(a,.05*(1-ss(7.5,7.7,t)),.85),.76));fl=math.exp(-t*16)*.55 if t<.4 else 0
    return a+fl*np.array([1.,.93,.82])
