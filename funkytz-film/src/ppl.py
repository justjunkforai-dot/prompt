"""real customers from the brand's own product photos as 2.5D cut-outs: photo untouched, gentle relief so the lens can move round them, soft edge light from the set"""
from tee import *
CUT=S+'/assets/ppl/cut/'
MATS['ppl']='''uniform vec4 uWrap,uSw;uniform float uFl,uTh;uniform vec3 uTi;uniform vec2 uCx;void mat_(inout Mat m){if(P.x<uCx.x||P.x>uCx.y)discard;vec4 t=texture(uTex,U);if(t.a<uTh)discard;m.a=1.;vec3 n=normalize(N);float l=dot(n,normalize(vec3(uSw.x,.35,.8)));vec3 c=t.rgb*(uGloss>0.?uGloss:1.)*(.80+.26*l+uFl);
 float e=smoothstep(.98,.25,X.r);c+=uWrap.rgb*e*uWrap.w*.34*(.30+.70*smoothstep(-.2,.7,n.y+.3*n.x));c*=mix(1.,.72,smoothstep(.16,0.,U.y<.5?1.:1.-U.y)*uSw.y);
 m.base=vec3(0);m.ao=0.;m.sheen=0.;m.rough=1.;m.emit=c*uTi;}'''
# a moving picture printed on somebody's back: flat sheet at first, then it sits on the cloth and takes its light
MATS['pvid']='''void mat_(inout Mat m){vec4 t=texture(uTex,U);m.a=1.;m.base=vec3(0);m.ao=0.;m.sheen=0.;m.rough=1.;m.emit=t.rgb*mix(1.,X.r,uP1.w)*uP1.x;}'''
FLATP='void deform(inout vec3 q,inout vec3 m){vec2 o=max(abs(q.xy-uBend.xy)-vec2(.150,.0844),0.);q.z=mix(q.z,uBend.z-.004,uBend.w*exp(-dot(o,o)*420.));}'
FLATV='void deform(inout vec3 q,inout vec3 m){vec2 c=vec2(u.x-.5,(.5-u.y)*.5625)*.300;q=mix(q,vec3(uBend.xy+c,uBend.z),uBend.w);}'
_pp={}
# collar line (share of photo height): above it the photo keeps its own pixels, only cloth and prints use the sharpened copy
COL={'human-after-all_0':.31,'king-stay-focused_0':.24,'saragarhi-1897_0':.20,'dealer_0':.24,'balance_0':.27,'too-cute-panda_0':.33,'dragon-touch-tee_0':.27,'heart-mini-pink_0':.33,'too-cute-panda_1':.29,'saragarhi-1897_2':.04,'saragarhi-1897_4':.21}
# photos shot against a plain wall: its light is taken back out of half-transparent hair
PLAIN_BG={'heart-mini-pink_1':None,'heart-mini-pink_0':None}
def cutimg(f):
    """RGBA of one person: enlarged photo if there is one, edge colours pulled from inside so no old background shows"""
    p=CUT+f+'_s.png';a=cv2.imread(CUT+f+'_c.png')
    if os.path.exists(p) and f in COL:
        s=cv2.imread(p);H,W=s.shape[:2];l=cv2.resize(a,(W,H),interpolation=cv2.INTER_LANCZOS4).astype('f4');l+=.35*(l-cv2.GaussianBlur(l,(0,0),1.6));k=np.clip((np.arange(H)/H-COL[f])/.03+.5,0,1)[:,None,None];a=(l*(1-k)+s*k).clip(0,255).astype('u1')
    elif max(a.shape[:2])<1100:l=cv2.resize(a,None,fx=2,fy=2,interpolation=cv2.INTER_LANCZOS4).astype('f4');a=(l+.35*(l-cv2.GaussianBlur(l,(0,0),1.6))).clip(0,255).astype('u1')
    q=CUT+f+'_f.png';m=cv2.imread(q if os.path.exists(q) else CUT+f+'_i.png',0).astype('f4')/255.
    k=2200/max(a.shape[:2])
    if k<1:a=cv2.resize(a,None,fx=k,fy=k,interpolation=cv2.INTER_AREA)
    h,w=a.shape[:2];m=cv2.resize(m,(w,h),interpolation=cv2.INTER_CUBIC).clip(0,1);r=max(1.,h/900.)
    m=np.clip((m-.12)/.80,0,1);solid=(m>.93).astype('f4')
    if f in PLAIN_BG:
        B_=np.median(a[:int(h*.3),:int(w*.12)].reshape(-1,3),0).astype('f4');q=np.clip(m,.12,1)[...,None];hr=np.clip((.42-np.arange(h)/h)/.05,0,1)[:,None,None];c=np.clip((a.astype('f4')-(1-q)*B_)/q,0,255);dk=np.clip((c.max(2,keepdims=True)-60)/60,0,1)*np.clip((.985-m)/.1,0,1)[...,None];c=c*(1-dk)+np.array([26,20,20.],'f4')*dk;a=(a*(1-hr)+c*hr).clip(0,255).astype('u1')
    A=a.astype('f4');n=np.zeros_like(A);d=np.zeros((h,w),'f4')
    for s in(2*r,5*r,12*r,30*r):  # colour of the nearest fully-inside pixels
        g=cv2.GaussianBlur(solid,(0,0),s);c=cv2.GaussianBlur(A*solid[...,None],(0,0),s)/np.maximum(g,1e-4)[...,None];z=(d<.02)&(g>.02);n[z]=c[z];d[z]=g[z]
    e=np.clip((1-m)*1.6,0,1)[...,None]*(d>0)[...,None];A=A*(1-e*.85)+n*e*.85
    o=np.empty((h,w,4),'u1');o[...,:3]=A.clip(0,255)[:,:,::-1];o[...,3]=(m*255);b=int(3*r);o[:2,:,3]=o[:2,:,3];o[-b:,:,3]=0;return o
def person(E,f,relief=.055,nx=72):
    """mesh one unit high, centred; .w is its width; alpha box in .box (x0,y0,x1,y1 in units)"""
    if f in _pp and _pp[f][0] is E:return _pp[f][1]
    c=T+f'/ppl_{f}.npz'
    if os.path.exists(c) and os.path.getmtime(c)>max([os.path.getmtime(q) for q in(CUT+f+'_s.png',CUT+f+'_f.png',CUT+f+'_i.png') if os.path.exists(q)]+[os.path.getmtime(S+'/bl/ppl.py') if os.environ.get('PPLNEW') else 0]):a=np.load(c)['a']
    else:a=cutimg(f);np.savez(c,a=a)
    E.tex('pp_'+f,a,wrap=False);h,w=a.shape[:2];asp=w/h;ny=int(nx/asp*1.0);k=400/h;m=cv2.resize(a[...,3].astype('f4')/255.,(int(w*k),400),interpolation=cv2.INTER_AREA)
    pad=cv2.copyMakeBorder((m>.5).astype('u1'),0,60,0,0,cv2.BORDER_REPLICATE);d=cv2.distanceTransform(pad,cv2.DIST_L2,5)[:400];R=62.;u=np.clip(d/R,0,1);z=np.sqrt(1-(1-u)**2);lum=cv2.resize(cv2.cvtColor(a[...,:3],cv2.COLOR_RGB2GRAY).astype('f4')/255.,(m.shape[1],400),interpolation=cv2.INTER_AREA);z=cv2.GaussianBlur(z.astype('f4'),(0,0),7)
    X_,Y_,I=grid(nx,ny,asp,1.);px=((X_/asp+.5)*(m.shape[1]-1)).astype('f4');py=((.5-Y_)*399).astype('f4');Z=cv2.remap(z,px,py,cv2.INTER_LINEAR)*relief;D=cv2.remap(cv2.GaussianBlur(np.clip(d/7.,0,1),(0,0),1.2),px,py,cv2.INTER_LINEAR)
    gy,gx=np.gradient(Z);dx=asp/(nx-1);dy=1./(ny-1);N=np.stack([-gx/dx,-gy/dy,np.ones_like(Z)],-1).reshape(-1,3);N/=np.linalg.norm(N,axis=1,keepdims=True)
    M=Mesh(E,np.stack([X_,Y_,Z],-1).reshape(-1,3),N,I,np.stack([X_/asp+.5,.5-Y_],-1).reshape(-1,2),ext=np.stack([D,D,D,D],-1).reshape(-1,4));M.w=asp;M.zf=(z*relief,asp);M.lum=lum;M.mk=m
    ys,xs=np.where(m>.5);M.box=(xs.min()/400-asp/2,.5-ys.max()/400,xs.max()/400-asp/2,.5-ys.min()/400);_pp[f]=(E,M);return M
def put(E,f,M,wrap=ORANGE,sw=-.6,fl=0.,gain=.95,wr=.22,cast=True,foot=0.,tint=(1,1,1),clip=(-99.,99.),deform='',**u):
    m=person(E,f);E.draw(m,'ppl',M,cast=cast,cut=.5,deform=deform,uTi=tint,uCx=clip,uTh=.03+.94*((E.si*.6180339887+.31)%1.),tex='pp_'+f,uWrap=tuple(np.array(wrap)[:3])+(wr,),uSw=(sw,foot,0,0),uFl=fl,uGloss=gain,uAlpha=1.,uSpec=0.,**u)

def patch(E,f,cx,cy,pw,nx=128,ny=72):
    '''mesh for a 16:9 print pw wide at (cx,cy) on somebody's back: follows the relief, edges bend with the folds, .r = light on the cloth'''
    k=('patch',f,cx,cy,pw)
    if k in _pp and _pp[k][0] is E:return _pp[k][1]
    m=person(E,f);Z,asp=m.zf;H,W=Z.shape;X_,Y_,I=grid(nx,ny,pw,pw*9/16.);u=X_/pw+.5;v=.5-Y_/(pw*9/16.);x=X_+cx;y=Y_+cy;px=((x/asp+.5)*(W-1)).astype('f4');py=((.5-y)*(H-1)).astype('f4')
    L=cv2.GaussianBlur(m.lum,(0,0),2.2);B=cv2.GaussianBlur(m.lum,(0,0),34);R_=(L+.05)/(B+.05);gy,gx=np.gradient(cv2.GaussianBlur(m.lum,(0,0),4.)/(B+.05));s=lambda a:cv2.remap(a.astype('f4'),px,py,cv2.INTER_LINEAR)
    x=x+np.clip(s(gx)*.05,-.004,.004);y=y-np.clip(s(gy)*.05,-.004,.004);z=s(Z)+.0025;q=np.clip(1+(s(R_)-1)*2.3,.58,1.22);_pp[k]=(E,Mesh(E,np.stack([x,y,z],-1).reshape(-1,3),np.tile([0,0,1.],(x.size,1)),I,np.stack([u,v],-1).reshape(-1,2),ext=np.stack([q]*4,-1).reshape(-1,4)));_pp[k][1].zc=float(np.median(z));return _pp[k][1]

# ---------- who wears the funk? everybody. (4 s, one look a beat)
def L(c):return tuple(np.array(c)*.66)
SOLO=[(0.,'dragon-touch-tee_0','WHO',ORANGE,BLACK,1,1.06,.40,-.040),(.5,'boba-tea-tee_2','WEARS',TEAL,CREAM,-1,1.00,.52,-.015),(1.,'panjab-map-premium-tee_0','THE',GOLD,MAROON,1,1.16,.38,-.05),(1.5,'heart-mini-pink_0','FUNK?',PINK,BLACK,-1,1.06,.50,-.040)]
FAST=[(2.,'dealer_3','DEALER ',MAROON,PINK),(2.25,'too-cute-panda_1','CUTE ',ORANGE,CREAM),(2.5,'human-after-all_1','HUMAN ',GOLD,BLACK),(2.75,'team-your-logo','YOUR LOGO ',TEAL,BLACK)]
#       photo  x  z  height  bottom-lift  delay
CROWD=[('team-your-logo',0.,-.34,1.20,-.10,.07),('heart-mini-pink_0',-1.12,-.18,1.04,-.02,.10),('dealer_3',1.13,-.18,1.06,-.02,.12),('dragon-touch-tee_0',-.77,-.05,.97,-.01,.0),('jacket-teal',.78,-.04,.99,-.02,.02),('panjab-map-premium-tee_0',-.42,.10,.94,-.05,.05),('too-cute-panda_1',.41,.11,.83,-.01,.08),('balance_1',0.,.24,.83,-.02,.13)]
class Look:
    def __init__(s,E):
        from type3d import text3d
        s.w=quad(E);s.tx={q[2]:text3d(E,'dela',q[2],1.,.30,.02) for q in SOLO};s.tx['EVERYBODY']=text3d(E,'dela','EVERYBODY',1.,.30,.02)
        for q in FAST:word(E,q[2].strip(),q[2])
        E.env('studio')
    def lights(s,E,V=1.,sd=1):
        E.u.update(uKeyPos=(-1.5*V*sd,1.35*V,2.3*V),uKeyCol=(2.0,1.95,1.88),uAmb=.70,uSky=.6,uRim=(0,0,0));E.keyc=(0,0,-.2);E.keyr=1.35*V;E.keysize=.16;E.skyr=1.4*V
    def __call__(s,E,t):
        E.defaults();D=1.494
        if t<2.:
            k=int(t//.5);T0,f,wd,bg,ink,sd,h,x,y=SOLO[k];q=t-T0;fl=math.exp(-q*15);inn=eo(q/.15,4);out=ei(pr(.43,.5,q),2);s.lights(E,1.,sd)
            dr=(q-.25);yaw=sd*(-.10+.36*dr);z=D-.05-.16*eo(q/.5,2)-.05*fl;e=np.array([math.sin(yaw)*z+sd*(1-inn)*-.5,.02-.05*dr,math.cos(yaw)*z]);g=np.array([0+sd*(1-inn)*-.5,0,0]);e[0]+=sd*out*.42;g[0]+=sd*out*.42
            E.cam(e,g,fov=37,focus=np.linalg.norm(e-g)-.03,ap=.010,near=.05,far=30,roll=.05*sd*(1-inn)+.02*sd*math.sin(q*5))
            E.draw(s.w,'plain',tr(0,0,-.78)@sc(9,5,1),uBase=tuple(np.array(L(bg))*(1+.5*fl)),uSpec=0.,uSky=.12,cast=False,uSheen=0.,uRough=1.)
            m=s.tx[wd];wi={'WHO':.90,'THE':.90,'WEARS':1.00,'FUNK?':.98}[wd];n=eo((q-.02)/.20,3);sx=wi/m.w;hh=min(sx*1.25,.42);cx=-sd*{'WHO':.355,'THE':.36,'WEARS':.28,'FUNK?':.305}[wd]
            E.draw(m,'paint',tr(cx-sd*(1-n)*1.5,.04,-.30)@ry(sd*.16*(1.2-q*2))@rz(-.05*sd)@sc(sx,hh,.30),uBase=tuple(np.array(ink)*.72+.012),uP0=tuple(np.array(ink)*.30+np.array(bg)*.10)+(0,),uRough=.6,uSpec=.25)
            put(E,f,tr(sd*x+sd*(1-inn)*.75,y-.02*(1-inn),0)@ry(sd*(1-inn)*.5)@sc(h*(1+.03*fl)),wrap=bg,sw=-.7+2.2*q,fl=.55*fl,wr=.30);return tuple(bg)
        if t<3.:
            k=int((t-2)//.25);T0,f,wd,bg,ink=FAST[k];q=t-T0;fl=math.exp(-q*18);s.lights(E);h=(1.16,1.34,1.22,1.24)[k];z=D+(.10,-.06,.08,-.06)[k]-.22*q-.05*fl;e=np.array([(.10,-.10,.12,-.08)[k]*(1-q*4),.0,z])
            E.cam(e,(0,0,0),fov=37,focus=z-.05,ap=.008,near=.05,far=30,roll=(.05,-.05,.04,-.04)[k]*(1-q*2.2));n,asp=word(E,wd.strip(),wd)
            E.draw(s.w,'wall',tr(0,0,-.62)@sc(5.2,3.2,1),tex=n,uBase=tuple(np.array(L(bg))*(1+.5*fl)),uInk=L(ink),uSpec=0.,uP0=(5.2,3.2,1,0),uRow=(.44,asp,.9*q+k*.37,.5),uSky=.12,cast=False,uRim=(0,0,0))
            put(E,f,tr(0,(0,-.09,-.03,-.09)[k],0)@sc(h*(1+.05*fl)),wrap=bg,sw=-.6+4*q,fl=.6*fl,wr=.30);return tuple(bg)
        q=t-3.;bg=ORANGE;fl=math.exp(-q*12);dive=ei(pr(.60,1.0,q),2.6);V=mix(1.05,1.40,eo(q/.45,3));z=V*D;yb=-.76;s.lights(E,1.5)
        e=np.array([.10*math.sin(q*2.6)*(1-dive),-.76+V/2+.0,z]);g=np.array([0,-.76+V/2,0]);c1=np.array([-.05,-.76+.225,.24]);e=mix(e,c1+np.array([0,0,.12]),dive);g=mix(g,c1-np.array([0,0,.4]),dive)
        E.cam(e,g,fov=37,focus=max(.1,mix(z-.12,e[2]-.26,min(1,dive*1.5))),ap=.012*(1-dive*.6),near=.03,far=30,roll=.05*(1-eo(q/.4,3))-.10*dive)
        E.draw(s.w,'plain',tr(0,0,-1.0)@sc(12,7,1),uBase=tuple(np.array(L(bg))*(1+.4*fl)),uSpec=0.,uSky=.12,cast=False,uSheen=0.,uRough=1.)
        m=s.tx['EVERYBODY'];u=eo((q-.0)/.22,3);sx=2.42/m.w;E.draw(m,'paint',tr(0,.475+.9*(1-u),-.62)@rx(.10)@sc(sx,.40,.34),uBase=tuple(np.array(CREAM)*.76),uP0=tuple(np.array(BLACK)*.8+.01)+(0,),uRough=.5)
        for i,(f,x,zz,h,lf,dl) in enumerate(CROWD):
            v=pr(dl,dl+.26,q);b=1-(1-v)**3*math.cos(v*5.2) if v<1 else 1.;bob=.012*math.sin((q-dl)*2*math.pi*2+i*1.7)*v
            put(E,f,tr(x*(1+.12*(1-b)),yb-.10+lf+h/2-(1-b)*(h+.1)+bob,zz)@rz((.03 if i%2 else -.03)*math.sin(q*6+i))@sc(h),wrap=bg,sw=-.7+1.4*q,fl=.35*fl*(i==0),wr=.24)
        return tuple(bg)
