from eng import *;import needle
from fix112_fx import dust,threaded
LAM=9.;AMP=2.3;NL=5.4
def phase(t):  # cycles travelled; integer+.5 = pierce down, integer = burst up
    ks=[(0,0),(2,4),(3,6),(4,9),(5.0,14)];
    for a,b in zip(ks,ks[1:]):
        if t<=b[0]:return a[1]+(t-a[0])/(b[0]-a[0])*(b[1]-a[1])
    return ks[-1][1]
def path(s):s=np.asarray(s,'f8');return np.stack([s,AMP*np.sin(2*np.pi*s/LAM)*np.where(np.sin(2*np.pi*s/LAM)>0,1.,.62),1.6*np.sin(s*.045)+.5*np.sin(s*.13)],-1)
def groundz(x):return 1.6*np.sin(x*.045)+.5*np.sin(x*.13)
class Shot:
    DUR=6.;N=30;ENV='dark';SHUT=.24
    def __init__(s,E):
        s.nd=needle.build(E);E.env('studio');E.env('dark');E.weave('canvas');s.nx,s.ny=360,230;X,Y,s.q=grid(s.nx,s.ny,1,1,True);s.gu=X;s.gv=Y
        z=np.zeros((s.nx*s.ny,3));s.g=Mesh(E,z,z,s.q,dyn=True);s.th=Tube(E,420,12);s.card=quad(E);s.key=None
        rng=np.random.default_rng(5);s.dust=rng.uniform(-1,1,(170,4));s.plan()
    def hgt(s,X,Z,t):
        h=.55*np.sin(X*.11+Z*.16)+.38*np.sin(X*.23-Z*.31+1.3)+.10*np.sin(X*.9+Z*.5)+.07*np.sin(Z*1.7-X*.6)+.035*np.sin(X*2.3+Z*2.9)
        ph=phase(t);dz=Z-groundz(X);near=np.exp(-(dz/2.4)**2);h=h*(1-.85*near)
        for k in range(max(0,int(ph*2)-14),int(ph*2)+2):
            if k<0:continue
            xs=k*LAM/2;up=k%2==0;age=(ph*2-k)/2/ max(1e-3,(phase(t+.02)-phase(t-.02))/.04)  # seconds since pierce
            r2=(X-xs)**2+(Z-groundz(xs))**2;sg=1. if up else -1.
            if age<0:a=sg*.85*max(0,1+age/.10)**2 if age>-.10 else 0.
            else:a=sg*.85*math.exp(-age*9)*math.cos(age*38);
            h=h+a*np.exp(-r2/.9)+(-.12*np.exp(-r2/.35) if age>0 else 0)
            if 0<age<.7:h=h+.13*np.exp(-age*4.5)*np.sin(np.sqrt(r2)*3.2-age*26)*np.exp(-r2/ (3+age*60))
        return h
    def ncam(s,t):
        ph=phase(t);sx=ph*LAM;tip=path(sx);ey=path(sx-NL*.86);return tip,ey,sx
    # ---------- camera and needle at any time; also used to measure how fast the needle crosses the screen
    def hb(s,X,Z):return (.55*np.sin(X*.11+Z*.16)+.38*np.sin(X*.23-Z*.31+1.3))*(1-.85*np.exp(-((Z-groundz(X))/2.4)**2))
    def rig(s,t):
        tip,ey,sx=s.ncam(t);cut=0 if t<2 else 1 if t<3 else 2 if t<4 else 3;gz=groundz
        if cut==0:
            w=eio(pr(.2,1.9,t),1.6);e=np.array([sx-7.2+1.0*math.sin(t*1.7),1.55+.9*(1-ss(0,.9,t))+.25*math.sin(t*3.1),gz(sx-6)+mix(3.6,-2.6,w)]);g=np.array([sx+.6,.35,gz(sx)]);fv=50;ro=.13*math.sin(t*2.2+.4);ap=.035;fo=np.linalg.norm(np.array([sx-2.5,0,gz(sx)])-e)
        elif cut==1:
            e=np.array([sx-.6+1.6*(t-2.5),.72,gz(sx)+3.9-.7*(t-2)]);g=np.array([sx-2.0,.32,gz(sx)]);fv=44;ro=-.08;ap=.05;fo=3.7
        elif cut==2:   # racing beside the needle, lens almost on the cloth, straight into the sun
            u=t-3;ex=sx-6.7+1.1*ss(0,1,u);ez=gz(sx-3)-2.8+.6*u;e=np.array([ex,.62+max(0,s.hb(ex,ez))+.10*math.sin(u*5.),ez]);g=np.array([sx+.6,.92-.1*u,gz(sx)-.05]);fv=46;ro=-.13+.17*u;ap=.022;fo=np.linalg.norm(np.array([sx-1.4,.6,gz(sx)])-e)
        else:
            u=ei(pr(4,5,t),2);e=np.array([sx-6.2+1.*u,1.3+5.*u,gz(sx-6)+2.6-2.6*u]);g=np.array([sx+1.5+1.5*u,.1,gz(sx+1)]);fv=58+6*u;ro=.20-.35*u;ap=.03;fo=np.linalg.norm(tip-e)-.8
        if t>=5.0:  # leap across the sun, then bullet time
            slow=eo(pr(5.0,5.52,t),2.2)*.93+.07*pr(5.3,6.1,t);sx0=14*LAM;z0=groundz(sx0);p0=path(sx0);ap_=np.array([sx0+4.6,4.15,z0-.55]);cp=np.array([sx0+1.6,4.6,z0-.1]);q=lambda w:(1-w)**2*p0+2*w*(1-w)*cp+w*w*ap_
            d1=np.array([-.80,-.05,.60]);d0=nz(np.array([-.42,-.90,.02]));tw=eio(pr(5.03,5.56,t),1.7);an=math.acos(float(np.clip(np.dot(d0,nz(d1)),-1,1)));d=nz((math.sin((1-tw)*an)*d0+math.sin(tw*an)*nz(d1))/math.sin(an))
            tip=q(slow);ey=tip+d*NL
            o=keys(t,[(5.,.0),(5.45,.55,lambda u:eo(u,2)),(6.1,.95,lambda u:u)]);ctr=(tip*.55+ey*.45);bk=1-eio(pr(5.0,5.60,t),1.8);e=np.array([sx0-3.2+1.2*o,.75+.55*o,z0+3.4-3.0*o])+bk*np.array([-3.6,.15,2.2]);g=mix(np.array([sx0+2.5,2.2,z0-.4]),ctr+np.array([1.,-.25,-.2]),ss(5.,5.5,t));fv=mix(58,46,ss(5.,5.5,t));ro=.28*(1-ss(5.0,5.5,t))-.10;ap=.034;fo=np.linalg.norm(ctr-e)-.3;sx=sx0
        return tip,ey,sx,cut,e,g,fv,ro,ap,fo
    def scr(s,t):
        """needle sample points in 1080p pixels"""
        tip,ey,_,_,e,g,fv,ro,_,_=s.rig(t);f=nz(g-e);r=nz(np.cross(f,(0,1,0)));u=np.cross(r,f);m=rot(f,ro)[:3,:3];r,u=m@r,m@u;P=tip+(ey-tip)*np.linspace(0,1,15)[:,None]-e;z=P@f;k=540/math.tan(math.radians(fv)/2);o=np.stack([P@r,P@u],1)/np.maximum(z,.2)[:,None]*k;return o,(z>.25)&(np.abs(o[:,0])<1250)&(np.abs(o[:,1])<760)
    def plan(s):
        """per frame: how much of the shutter to use and how many passes, so a fast needle is one clean streak instead of a fan"""
        T=(np.arange(360)+.5)/60;D=[]
        for t in T:
            a,va=s.scr(max(1e-4,t-.004+.0001));b,vb=s.scr(t+.0039);v=va|vb;D.append(np.linalg.norm(a-b,axis=1)[v].max() if v.any() else 0)
        D=np.array(D);k=np.clip(48/np.maximum(D,1),.16,1);k=np.minimum(k,np.interp(T,[0,.10,.30],[1,1,.0])+k*(T>.10));k[T<.10]=1.;s.D=D;s.K=(T,k);s.P=(T,np.clip(24+D*k/1.7,30,56))
    def n(s,t):return int(np.interp(t,*s.P)) if t<5.25 and t>.06 else 40 if t>=5.25 else 30
    def __call__(s,E,t):
        E.defaults();t=E.ft+(t-E.ft)*float(np.interp(E.ft,*s.K));tip,ey,sx,cut,e,g,fv,ro,ap,fo=s.rig(t)
        # ground follows
        fsx=s.ncam(min(E.ft,5.))[2];cxg=fsx+6;wx,wz=96,64
        if E.si==0:
         X=cxg+wx*np.sign(s.gu)*np.abs(s.gu*2)**1.55*.5;Z=groundz(cxg)+wz*np.sign(s.gv)*np.abs(s.gv*2)**1.7*.5
         H=s.hgt(X,Z,min(t,5.6));dXu=np.gradient(X,axis=1);dHu=np.gradient(H,axis=1);dZv=np.gradient(Z,axis=0);dHv=np.gradient(H,axis=0);nx=-dHu/dXu;nz_=-dHv/dZv;l=1/np.sqrt(nx*nx+nz_*nz_+1)
         P=np.stack([X,H,Z],-1).reshape(-1,3);Nn=np.stack([nx*l,l,nz_*l],-1).reshape(-1,3);s.g.update(P,Nn,uv=np.stack([X,Z],-1).reshape(-1,2))
        # thread: from needle eye back along relaxed stitch line
        L0=sx-NL*.86 if t<5 else sx;xs=L0-np.linspace(0,1,420)**1.15*62;pp=path(xs);sn=np.sin(2*np.pi*xs/LAM);st=np.where(sn>0,.16+.16*np.sin(np.clip(sn,0,1)*np.pi/2),-.35)*np.minimum(1,np.abs(sn)*4)*1.;age=(L0-xs)/7.;w=np.clip(age,0,1);w=w*w*(3-2*w)
        pp[:,1]=pp[:,1]*(1-w)+st*w
        if t>=5.0:
            sx0=sx;m=120;w=np.linspace(0,1,m)[:,None];a0=ey;b0=np.array([sx0-.3,0.02,groundz(sx0)]);c1=ey+nz(ey-tip)*mix(1.1,3.2,ss(5.36,5.80,t));c2=np.array([sx0-1.2,3.4,groundz(sx0)+.6]);c=(1-w)**3*a0+3*w*(1-w)**2*c1+3*w*w*(1-w)*c2+w**3*b0;am=.62*ss(5.15,5.75,t)*np.sin(w*np.pi)**1.5;an=w*15.+t*.9;c=c+np.concatenate([np.cos(an)*.5,np.sin(an),np.cos(an)*.9],1)*am
            pp=np.vstack([c,pp[:300]]);
        M=needle.place(tip,ey)@sc(1,1.75,1.75);rad=.085 if t<5 else .06
        if E.ft>.13:pp,k=threaded(M,pp,side=-1.,tail=mix(.95,.42,ss(5.0,5.01,t)));rad=np.concatenate([np.full(k,.042),np.linspace(.042,rad,40),np.full(420,rad)])[:420]
        s.th.set(np.vstack([pp,pp[-1:]+(pp[-1:]-pp[-2:-1])*np.arange(1,60)[:,None]])[:420],rad)
        E.u.update(uKeyPos=(sx+24,6.6,e[2]-7),uKeyCol=(8.5,4.9,2.6),uAmb=.34,uSky=.5,uFog=.022,uFog0=8.,uFogCol=(.12,.030,.007),uRim=(.10,.03,.01),uRimDir=(1,.15,0))
        E.keyc=(sx-1,0,groundz(sx));E.keyr=13.;E.keysize=2.2;E.skyr=13.
        E.cam(e,g,fov=fv,focus=fo,ap=ap,near=.05,far=220,roll=ro)
        E.under=sky(E,'dawn',DAWN,t)
        E.draw(s.g,'ground',uBase=(.050,.047,.052),uRough=.9,uSheen=.12,uWeaveS=.40,uWeaveN=1.25)
        E.draw(s.nd,'steel112',M,uBase=(.85,.85,.87),uRough=.2,uMetal=1.,uAmb=.6 if t<5 else mix(.6,1.1,ss(5.15,5.5,t)),ENV='dark',uP0=(ss(.10,.5,E.ft),0,0,0))
        E.draw(s.th,'thread',uBase=(.42,.075,.012) if cut!=3 or t<5 else (.42,.075,.012),uRough=.7,uSheen=.2,uEmit=(.05,.009,.001),uP0=(3,2.6,40,0))
        f=nz(g-e);r=nz(np.cross(f,(0,1,0)));u=np.cross(r,f);B=np.eye(4);B[:3,0]=r;B[:3,1]=u;B[:3,2]=-f
        ds=[np.array([cxg+((a*30-(cxg*.9)+t*2)%60-30),1.6+b*1.9+.2*math.sin(t+i),groundz(cxg)+c*12]) for i,(a,b,c,d) in enumerate(s.dust)];nw=ss(.12,.4,E.ft)
        if nw<1:
            for base,(a,b,c,d) in zip(ds,s.dust):
                if np.dot(base-e,f)>1.2:E.draw(s.card,'mote',tr(*base)@B@sc(.016+.03*abs(d)),blend=True,add=True,cast=False,uEmit=tuple(np.array([1.5,.75,.35])*(1-nw)),uSpec=0.)
        if nw>0:dust(E,s.card,ds,.020+.034*np.abs(s.dust[:,3]),(1.5,.75,.35),e,f,B,float(fo),ap,nw)
        return (.02,.007,.003)
from s01 import post as _p
MATS['ground']='''void mat_(inout Mat m){float ds=length(uCam-P);float lod=smoothstep(14.,40.,ds);vec2 q=U*uWeaveS;vec4 w=texture(uWeave,q);vec4 w2=texture(uWeave,q*.11+.37);m.n=bump(m.n,P,U,normalize(vec3((w.xy*2.-1.)*uWeaveN*(1.-lod*.7),1.)));float z=mix(w.z,.5,lod);m.ao=mix(.18,1.,z);m.base*=mix(.35,1.5,z)*(.8+.4*w2.w)*(.8+.4*fbm(q*7.));}'''
DAWN='''vec3 sky(vec3 d,vec2 v){float h=max(d.y,0.);vec3 sd=normalize(vec3(1.,.13,-.16));float c=max(dot(d,sd),0.);float f=.35+.65*pow(max(dot(normalize(vec3(d.x,0,d.z)),normalize(vec3(sd.x,0,sd.z))),0.),2.);
vec3 s=mix(vec3(.12,.030,.007)*f*2.2,vec3(.006,.004,.007),1.-exp(-h*7.));s+=vec3(1.,.34,.07)*pow(c,40.)*.55+vec3(1.,.55,.2)*pow(c,600.)*2.2+vec3(1.,.8,.55)*smoothstep(.99955,.9997,c)*8.;s*=.92+.16*fbm(d.zy*vec2(3.,18.));return s;}'''
def post(a,t):return srgb(tone(bloom(a,.17,.7)))
