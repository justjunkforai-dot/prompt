from type3d import *
from stitch import *;import needle
from tee import printtex,TWIST
WC=(.150,.0042,.0165);GOLDT=(.86,.43,.05);IV=(.66,.585,.43)
def ease_w(u):return u*u*(3-2*u)
class Shot:
    """7: Punjab. 0-4 embroidery + phulkari, 4-8 Saragarhi"""
    DUR=8.;N=28;ENV='studio';SHUT=.5;SHJ=0.;CLEAN=0.;CUTS=[4.,6.,6.5,7.,7.5]
    def n(s,t):
        s.SHUT=.20 if t<3.6 else .36
        if 4.<=t<6.:return 46 if t<4.07 else 56 if 4.42<t<4.66 or 4.92<t<5.2 else 26
        if 6.<=t:return 56 if t<6.45 or (t-6.)%.5<.17 or t>7.72 else 26
        return s.N
    def __init__(s,E):
        E.env('studio');E.env('hot');E.env('dark');E.weave('canvas')
        p=shape_path('baloo','ਪੰਜਾਬ',1000);from satin2 import satin2;s.st,s.h=satin2(p,4.4,.0185);s.un=tatami(p,4.4,.022,.55);o=np.argsort(s.un[:,0]);s.un=s.un[o]
        # underlay stitches appear just before the satin gets there
        c=(s.st[:,:2]+s.st[:,2:])/2;from scipy.spatial import cKDTree;_,i=cKDTree(c).query((s.un[:,:2]+s.un[:,2:])/2);s.uo=i
        from scipy.ndimage import gaussian_filter1d as gf;s.c0=gf(c,3,axis=0,mode='nearest');s.c1=gf(c,16,axis=0,mode='nearest');s.c2=gf(c,62,axis=0,mode='nearest');s.c9=gf(c,10,axis=0,mode='nearest');s.tw=Thread(E,len(s.st)+4);s.tu=Thread(E,len(s.un)+4,3,3)
        # phulkari field
        P=[];C=[];D=[];R=.30;pal=[ORANGE,GOLDT,(.95,.16,.36),IV,(.0,.33,.36)]
        for j in range(-9,10):
            for i in range(-16,17):
                if (i+j)%2:continue
                cx,cy=i*R,j*R*1.0;dx=max(0,abs(cx)-2.35);dy=max(0,abs(cy+.02)-1.13)
                if abs(cx)<2.52 and abs(cy+.02)<1.32:continue
                ring=math.hypot(dx,dy*1.15);m=(abs(i)//2+abs(j)//2)%5;q=(i*i+3*j*j)
                a,b=diamond(cx,cy,R*.90,.0175,pal[(abs(i)+abs(j))//2%5]);P.append(a);C.append(b);D.append(np.full(len(a),ring))
                a,b=diamond(cx,cy,R*.34,.0175,pal[((abs(i)+abs(j))//2+2)%5]);P.append(a);C.append(b);D.append(np.full(len(a),ring+.35))
        s.ph=np.vstack(P);s.pc=np.vstack(C);s.pd=np.concatenate(D);r=np.random.default_rng(2);s.pd=s.pd+r.uniform(0,.12,len(s.pd));s.tp=Thread(E,len(s.ph)+4,3,4);s.lift=np.where(np.arange(len(s.ph))<0,0,0.);print('stitches',len(s.st),len(s.un),len(s.ph))
        s.nd=needle.build(E);s.fl=Mesh(E,np.array([[-20,-13,0],[20,-13,0],[20,13,0],[-20,13,0.]])*4,np.tile([0,0,1.],(4,1)),[0,1,2,0,2,3],np.array([[-20,-13],[20,-13],[20,13],[-20,13.]])*4);s.th=Tube(E,160,10);s.sub=None
        # Saragarhi: the battle lives in sgwar.py (layers from sgart.py)
        import sgwar;s.WAR=sgwar.War(E);s.q=quad(E)
        s.yr=[text3d(E,'anton',t,1.,.16,.022,track=.02) for t in('18','97')]
        rng=np.random.default_rng(8);s.em=[(rng.uniform(-1,1),rng.uniform(0,1),rng.uniform(-1,1),rng.uniform(.4,1),rng.uniform(.5,1.6)) for _ in range(170)]
        
    # ----- embroidery
    def head(s,t):  # stitches completed
        n=len(s.st);return float(keys(t,[(0,0),(.95,95),(1.05,110),(2.,n)],lambda u:u)) if t<2 else n
    def emb(s,E,t):
        E.defaults();E.env('studio');E.weave('canvas');ft=E.ft;nh=s.head(t)
        if E.si==0:
            f=s.head(ft);i=np.arange(len(s.st));g=np.clip(f-i,0,1);s.tw.set(s.st,np.tile(np.array(IV),(len(s.st),1)),.0235,g,np.full(len(s.st),.012));k=s.uo<f+10;s.tu.set(s.un,np.tile(np.array(IV)*.85,(len(s.un),1)),.024,k*1.)
            r=0 if ft<1.9 else sum(.95*eo((ft-b)/.45,3) for b in(1.95,2.5,3.,3.5) if ft>=b)-.05;s.tp.set(s.ph,s.pc,.0205,np.clip((r-s.pd)/.16,0,1))
        at=lambda C,q:np.array([np.interp(q,np.arange(len(C)),C[:,0]),np.interp(q,np.arange(len(C)),C[:,1]),0.]);i=min(int(nh),len(s.st)-1);fr_=nh-int(nh) if t<2 else 1.;a,b=s.st[i,:2],s.st[i,2:]
        if i%2:a,b=b,a
        ph=t*15.;fs=ss(.95,1.08,t);pc=mix(at(s.c0,nh),at(s.c1,nh),max(ss(.8,1.2,t),fs));sw=(b-a)*(.5*math.cos(ph*math.pi))*(1-fs);pt=pc[:2]+sw*.6;hz=abs(math.cos(ph*math.pi));tip=np.array([pt[0],pt[1],.02+.34*abs(math.sin(math.pi*ph))**.8-.10*(hz**8)])
        up=ei(pr(1.98,2.3,t),2)*6;tip[2]+=up;ey=tip+np.array([.10,.55,2.2])*1.05+np.array([.03*math.sin(t*40),0,0])
        j=min(int(nh),len(s.st)-1);foc=mix(at(s.c1,nh),at(s.c2,nh),ss(.7,1.3,t))
        # camera: macro crawl -> chase -> crane up to top view
        c1=foc+np.array([-.55+.35*t,-1.05,.62]);g1=foc+np.array([.05,.05,.05]);w=eio(pr(.92,1.35,t),2);c2=foc+np.array([-1.7,-2.0,1.75]);g2=foc+np.array([.25,.12,0]);c=mix(c1,c2,w);g=mix(g1,g2,w)
        kk=sum(math.exp(-(t-b_)*10) for b_ in(2.,2.5,3.,3.5) if t>=b_);v=eio(pr(1.75,2.25,t),2.6);H=mix(4.6,6.0,pr(2.,4.,t))-.12*kk+7.*ei(pr(3.72,4.,t),3);an=mix(-.55,.10,eio(pr(2.,3.9,t),1.3));c3=np.array([math.sin(an)*H*.34,-H*.42+.4*pr(2,4,t),H*.90]);c=mix(c,c3,v);g=mix(g,np.array([0,-.02,0]),v);d=np.linalg.norm(c-g)
        E.cam(c,g,up=(0,1,.0) if True else 0,fov=mix(34,40,v),focus=mix(np.linalg.norm(c-foc),d,v),ap=mix(.022,.02,v)*(1-.6*v),near=.05,far=60,roll=mix(-.12,.08,pr(0,1.8,t))*(1-v)+.10*math.sin(an*3)*v)
        L=an*3.5+t*1.6;E.u.update(uFog=mix(.55,.05,v),uFog0=mix(2.6,7.,v),uFogCol=tuple(np.array(WC)),uKeyPos=(foc[0]*(1-v)+5.5*math.cos(L+1.8),4.0*math.sin(L*.8+1.4)+1,3.6),uKeyCol=(2.5,2.3,2.05),uAmb=.40,uSky=.6);E.keyc=tuple(foc*(1-v));E.keyr=mix(1.5,5.2,v);E.keysize=.5;E.skyr=E.keyr
        E.draw(s.fl,'cloth2',uBase=WC,uRough=.95,uSheen=.10,uSpec=0.,uWeaveS=.62,uWeaveN=1.1)
        for th in(s.tu,s.tw,s.tp):
            if th.n:E.draw(th.mesh,'silk',inst=th.buf,ninst=th.n,uSpec=.3,uP0=(1.,0,0,0))
        if t<2.35:
            E.draw(s.nd,'steel',needle.place(tip,ey)@sc(1,2.1,2.1),uBase=(.85,.85,.87),uRough=.18,uMetal=1.,ENV='dark',uAmb=1.6)
            eh=tip+(ey-tip)*.92;last=mix(np.array([*a,.03]),at(s.c9,nh)+np.array([0,0,.03]),fs);q=np.linspace(0,1,160)[:,None];sl=np.array([-.45,-.30,.55]);pts=last*(1-q)**3+3*(last+np.array([-.05,-.05,.35]))*q*(1-q)**2+3*(eh+sl)*q*q*(1-q)+eh*q**3;s.th.set(pts,.0115);E.draw(s.th,'thread',uBase=IV,uRough=.7,uSheen=.3,uP0=(3,30.,900,0))
        return WC
    # ----- battle: sgwar.py
    def back(s,E,t):  # t 0..2 : it was a print all along, on a real back, in three colours, one a beat. Nothing burns here either: haze and light only, no sparks near the flag
        import ppl;ppl.COL.setdefault('saragarhi-1897_0h',.20)
        E.defaults();k=min(2,int(t/.5+1e-6)-1) if t>=.5-1e-6 else -1;E.env('hot' if k<1 else 'studio');E.weave('knit');q=t-(k+1)*.5 if k>=0 else t;kk=math.exp(-q*8);d=ei(pr(1.70,2.,t),3)     # 6.0 the battle is the print on his back (same framing as the last war picture) and the lens pulls away; 6.5 7.0 7.5 the year slams in
        f,pw,cx,cy,tone_,em,ti=(('saragarhi-1897_0h',.411,-.012,-.084,0.,(1.,.62,.24),(1.05,.97,.89)),('saragarhi-1897_2',.513,.027,.006,1.,(.30,.58,1.),(.90,.97,1.10)),('saragarhi-1897_4',.406,.037,-.071,2.,(.88,.90,.95),(.97,.98,1.01)))[max(k,0)]
        o=k<0;k=max(k,0);kk=0 if o else kk;h=.50/pw;sd=1 if k%2 else -1;D=mix((1.58,1.60,1.58)[k],(1.50,1.52,1.51)[k],eo(q/.5,2))-.07*kk;a=sd*(.075-.19*q);e=np.array([math.sin(a)*D*.6,.02-.04*q,D]);g=np.array([0,0,0]);e=mix(e,np.array([.0,-.02,.34]),d);
        if t<1.:u=eio(pr(-.02,.48,t),2.);q0=t-.5;e=np.array([mix(.006,-.03+.05*t,u),mix(.021,.02,u),mix(.862,D+.06,u) if o else D]);g=np.array([mix(.006,0,u),mix(.021,0,u),0])
        E.cam(e,g+np.array([0,-.02,0])*d,fov=36,focus=max(.1,e[2]-.05),ap=.006*(1-d),near=.02,far=30,roll=(.05*sd*(kk-.4)+.6*d) if t>=1. else (.012*math.sin((4+t)*1.7-6.8)*(1-u) if o else 0)-.02*sd*u*(1 if o else .5*(1-kk)))
        E.under=sky(E,'haze',HAZE,t+2,A=(kk*(.5 if k!=1 else 1.1),tone_,0,0));E.u.update(uKeyPos=(-1.4,1.3,2.2),uKeyCol=(2.,2.,2.),uAmb=.8,uRim=(0,0,0))
        for n,x in enumerate(('18','97') if not o else ()):
            m=s.yr[n];sg=-1 if n==0 else 1;u=eo((q+.03)/.16,3);E.draw(m,'sggold',tr(sg*(YX+(1-u)*.9+.012*q),.05,-.20)@ry(sg*-(.16+.04*math.sin(t*2)))@sc(YW/m.w,YH,.30),uBase=((1.,.66,.26),(.34,.60,1.),(.82,.85,.90))[k],uMetal=1.,uRough=.24,uP0=(.06,0,0,0),uP1=(.5/m.w,.6*(1-d),mix(-1.,1.4,pr(.05,.42,q)),0),uEmit=tuple(np.array(em)*.02),cast=False)
        m=ppl.person(E,f);M=ry(-sd*(1-eo(q/.16,3))*(.55 if k else 0.))@tr(-cx*h,-cy*h,0)@sc(h*(1+.03*kk))
        E.draw(m,'pplr',M,cast=False,cut=.5,uTi=ti,uCx=(-99.,99.),uTh=.03+.94*((E.si*.6180339887+.31)%1.),tex='pp_'+f,uWrap=tuple(em)+(.08+.20*kk,),uSw=(-.7+2.4*q,0,1/m.w,0),uFl=(.40 if t>=.5 else .30)*math.exp(-q*14),uGloss=.98,uAlpha=1.,uSpec=0.)
        return (.006,.004,.003)
    def __call__(s,E,t):
        if t<4:return s.emb(E,t)
        if t<6:return s.WAR(E,t-4)
        return s.back(E,t-6)
MATS['cloth2']=MATS['weave'].replace('*X.r','').replace('mix(1.,w.z,.85)','mix(1.,w.z,.75)')
YX,YW,YH=.755,.250,.62   # the year stands free on both sides of him
# quiet haze behind him: a soft pool of light and slow smoke
HAZE='''vec3 sky(vec3 d,vec2 v){vec2 p=(v-.5)*vec2(1.78,1.);float r=length(p*vec2(.82,1.)-vec2(0.,.06));vec2 q=p*1.7;float n=fbm(q+vec2(uT*.10,-uT*.07)+fbm(q*1.8-vec2(uT*.06,uT*.12))*1.1);vec3 c=uA.y<.5?vec3(.74,.345,.105):uA.y<1.5?vec3(.085,.215,.52):vec3(.34,.36,.40);return c*(.07+.93*exp(-r*r*3.8))*(.17+1.75*n*n)*(1.+uA.x*.8);}'''
# the photo as it is, plus a thin crisp edge light taken from the fine matte itself, from both sides and above
MATS['pplr']='''uniform vec4 uWrap,uSw;uniform float uFl,uTh;uniform vec3 uTi;uniform vec2 uCx;void mat_(inout Mat m){vec4 t=texture(uTex,U);if(t.a<uTh)discard;m.a=1.;vec3 n=normalize(N);float l=dot(n,normalize(vec3(uSw.x,.35,.8)));vec3 c=t.rgb*uGloss*(.80+.26*l+uFl);
 float e=0.;for(int i=1;i<5;i++){float w=.0015*float(i);e+=(3.-texture(uTex,U+vec2(-w*uSw.z,-w*.55)).a-texture(uTex,U+vec2(w*uSw.z,-w*.55)).a-texture(uTex,U+vec2(0.,-w)).a)*.25*(1.2-.22*float(i));}
 e=min(e,1.4);if(U.y<.02)e=0.;c+=uWrap.rgb*uWrap.w*e*(.35+.65*smoothstep(1.,.35,U.y));m.base=vec3(0);m.ao=0.;m.sheen=0.;m.rough=1.;m.emit=c*uTi;}'''
def post(a,t):
    if t<4:return srgb(tone(bloom(a,.05,.8)))
    if t<6:x=srgb(tone(bloom(a,.035,.92),.72)).clip(0,1);return x*.85+(x*x*(3-2*x))*.15    # no rays, no fire glow over the flag or the faces
    return srgb(tone(bloom(a,.07,.85),.70))
