from eng import *;import needle,glob
class Shot:
    """S1: macro along a needle, then through its eye. t local 0..4"""
    DUR=4.;N=40;ENV='dark'
    def __init__(s,E):
        s.nd=needle.build(E);E.env('dark');E.weave('canvas')
        a=np.linspace(0,1,260);p=np.array([keys(x,[(0,(15,1.6,4.5)),(.2,(12.4,.55,2.6)),(.36,(10.6,.12,1.0)),(.47,(9.47,0.02,.12)),(.53,(9.47,-.0,-.12)),(.66,(10.4,-.25,-1.1)),(.82,(12.5,-.9,-2.1)),(1,(16,-1.4,-2.6))],lambda x:x) for x in a])
        for _ in range(60):p[1:-1]=p[1:-1]*.5+(p[2:]+p[:-2])*.25
        k=np.argmin(np.abs(p[:,2]));p+=np.array([9.50-p[k,0],-p[k,1],0])*np.exp(-((a-a[k])/.12)**2)[:,None]
        s.th=Tube(E,260,18);s.th.set(p,.038);s.path=p
        rng=np.random.default_rng(1);nF=2600;q=[];ii=[];nn=[]
        for i in range(nF):  # flyaway fibres
            j=rng.integers(2,257);b=p[j];d=rng.normal(size=3);d/=np.linalg.norm(d);c=rng.normal(size=3)*.03;ln=rng.uniform(.012,.075);u=np.linspace(0,1,5)[:,None];cv=b+d*(.032+ln*u)+c*u*u+(p[j+1]-p[j-1])*rng.uniform(-1.5,1.5)*u;sd=nz(np.cross(d,rng.normal(size=3)))*.00042
            o=len(q)*10
            q.append(np.stack([cv-sd,cv+sd],1).reshape(-1,3));nn.append(np.tile(d,(10,1)))
            for m in range(4):ii+=[o+2*m,o+2*m+1,o+2*m+3,o+2*m,o+2*m+3,o+2*m+2]
        s.fb=Mesh(E,np.vstack(q),np.vstack(nn),ii);s.card=quad(E)
        # dust motes
        n=140;c=np.stack([rng.uniform(-1,13,n),rng.uniform(-1.6,1.6,n),rng.uniform(-3,2.0,n)],1);s.motes=[(c[i],rng.uniform(.004,.013)) for i in range(n)];s.q=quad(E)
        a=cv2.imread(S+'/tex/strip01.png')[:,:,::-1];E.tex('strip01',np.dstack([a,np.full(a.shape[:2],255,'u1')]),wrap=False)
        s.portal=None;s.lt=None;s.soft=0.;s.apk=1.
        E.progs.pop(('portal',False,False,''),None)
    def cam(s,t):
        x=keys(t,[(0,-.55),(2.45,8.75)],lambda u:u*u*(3-2*u)*.55+u*.45)
        a=eio(pr(1.9,3.35,t),2.6);eye0=np.array([x-.35+.3*pr(0,2.3,t),.62-.42*pr(0,2.3,t),2.5-1.15*eio(pr(0.,2.3,t),1.6)]);tg0=np.array([x+.28,0,0.])
        z=keys(t,[(2.3,1.5),(3.3,.85,eio),(4.,-.42,lambda u:u**2.4)]);eye1=np.array([9.17,0.,z]);tg1=np.array([9.17,0,z-1.])
        d0=nz(tg0-eye0);d1=nz(tg1-eye1);d=nz(mix(d0,d1,a));e=mix(eye0,eye1,a);return e,e+d,a
    def film(s,t):
        """print in the middle of the frame: whips on with the beat (.55, 1.05, 1.55), drifts in between, leaves when the eye comes"""
        return -1.6+2.45*eo((t-.42)/.30,3.2)+1.5*eio(pr(.96,1.20,t),2.6)+1.5*eio(pr(1.46,1.70,t),2.6)+2.9*ei(pr(1.88,2.20,t),2.0)+.22*(t-.5)
    def __call__(s,E,t):
        E.defaults();e,g,a=s.cam(t);z=e[2]
        sw=eio(pr(.15,2.6,t),1.5);lt=t if s.lt is None else s.lt
        E.u.update(uKeyPos=(e[0]+mix(-3.5,1.2,sw)+1,3.2,-1.6),uKeyCol=tuple(np.array([4.2,4.,3.8])*ss(0.1,1.2,lt)),uAmb=ss(.0,1.3,lt)*1.15,uSky=.25)
        E.keyc=(e[0]+.3,0,0);E.keyr=1.6;E.keysize=.5
        E.cam(e,g,fov=keys(t,[(0,24),(2.3,30),(3.5,34)]),focus=max(.12,mix(np.linalg.norm(e-np.array([e[0]+.3,0,0.]))+.0,max(z,.2),a)),ap=.030*s.apk*(1-.55*a)*(1 if z>.25 else max(0,z/.25)),near=.006,far=60,roll=mix(-.10,0,a))
        am=ss(.40,.50,lt)*ss(2.24,2.12,lt) if s.lt is None else 0.   # the clothes glide by as reflections in the steel
        if am>0:
            fw=2*math.tan(math.radians(E.c['fov'])/2)*np.linalg.norm(e-np.array([e[0]+.3,0,0]))*E.W/E.H;f_=nz(g-e);r_=nz(np.cross(f_,(0,1,0)));up=np.cross(r_,f_);E.u['uKeyCol']=tuple(np.array(E.u['uKeyCol'])*(1-.72*am))
            E.draw(s.nd,'steelr',tex='strip01',uBase=(.80,.80,.82),uRough=.23,uMetal=1.,uP0=(e[0]+f_[0]*e[2]/max(1e-3,-f_[2]),fw,am,s.film(t)),uP1=(*up,0.))
        else:E.draw(s.nd,'steel',uBase=(.80,.80,.82),uRough=.23,uMetal=1.)
        E.draw(s.th,'thread',uBase=ORANGE,uRough=.75,uSheen=.6,uP0=(3,9.,90,0))
        E.draw(s.fb,'plain',uBase=tuple(np.array(ORANGE)*.9),uSheen=.5,uEmit=tuple(np.array(ORANGE)*.03),cast=False)
        f=nz(g-e);r=nz(np.cross(f,(0,1,0)));u=np.cross(r,f);B=np.eye(4);B[:3,0]=r;B[:3,1]=u;B[:3,2]=-f
        for i,(c,sz) in enumerate(s.motes):
            p=c+np.array([math.sin(t*.4+i)*.12,t*.05+math.cos(t*.3+i*2)*.08,0]);p[1]=(p[1]+1.6)%3.2-1.6
            d=np.dot(p-e,f)
            if d>.15 and abs(p[0]-e[0])<2.6:   # out of focus: one soft disc as wide as the gaps between the lens samples
                fd=E.c['focus'];rb=4.4*E.c['ap']*abs(d-fd)/fd/math.sqrt(getattr(s,'Nn',22));s2=math.hypot(sz,2*rb);E.draw(s.q,'mote',tr(*p)@B@sc(s2),blend=True,add=True,cast=False,uEmit=tuple(np.array([1.,.75,.5])*.55*ss(.5,1.5,t)*(1-a*.6)*(sz/s2)**1.7),uSpec=0.)
        if 'S2in' in E.texs and t>1.6:
            zc=-1.35;h=2*math.tan(math.radians(34)/2)*(-.42-zc);E.u['uFade']=ss(3.72,3.35,t);E.u['uOv']=getattr(E,'ov',1.);E.draw(s.card,'portal',tr(9.17,0,zc)@sc(3*h*E.W/E.H,3*h,1),tex='S2in',cast=False,uSpec=0.,uEmit=(1,1,1),uP0=(needle.HX0,needle.HX1,needle.HR+.02,0))
        return (.0015,.0015,.002)
MATS['steelr']=needle.MATS['steel'].rstrip()[:-1]+'''vec3 vd=normalize(uCam-P);float y=dot(normalize(N),uP1.xyz);float u=(P.x-uP0.x)/uP0.y+.5;float v=.5-.56*y;float w=smoothstep(.93,.62,abs(y));float q=uP0.w+(u-.5)*2.6;vec3 c=q>0.&&q<5.?textureLod(uTex,vec2(q/5.,clamp(v,.0,1.)),1.2).rgb:vec3(0.);m.emit=c*w*uP0.z*1.30*(.35+.65*max(0.,dot(N,vd)));m.base*=1.-.55*uP0.z*w;}'''
MATS['mote']='void mat_(inout Mat m){float d=length(U-.5)*2.;m.base=vec3(0);m.a=1.;m.ao=0.;m.emit=uEmit*smoothstep(1.,.2,d);if(d>1.)m.a=0.;}'
MATS['portal']='''uniform float uFade,uOv;
void mat_(inout Mat m){vec3 d=P-uCam;float k=-uCam.z/d.z;vec3 h=uCam+d*k;float dx=h.x-clamp(h.x,uP0.x,uP0.y);if(uCam.z>0.&&length(vec2(dx,h.y))>uP0.z)discard;m.base=vec3(0);m.sheen=0.;m.ao=0.;vec2 q=(U-.5)*3.,o=max(abs(q)-.5*uOv,0.);m.emit=texture(uTex,clamp(q/uOv+.5,.001,.999)).rgb*mix(1.,exp(-dot(o,o)*9.),uFade);}'''
def post(a,t):return srgb(tone(bloom(a,.16,.75)))

def pre(E):
    f=S+'/feed/s02over.png';E.ov=2.
    if os.path.exists(f):a=cv2.imread(f)[:,:,::-1];b=np.empty(a.shape[:2]+(4,),'u1');b[...,:3]=a;b[...,3]=255;E.tex('S2in',b,wrap=False)
