from type3d import *
from s05 import printtex
from fix36_arm import grow
# ---- A: Dragon Touch. B: Stay focused (the focus pull is the animation)
def hands(E):
    """cut the claw and the hand out of the print as separate layers"""
    a=cv2.imread(S+'/sr/out/dragon.png').astype('f4')/255;h,w=a.shape[:2];s=cv2.resize(a,(w//8,h//8),interpolation=cv2.INTER_AREA)
    K=cv2.getStructuringElement(cv2.MORPH_ELLIPSE,(61,61));bg=cv2.GaussianBlur(cv2.dilate(s,K),(0,0),20);bg=cv2.resize(bg,(w,h));r=np.clip(a/bg,0,1.02);d=np.clip(1-r.min(2),0,1);al=np.clip((d-.13)/.20,0,1);al=al*al*(3-2*al)
    def poly(p):m=np.zeros((h,w),'u1');cv2.fillPoly(m,[(np.array(p)*[w/378,h/420]).astype('i4')],255);return cv2.GaussianBlur(m,(0,0),2)/255.
    claw=poly([(12,14),(75,20),(130,70),(172,108),(196,150),(188,163),(174,150),(150,140),(136,140),(120,150),(114,160),(122,184),(134,205),(128,214),(80,205),(20,90)])
    hand=poly([(192,178),(205,180),(245,225),(300,320),(312,408),(262,408),(150,300),(145,255),(190,226),(222,226)])
    out={}
    for n,m,tip in(('claw',claw,(184,156)),('hand',hand,(196,181))):
        A=al*m;nb,lab,st,_=cv2.connectedComponentsWithStats((A>.4).astype('u1'));keep=np.isin(lab,[i for i in range(1,nb) if st[i,4]>1500]);A=A*cv2.GaussianBlur(cv2.dilate(keep.astype('f4'),np.ones((9,9))),(0,0),2)
        c=np.clip((r-(1-A[...,None]))/np.maximum(A[...,None],.05),0,1);ys,xs=np.where(A>.3);y0,y1,x0,x1=ys.min()-8,ys.max()+8,xs.min()-8,xs.max()+8;y0,x0=max(0,y0),max(0,x0)
        t=(np.dstack([c[...,::-1],A])[y0:y1,x0:x1]*255).astype('u1');cv2.imwrite(f'{T}/l_{n}.png',cv2.cvtColor(t,cv2.COLOR_RGBA2BGRA));out[n]=(t,((tip[0]*w/378-x0)/(h),(tip[1]*h/420-y0)/(h),t.shape[1]/h,t.shape[0]/h))
    return out
INK='''void mat_(inout Mat m){vec4 t=texture(uTex,U);m.a=t.a*uAlpha;m.base=vec3(0);m.ao=0.;m.sheen=0.;m.emit=mix(t.rgb*t.rgb*1.05+.004,uP1.rgb,uP1.a);}''';MATS['ink']=INK
MATS['ink6']='''void mat_(inout Mat m){vec4 t=texture(uTex,U);m.a=t.a*uAlpha;m.base=vec3(0);m.ao=0.;m.sheen=0.;vec3 c=mix(t.rgb*t.rgb*1.05+.004,uP1.rgb,uP1.a);
float z=length(uCam.xyz),r=length(P.xy)*z/(z-P.z),k=smoothstep(.012,-.012,r-uP0.x);float g=smoothstep(uP0.z,uP0.w,dot(t.rgb,vec3(.3,.5,.2)));vec3 d=mix(c,vec3(pow(.97*(1.-g),2.)),uP0.y);d=mix(d,vec3(.93),uP1.a);m.emit=mix(c,d,k);}'''
MATS['line6']='''void mat_(inout Mat m){float s=vn(U*vec2(8.,420.))*.6+vn(U*vec2(23.,1300.))*.4;m.rough=uRough*(.75+.5*s);m.n=normalize(m.n+(s-.5)*uP0.x*vec3(0,1,0)*(1.-K*.7));
float v=clamp((P.y-uP0.y)/uP0.z,0.,1.),f=smoothstep(.80,.97,m.n.z);float g=mix(.30,1.25,smoothstep(.0,.95,v))+.42*smoothstep(.055,.0,abs(v-.46));float sw=exp(-pow((P.x+P.y*.45-uP0.w)/.13,2.));m.emit=f*(uP1.rgb*g*(.86+.28*s)+sw*mix(uP1.rgb*3.,vec3(uP1.r)*1.1,.35));}'''
BENDQ='void deform(inout vec3 q,inout vec3 m){float k=max(0.,length(q.xy)*uBend.y);float a=uBend.x*(1.-exp(-k*1.6))+uBend.z*sin(k*5.+uTime*7.)*.03;float c=cos(a),s=sin(a);q.xy=mat2(c,s,-s,c)*q.xy;}'
BURST='''vec3 sky(vec3 d,vec2 v){vec2 p=(v-.5-uB.zw)*vec2(1.7778,1.);float r=length(p),a=atan(p.y,p.x);vec3 cream=vec3(.879,.823,.701),or=vec3(1.,.089,.007);
float ray=smoothstep(-.08,.08,sin(a*14.+uT*1.3+sin(r*5.-uT*3.)*.18));float sun=uA.x;vec3 c=cream;
float g=42.;vec2 q=mat2(.866,.5,-.5,.866)*p*g;vec2 f=fract(q)-.5;float tone=clamp(uA.y*(1.15-r*1.25)+ray*.16*uA.z,0.,1.);float dt=smoothstep(.05,-.05,length(f)-tone*.74);c=mix(c,vec3(.95,.52,.30),dt*uA.y*.55);
c=mix(c,or,smoothstep(.004,-.004,r-sun));for(int i=0;i<3;i++){float R=sun+.05+.055*float(i)+uB.x*.02*float(i);c=mix(c,or,smoothstep(.006,.002,abs(r-R)-.004+.001*float(i))*step(.01,sun));}return c;}'''
class Shot:
    DUR=4.;N=30;ENV='dark';SHUT=.5;CUTS=[2.,3.]
    SHADOWS=False
    def n(s,t):
        import panjab;s.SHUT=panjab.shut(t-2.) if t>=2. else .5;return panjab.npass(t-2.) if t>=2. else 30
    def __init__(s,E):
        h=hands(E);s.i={}
        for n in h:
            t,(tx,ty,w,hh)=h[n]
            if n=='claw':H_=t.shape[0]/hh;t,a_,b_=grow(t);tx+=a_/H_;ty+=b_/H_;w,hh=t.shape[1]/H_,t.shape[0]/H_
            E.tex('l_'+n,t,wrap=False);X,Y,q=grid(40,40,1,1);p=np.stack([(X+.5)*w-tx,(Y+.5)*hh-(hh-ty),0*X],-1).reshape(-1,3);uv=np.stack([X+.5,.5-Y],-1).reshape(-1,2);s.i[n]=Mesh(E,p,np.tile([0,0,1.],(len(p),1)),q,uv)
        s.sf=sk.Surf(960,540);s.full=quad(E);E.env('dark');E.env('hot')
        import panjab;s.pj=panjab.Panjab(E)
        rng=np.random.default_rng(3);s.b=[(rng.uniform(-6,6),rng.uniform(-2.6,2.6),rng.uniform(-13,1.6),rng.uniform(.4,1.),rng.integers(0,3)) for _ in range(150)]
    def arcs(s,E,t,gap,after):
        c=s.sf.c;c.clear(0);k=int(t*20);rng=np.random.default_rng(k);W,H=960,540
        def bolt(a,b,w,dep=0,am=.16):
            n=33;p=np.linspace(0,1,n)[:,None];q=np.array(a)*(1-p)+np.array(b)*p;L=np.linalg.norm(np.subtract(b,a));pr_=np.array([-(b[1]-a[1]),b[0]-a[0]])/(L+1e-6);o=np.zeros(n);st=32;A_=L*am
            while st>1:
                for m in range(st//2,n,st):o[m]=(o[m-st//2]+o[m+st//2])/2+rng.normal()*A_
                st//=2;A_*=.56
            q=q+pr_*o[:,None]
            pa=skia.Path();pa.moveTo(*q[0]);[pa.lineTo(*z) for z in q[1:]];c.drawPath(pa,sk.P(BLACK,1,stroke=w))
            if dep<2:
                for j in rng.choice(np.arange(4,n-4),2,replace=False):v=np.subtract(b,a)/L;th=rng.choice([-1,1])*rng.uniform(.4,.9);v=np.array([v[0]*math.cos(th)-v[1]*math.sin(th),v[0]*math.sin(th)+v[1]*math.cos(th)]);bolt(q[j],q[j]+v*L*rng.uniform(.18,.4),w*.5,dep+1)
        C=(W/2,H/2)
        if not after:
            A_,B_=gap
            for _ in range(4):bolt(A_,B_,rng.uniform(1.2,3.6),am=.13)
        else:
            for i in range(11):a=rng.uniform(0,6.28);R=after*W*.62;bolt((C[0]+math.cos(a)*10,C[1]+math.sin(a)*10),(C[0]+math.cos(a)*R,C[1]+math.sin(a)*R),rng.uniform(1.5,5),am=.07)
        E.tex('arc',sk.straight(s.sf.np()),mip=False,wrap=False)
    def dragon(s,E,t):
        E.defaults();E.env('dark')
        T0=t;af=pr(1.5,2.,t);cr=keys(t,[(0,1.5),(.34,.62,lambda u:eo(u,3)),(1.05,.40),(1.44,.12,lambda u:u**1.6),(1.5,0,lambda u:u)]);hr=keys(t,[(.42,1.7),(.80,.52,lambda u:eo(u,3)),(1.05,.40),(1.44,.12,lambda u:u**1.6),(1.5,0,lambda u:u)])
        rec=.10*math.sin(min(1,(t-1.5)/.12)*math.pi/2)*math.exp(-(t-1.5)*3) if t>1.5 else 0;tb=.012*ss(.4,1.4,t)*(1-af);nz1=lambda k:noise1(t*17,k)
        z=keys(t,[(0,2.9),(.35,2.62,lambda u:eo(u,3)),(1.5,2.05,lambda u:u*u),(1.62,2.45,lambda u:eo(u,3)),(2.,2.6)]);ro=mix(-.10,.06,t/1.5) if t<1.5 else .06+.12*eo((t-1.5)/.5)
        sh_=.03*math.exp(-(t-1.5)*8) if t>1.5 else .012*math.exp(-(t-.34)*14) if t>.34 else 0;E.cam((sh_*math.sin(t*131),sh_*math.cos(t*113),z),(0,0,0),fov=36,roll=ro,focus=z,ap=0.)
        E.under=sky(E,'burst',BURST,t,A=(.30*spring(t-.05,1.6,6.)*(1+.05*math.sin(t*9))*(2.6/z),ss(.0,.5,t),1,0),B=(t*2,0,0,0))
        cg=(-cr*.80+-rec,cr*.60+rec*.6);hg=(hr*.72+rec,-hr*.70-rec*.6)
        qf=E.ft-1.5;rw=(eo(qf/.42,2.2)*1.15-.11*(1-1.6*qf))*2*z*math.tan(math.radians(18)) if qf>0 else -9.
        for n,g,rt,sd in(('claw',cg,.05*math.sin(t*2.2)-.10*(cr-.3),1),('hand',hg,-.05*math.sin(t*2.)+.10*(hr-.3),2)):
            u=dict(uBend=(.10*math.sin(t*5.+sd)-.20*(1-ss(0.2,.7,t-.4*(sd-1))),.8,1.,0),uTime=t);P=(g[0]+nz1(sd)*tb,g[1]+nz1(sd+5)*tb)
            for off,cq,zz in((.045,(.007,.392,.462,1),-.18),(-.0,(1.,.089,.007,1),-.10),(0,(0,0,0,0),0)):
                if n=='hand' and zz==-.10:cq=(.020,.007,.006,1)
                E.draw(s.i[n],'ink6',tr(P[0]+(.030 if off else -.022 if zz else 0),P[1]-(.030 if off else -.016 if zz else 0),zz)@rz(rt)@sc(2.15),deform=BENDQ,blend=True,cast=False,tex='l_'+n,uP1=cq,uP0=(rw,float(n=='hand'),.10,.52),uSpec=0.,**u)
        g=(cr+hr)*.5
        pp=lambda p:(480+(p[0]*math.cos(ro)+p[1]*math.sin(ro))/(z*math.tan(math.radians(18)))*270,270-(-p[0]*math.sin(ro)+p[1]*math.cos(ro))/(z*math.tan(math.radians(18)))*270)
        if E.si==0 and t>.9:s.arcs(E,E.ft,(pp(cg),pp(hg)),pr(1.5,1.72,E.ft))
        if t>.95 :hh=2*z*math.tan(math.radians(18));E.draw(s.full,'ink',tr(0,0,.02)@rz(ro)@sc(hh*E.W/E.H,hh,1),blend=True,cast=False,tex='arc',uSpec=0.,uAlpha=1.-.75*pr(1.75,2.,t))
        return CREAM
    def focus(s,E,t):  # t 0..2
        E.defaults();E.env('dark');zs=[0,-2.2,-4.6,-7.2];pos=[(-.10,.05),(.95,.35),(-1.0,-.42),(.72,.10)]
        cz=keys(t,[(0,2.35),(.25,1.9),(.5,-.2),(.75,-2.6),(1.,-4.4),(1.06,-2.2,lambda u:eo(u,2)),(2.,-2.9,lambda u:u)],lambda u:eio(u,2.2)) if t<1. else 0
        if t<1.:
            i=min(3,int(t/.25+.12));f0=zs[max(0,i-1)];u=eio(pr(i*.25-.09,i*.25+.02,t),2.5);fz_=mix(f0,zs[i],u) if i else 0.;x=keys(t,[(j*.25+.03,pos[j][0]) for j in range(4)]);y=keys(t,[(j*.25+.03,pos[j][1]) for j in range(4)]);cz=keys(t,[(0,2.2),(.20,1.75),(.27,-.1),(.45,-.55),(.52,-2.5),(.70,-2.95),(.77,-5.1),(1.,-5.7)],lambda u:eio(u,1.8))
            E.cam((x*.8+.12*math.sin(t*5),y*.8+.06,cz),(x,y,cz-3),fov=40,focus=max(.4,cz-fz_),ap=.16,roll=.10*math.sin(t*7),near=.05)
            for j,(m,X,w,ch) in enumerate(s.stay):E.draw(m,'chrome',tr(pos[j][0],pos[j][1],zs[j])@ry(.32*math.sin(t*3+j))@sc(1.05),uBase=(.88,.89,.93),uMetal=1.,uRough=.15,uP0=(.05,0,0,0))
            fz=fz_;foc=max(.4,cz-fz_)
        else:
            q=t-1.;a=mix(.40,-.15,expo(q*1.25));R=mix(5.3,4.42,expo(q*2.2))-.30*q-.75*ei(pr(.84,1.,q),3);k=sum(math.exp(-(q-b)*12) for b in(0,.5) if q>=b);foc=mix(2.8,R-.10,eo(q/.10,3))
            e=np.array([math.sin(a)*R,.20+.2*math.sin(q*2),math.cos(a)*R]);e+=np.array([math.sin(t*91),math.cos(t*83),0])*.02*k;E.cam(e,(-.10,.04,0),fov=34,focus=foc,ap=.055,roll=-.07+.10*q,near=.05)
            for j,(m,X,w,ch) in enumerate(s.stay):
                u=eo(pr(-.05+j*.012,.07+j*.012,q),3);E.draw(m,'line6',tr(X*.70,.60+.010*math.sin(t*6+j),mix(-1.6,-.10,u))@ry(.12*math.sin(t*3+j))@sc(.80,.80,.70),uBase=(.90,.91,.95),uMetal=1.,uRough=.16,uP0=(.05,.32,.60,mix(-3.2,3.4,pr(.08,.62,q))),uP1=(.055,.058,.068,0))
            for j,(m,X,w,ch) in enumerate(s.foc):
                h=j*.008;u=eo(pr(h-.07,h+.055,q),3);z=mix(2.4,0,u);E.draw(m,'line6',np.array([[1,.16,0,0],[0,1,0,0],[0,0,1,0],[0,0,0,1.]])@tr(X*.47,-.40,z)@rx(.8*(1-u))@sc(.47,.60,.55),uBase=(1.,.030,.022),uMetal=.9,uRough=.25,uP0=(.05,-.62,.46,mix(-3.2,3.4,pr(.14,.68,q))),uP1=(.27,.0045,.0030,0),uAmb=2.)
            fz=0
        c=s_=None;e=E.c['eye'];f=nz(E.c['tgt']-e);r=nz(np.cross(f,(0,1,0)));u=np.cross(r,f);B=np.eye(4);B[:3,0]=r;B[:3,1]=u;B[:3,2]=-f;ap=E.c['ap'];fd=E.c['focus'];COL=[(1.,.95,.9),(1.,.10,.03),(1.,.45,.10)]
        for i,(x,y,z,b,k) in enumerate(s.b):
            p=np.array([x+.2*math.sin(t+i),y+.15*math.sin(t*.8+i*2),z]);d=np.dot(p-e,f)
            if d<.35 or (t>=1. and z>-.5):continue
            co=ap*abs(d-fd)/fd;R=max(.010,co*.9);E.draw(s.full,'bok',tr(*p)@B@sc(2*R),blend=True,add=True,cast=False,uSpec=0.,uEmit=tuple(np.array(COL[k])*b*min(2.5,.0009/(R*R)+.05)*pr(.35,.9,d)))
        E.u.update(uKeyPos=e+np.array([-2,3,1.]),uKeyCol=(2.6,2.6,2.7),uAmb=1.15);E.keyc=tuple(e+f*3)
        return (.0035,.003,.0035)
    def __call__(s,E,t):
        s.SHADOWS=t>=2.
        return s.dragon(E,t) if t<2. else s.pj(E,t-2.)
def post(a,t):
    if t>=2.:
        import panjab;return panjab.post(a,t-2.)
    a=srgb(tone(bloom(a,.03,1.),.85))
    if t>1.5:
        h,w=a.shape[:2];q=t-1.5;y,x=np.mgrid[0:h,0:w].astype('f4');dx,dy=(x-w/2)/h,(y-h/2)/h;r=np.sqrt(dx*dx+dy*dy)+1e-6;R=eo(q/.42,2.2)*1.15;ring=np.exp(-((r-R)/.07)**2)*.11*(1-q*1.6);a=cv2.remap(a,x-dx/r*ring*h,y-dy/r*ring*h,cv2.INTER_LINEAR,borderMode=cv2.BORDER_REFLECT)
        L=a@np.array([.3,.5,.2],'f4');inv=np.clip((.84-L)/.80,0,1)[...,None];sat=np.clip((a[...,:1]-a[...,2:3])*1.3,0,1);C=np.array([.052,.044,.04])*(1-inv)+np.array([1.,.94,.82])*inv;C=C*(1-sat)+np.array([1.,.33,.08])*sat*(.25+.95*(a.max(2,keepdims=True)))
        k=np.clip((R-r)/.012+.5,0,1)[...,None];a=a*(1-k)+C*k;e=np.exp(-((r-R)/.018)**2)[...,None]*(1-q*1.7);a=a+e*np.array([1.,.8,.55])*1.1
        gl=np.exp(-(r/(.10+q*.9))**2)[...,None]*math.exp(-q*7)*1.6;a=a+gl
    return np.clip(a,0,1)
