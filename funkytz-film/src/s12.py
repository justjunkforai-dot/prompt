from type3d import *
from custom_art import *
from stitch import *;import needle
from tee import TWIST
from letters import sticker_word
import stick_person   # 0..4 s: stickers on the real man's hoodie
import s12emb   # 4..8 s: the rose, the stitched caption, the four garments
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
    DUR=8.;N=24;ENV='studio';SHUT=.55;SHJ=0.;CLEAN=1.;CUTS=(1.,2.,2.5,3.,3.25,4.,6.,6.5,7.,7.5)
    def __init__(s,E):
        bake() if not os.path.exists(T+'/rose.png') else 0
        E.env('studio');E.env('dark');E.weave('canvas');E.weave('knit');s.card=quad(E)
        s12emb.init(s,E)
    def stick(s,E,t):return stick_person.stick(E,t,getattr(s,'Nn',24))  # 0..4, the man in the plain hoodie gets bombed with stickers
    def emb(s,E,t):return s12emb.emb(s,E,t)  # 0..2
    def many(s,E,t):return s12emb.many(s,E,t)  # 6..8, s12x goes on
    def n(s,t):
        s.SHUT=.17 if s.DUR==8. and 4.<=t<5.78 else .36
        return stick_person.n(t) if t<4 and s.DUR==8. else s12emb.n(t if s.DUR==8. else 7.9)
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
